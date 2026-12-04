package com.flad

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

object UbuntuInstaller {

    private const val UBUNTU_URL =
        "https://cdimages.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"

    private const val PROOT_ASSET =
        "proot/arm64-v8a/proot"

    private data class Link(
        val destination: Path,
        val target: Path
    )

    fun isInstalled(context: Context): Boolean {
        val root = File(context.filesDir, "ubuntu-rootfs")
        val proot = File(context.filesDir, "usr/bin/proot")

        return File(root, ".flad-installed").exists() &&
                File(root, "etc/os-release").exists() &&
                proot.exists() &&
                proot.canExecute()
    }

    suspend fun install(
        context: Context,
        progress: (Float) -> Unit,
        status: (String) -> Unit,
        extracting: (Boolean) -> Unit
    ) = withContext(Dispatchers.IO) {

        suspend fun report(message: String) {
            withContext(Dispatchers.Main) {
                status(message)
            }
        }

        suspend fun setProgress(value: Float) {
            withContext(Dispatchers.Main) {
                progress(value.coerceIn(0f, 1f))
            }
        }

        suspend fun setExtracting(value: Boolean) {
            withContext(Dispatchers.Main) {
                extracting(value)
            }
        }

        val archive = File(context.filesDir, "ubuntu-base.tar.gz")
        val temporaryArchive =
            File(context.filesDir, "ubuntu-base.tar.gz.part")

        val root = File(context.filesDir, "ubuntu-rootfs")
        val staging = File(context.filesDir, "ubuntu-rootfs-installing")
        val backup = File(context.filesDir, "ubuntu-rootfs-backup")

        try {
            // DOWNLOAD

            report("Connecting to Ubuntu servers...")
            setProgress(0f)

            temporaryArchive.delete()

            val connection =
                URL(UBUNTU_URL).openConnection() as HttpURLConnection

            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true

            try {
                connection.connect()

                check(connection.responseCode == 200) {
                    "Download failed: HTTP ${connection.responseCode}"
                }

                val total = connection.contentLengthLong

                connection.inputStream.use { input ->
                    FileOutputStream(temporaryArchive).use { output ->

                        val buffer = ByteArray(65536)
                        var downloaded = 0L

                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break

                            output.write(buffer, 0, count)
                            downloaded += count

                            if (total > 0) {
                                setProgress(
                                    downloaded.toFloat() / total * 0.35f
                                )
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }

            check(temporaryArchive.length() > 0) {
                "Downloaded archive is empty."
            }

            check(temporaryArchive.renameTo(archive)) {
                "Could not save Ubuntu archive."
            }

            // PREPARE

            report("Preparing Ubuntu filesystem...")
            setExtracting(true)

            staging.deleteRecursively()
            backup.deleteRecursively()

            check(staging.mkdirs()) {
                "Cannot create installation directory."
            }

            val rootPath = staging.toPath().toAbsolutePath().normalize()

            val symbolicLinks = mutableListOf<Link>()
            val hardLinks = mutableListOf<Link>()

            // EXTRACT FILES AND DIRECTORIES

            report("Extracting Ubuntu filesystem...")

            BufferedInputStream(FileInputStream(archive)).use { input ->

                GzipCompressorInputStream(input).use { gzip ->

                    TarArchiveInputStream(gzip).use { tar ->

                        var entry = tar.nextTarEntry
                        var count = 0

                        while (entry != null) {

                            val relative = Paths.get(entry.name).normalize()

                            check(!relative.isAbsolute &&
                                    !relative.startsWith("..")) {
                                "Unsafe archive path: ${entry.name}"
                            }

                            if (relative.toString().isEmpty()) {
                                entry = tar.nextTarEntry
                                continue
                            }

                            val destination =
                                rootPath.resolve(relative).normalize()

                            check(destination.startsWith(rootPath)) {
                                "Archive path escapes Ubuntu root."
                            }

                            val file = destination.toFile()

                            when {
                                entry.isDirectory -> {
                                    file.mkdirs()
                                }

                                entry.isSymbolicLink -> {
                                    symbolicLinks.add(
                                        Link(
                                            destination,
                                            Paths.get(entry.linkName)
                                        )
                                    )
                                }

                                entry.isLink -> {
                                    hardLinks.add(
                                        Link(
                                            destination,
                                            Paths.get(entry.linkName)
                                        )
                                    )
                                }

                                entry.isFile -> {
                                    file.parentFile?.mkdirs()

                                    FileOutputStream(file).use { output ->
                                        val buffer = ByteArray(32768)
                                        var remaining = entry.size

                                        while (remaining > 0) {
                                            val read = tar.read(
                                                buffer,
                                                0,
                                                minOf(
                                                    buffer.size.toLong(),
                                                    remaining
                                                ).toInt()
                                            )

                                            check(read > 0) {
                                                "Incomplete archive entry: ${entry.name}"
                                            }

                                            output.write(buffer, 0, read)
                                            remaining -= read
                                        }
                                    }

                                    val mode = entry.mode

                                    file.setReadable(true, false)
                                    file.setWritable(true, true)

                                    if ((mode and 73) != 0) {
                                        file.setExecutable(true, false)
                                    }
                                }
                            }

                            count++

                            if (count % 300 == 0) {
                                report("Extracted $count Ubuntu entries...")

                                setProgress(
                                    0.35f + (count % 10000) / 10000f * 0.25f
                                )
                            }

                            entry = tar.nextTarEntry
                        }
                    }
                }
            }

            // HARD LINKS

            report("Creating Ubuntu hard links...")

            for (link in hardLinks) {

                val target = if (link.target.isAbsolute) {
                    rootPath.resolve(
                        link.target.toString().removePrefix("/")
                    ).normalize()
                } else {
                    rootPath.resolve(link.target).normalize()
                }

                check(target.startsWith(rootPath)) {
                    "Unsafe hard link target."
                }

                check(Files.exists(target)) {
                    "Missing hard link target: $target"
                }

                link.destination.parent?.let {
                    Files.createDirectories(it)
                }

                Files.deleteIfExists(link.destination)

                Files.createLink(link.destination, target)
            }

            // SYMBOLIC LINKS
            // Create deepest paths first so /bin, /lib and /sbin
            // cannot interfere with links inside their targets.

            report("Creating Ubuntu symbolic links...")

            val sortedLinks = symbolicLinks.sortedByDescending {
                it.destination.nameCount
            }

            for (link in sortedLinks) {

                val destination = link.destination
                val target = link.target

                val resolvedTarget = if (target.isAbsolute) {
                    rootPath.resolve(
                        target.toString().removePrefix("/")
                    ).normalize()
                } else {
                    destination.parent.resolve(target).normalize()
                }

                check(resolvedTarget.startsWith(rootPath)) {
                    "Unsafe symbolic link: $destination -> $target"
                }

                destination.parent?.let {
                    Files.createDirectories(it)
                }

                // Do not follow an existing symbolic link.
                if (Files.exists(
                        destination,
                        LinkOption.NOFOLLOW_LINKS
                    )
                ) {
                    Files.delete(destination)
                }

                val relativeTarget =
                    destination.parent.relativize(resolvedTarget)

                Files.createSymbolicLink(
                    destination,
                    relativeTarget
                )
            }

            // VERIFY

            report("Verifying Ubuntu...")

            check(File(staging, "etc/os-release").exists()) {
                "Ubuntu os-release is missing."
            }

            check(File(staging, "usr/bin").isDirectory) {
                "Ubuntu usr/bin is missing."
            }

            check(
                File(staging, "bin/bash").exists() ||
                        File(staging, "usr/bin/bash").exists()
            ) {
                "Ubuntu Bash is missing."
            }

            // INSTALL PROOT

            report("Installing PRoot...")

            val proot = File(context.filesDir, "usr/bin/proot")

            check(proot.parentFile?.mkdirs() == true ||
                    proot.parentFile?.isDirectory == true) {
                "Cannot create PRoot directory."
            }

            context.assets.open(PROOT_ASSET).use { input ->
                FileOutputStream(proot).use { output ->
                    input.copyTo(output)
                }
            }

            check(proot.setExecutable(true, true)) {
                "Cannot make PRoot executable."
            }

            check(proot.canExecute()) {
                "PRoot is not executable."
            }

            // MARK INSTALLATION

            File(staging, ".flad-installed").writeText(
                "FLAD Ubuntu 24.04 ARM64"
            )

            // ACTIVATE

            report("Activating Ubuntu...")

            if (root.exists()) {
                check(root.renameTo(backup)) {
                    "Could not back up previous installation."
                }
            }

            if (!staging.renameTo(root)) {
                if (backup.exists()) {
                    backup.renameTo(root)
                }

                error("Could not activate Ubuntu.")
            }

            backup.deleteRecursively()
            archive.delete()

            setProgress(1f)
            setExtracting(false)

            report("Ubuntu 24.04 installed successfully!")

        } catch (error: Exception) {

            staging.deleteRecursively()
            temporaryArchive.delete()

            setExtracting(false)

            report("Installation failed: ${error.message}")

            throw error
        }
    }
}
