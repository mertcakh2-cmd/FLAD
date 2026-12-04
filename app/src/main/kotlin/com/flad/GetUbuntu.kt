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
import java.nio.file.Path
import java.nio.file.Paths

object UbuntuInstaller {

    private const val UBUNTU_URL =
        "https://cdimages.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"

    private const val ARCHIVE_NAME = "ubuntu-base.tar.gz"
    private const val PROOT_ASSET = "proot/arm64-v8a/proot"

    private const val DOWNLOAD_WEIGHT = 0.45f

    fun isInstalled(context: Context): Boolean {
        val rootfs = File(context.filesDir, "ubuntu-rootfs")
        val proot = File(context.filesDir, "usr/bin/proot")

        return File(rootfs, ".flad-installed").exists() &&
                File(rootfs, "etc/os-release").exists() &&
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

        suspend fun updateProgress(value: Float) {
            withContext(Dispatchers.Main) {
                progress(value.coerceIn(0f, 1f))
            }
        }

        suspend fun setExtracting(value: Boolean) {
            withContext(Dispatchers.Main) {
                extracting(value)
            }
        }

        val archive = File(context.filesDir, ARCHIVE_NAME)
        val partial = File(context.filesDir, "$ARCHIVE_NAME.part")

        val rootfs = File(context.filesDir, "ubuntu-rootfs")
        val staging = File(context.filesDir, "ubuntu-rootfs-installing")
        val backup = File(context.filesDir, "ubuntu-rootfs-backup")

        try {
            // DOWNLOAD

            report("Connecting to Ubuntu servers...")
            updateProgress(0f)

            partial.delete()

            val connection =
                URL(UBUNTU_URL).openConnection() as HttpURLConnection

            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true

            try {
                connection.connect()

                check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                    "Ubuntu download failed: HTTP ${connection.responseCode}"
                }

                val total = connection.contentLengthLong

                connection.inputStream.use { input ->
                    FileOutputStream(partial).use { output ->

                        val buffer = ByteArray(65536)
                        var downloaded = 0L

                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break

                            output.write(buffer, 0, count)
                            downloaded += count

                            if (total > 0) {
                                updateProgress(
                                    downloaded.toFloat() /
                                            total * DOWNLOAD_WEIGHT
                                )
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }

            check(partial.length() > 0) {
                "Downloaded archive is empty."
            }

            check(partial.renameTo(archive)) {
                "Could not save Ubuntu archive."
            }

            // PREPARE ROOTFS

            report("Preparing Ubuntu filesystem...")
            setExtracting(true)

            staging.deleteRecursively()
            backup.deleteRecursively()

            check(staging.mkdirs()) {
                "Could not create rootfs directory."
            }

            val rootPath: Path = staging.canonicalFile.toPath()

            // Links are delayed until all regular files are extracted.
            val symbolicLinks = mutableListOf<Pair<Path, Path>>()
            val hardLinks = mutableListOf<Pair<Path, Path>>()

            // EXTRACT TAR

            report("Extracting Ubuntu filesystem...")

            var extracted = 0

            BufferedInputStream(FileInputStream(archive)).use { input ->

                GzipCompressorInputStream(input).use { gzip ->

                    TarArchiveInputStream(gzip).use { tar ->

                        var entry = tar.nextTarEntry

                        while (entry != null) {

                            val relative = Paths.get(entry.name).normalize()

                            check(!relative.isAbsolute && !relative.startsWith("..")) {
                                "Unsafe archive path: ${entry.name}"
                            }

                            if (relative.toString().isEmpty()) {
                                entry = tar.nextTarEntry
                                continue
                            }

                            val destination: Path =
                                rootPath.resolve(relative).normalize()

                            check(destination.startsWith(rootPath)) {
                                "Archive path escapes rootfs: ${entry.name}"
                            }

                            val destinationFile = destination.toFile()

                            // DIRECTORY

                            if (entry.isDirectory) {

                                destinationFile.mkdirs()

                            }

                            // SYMBOLIC LINK
                            // Create these after regular files.

                            else if (entry.isSymbolicLink) {

                                val target = Paths.get(entry.linkName)

                                if (!target.isAbsolute) {
                                    val resolved = destination.parent
                                        .resolve(target)
                                        .normalize()

                                    check(resolved.startsWith(rootPath)) {
                                        "Unsafe symbolic link: ${entry.name}"
                                    }
                                }

                                symbolicLinks.add(destination to target)

                            }

                            // HARD LINK

                            else if (entry.isLink) {

                                val target = Paths.get(entry.linkName).normalize()

                                check(
                                    !target.isAbsolute &&
                                            !target.startsWith("..")
                                ) {
                                    "Unsafe hard link: ${entry.name}"
                                }

                                val source = rootPath.resolve(target).normalize()

                                check(source.startsWith(rootPath)) {
                                    "Unsafe hard link target."
                                }

                                hardLinks.add(destination to source)

                            }

                            // REGULAR FILE

                            else if (entry.isFile) {

                                val parent = destination.parent?.toFile()

                                parent?.mkdirs()

                                if (parent != null) {
                                    val canonicalParent = parent.canonicalFile

                                    check(
                                        canonicalParent.toPath().startsWith(rootPath)
                                    ) {
                                        "Unsafe extraction parent: ${entry.name}"
                                    }
                                }

                                FileOutputStream(destinationFile).use { output ->

                                    val buffer = ByteArray(32768)
                                    var remaining = entry.size

                                    while (remaining > 0) {

                                        val count = tar.read(
                                            buffer,
                                            0,
                                            minOf(
                                                buffer.size.toLong(),
                                                remaining
                                            ).toInt()
                                        )

                                        check(count > 0) {
                                            "Unexpected end of archive: ${entry.name}"
                                        }

                                        output.write(buffer, 0, count)
                                        remaining -= count
                                    }
                                }

                                val mode = entry.mode

                                destinationFile.setReadable(true, false)
                                destinationFile.setWritable(true, true)

                                if ((mode and 73) != 0) {
                                    destinationFile.setExecutable(true, false)
                                }
                            }

                            // SKIP DEVICE NODES AND OTHER SPECIAL FILES

                            extracted++

                            if (extracted % 200 == 0) {
                                report("Extracting Ubuntu: $extracted entries...")
                            }

                            entry = tar.nextTarEntry
                        }
                    }
                }
            }

            // CREATE HARD LINKS

            report("Creating filesystem hard links...")

            for ((destination, source) in hardLinks) {

                check(Files.exists(source)) {
                    "Missing hard link target: $source"
                }

                check(!Files.isSymbolicLink(source)) {
                    "Hard link target is a symbolic link."
                }

                destination.parent?.let {
                    Files.createDirectories(it)
                }

                Files.createLink(destination, source)
            }

            // CREATE SYMBOLIC LINKS

            report("Creating Linux symbolic links...")

            for ((destination, target) in symbolicLinks) {

                destination.parent?.let {
                    Files.createDirectories(it)
                }

                Files.deleteIfExists(destination)

                Files.createSymbolicLink(destination, target)
            }

            // VERIFY UBUNTU

            report("Verifying Ubuntu filesystem...")

            check(File(staging, "etc/os-release").exists()) {
                "Ubuntu os-release is missing."
            }

            check(File(staging, "usr/bin").exists()) {
                "Ubuntu /usr/bin directory is missing."
            }

            check(
                File(staging, "bin/bash").exists() ||
                        File(staging, "usr/bin/bash").exists()
            ) {
                "Ubuntu Bash executable is missing."
            }

            // INSTALL PROOT

            report("Installing ARM64 PRoot...")

            val proot = File(context.filesDir, "usr/bin/proot")
            proot.parentFile?.mkdirs()

            context.assets.open(PROOT_ASSET).use { input ->
                FileOutputStream(proot).use { output ->
                    input.copyTo(output)
                }
            }

            check(proot.setExecutable(true, true)) {
                "Could not make PRoot executable."
            }

            check(proot.exists() && proot.canExecute()) {
                "PRoot installation failed."
            }

            // MARK ROOTFS

            File(staging, ".flad-installed").writeText(
                "FLAD Ubuntu 24.04 ARM64\n"
            )

            // ACTIVATE INSTALLATION

            if (rootfs.exists()) {
                check(rootfs.renameTo(backup)) {
                    "Could not back up previous Ubuntu installation."
                }
            }

            if (!staging.renameTo(rootfs)) {

                if (backup.exists()) {
                    backup.renameTo(rootfs)
                }

                error("Could not activate Ubuntu filesystem.")
            }

            backup.deleteRecursively()
            archive.delete()

            updateProgress(1f)
            setExtracting(false)

            report("Ubuntu installed successfully!")

        } catch (e: Exception) {

            staging.deleteRecursively()
            partial.delete()

            setExtracting(false)

            report("Installation failed: ${e.message}")

            throw e
        }
    }
}
