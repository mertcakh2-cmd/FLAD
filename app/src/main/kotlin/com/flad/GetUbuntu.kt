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

    private const val PROOT_ASSET =
        "proot/arm64-v8a/proot"

    private const val DOWNLOAD_WEIGHT = 0.45f

    fun isInstalled(context: Context): Boolean {
        val rootfs = File(context.filesDir, "ubuntu-rootfs")
        val proot = File(context.filesDir, "usr/bin/proot")

        return File(rootfs, ".flad-installed").exists() &&
                File(rootfs, "bin/bash").exists() &&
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
            // 1. DOWNLOAD UBUNTU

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

                        val buffer = ByteArray(64 * 1024)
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

            check(partial.exists() && partial.length() > 0) {
                "Downloaded Ubuntu archive is empty."
            }

            check(partial.renameTo(archive)) {
                "Could not save Ubuntu archive."
            }

            // 2. PREPARE EXTRACTION DIRECTORY

            report("Preparing Ubuntu filesystem...")
            setExtracting(true)

            staging.deleteRecursively()
            backup.deleteRecursively()

            check(staging.mkdirs()) {
                "Could not create installation directory."
            }

            val canonicalRoot = staging.canonicalFile
            val rootPath = canonicalRoot.toPath()

            // Deferred hard links are created after extraction.
            val hardLinks = mutableListOf<Pair<Path, Path>>()

            // 3. EXTRACT TAR.GZ

            report("Extracting Ubuntu filesystem...")

            var extracted = 0

            BufferedInputStream(FileInputStream(archive)).use { input ->

                GzipCompressorInputStream(input).use { gzip ->

                    TarArchiveInputStream(gzip).use { tar ->

                        var entry = tar.nextTarEntry

                        while (entry != null) {

                            val relative = Paths.get(entry.name).normalize()

                            // Reject paths that attempt to escape rootfs.
                            if (
                                relative.isAbsolute ||
                                relative.startsWith("..")
                            ) {
                                error("Unsafe archive path: ${entry.name}")
                            }

                            if (relative.toString().isEmpty()) {
                                entry = tar.nextTarEntry
                                continue
                            }

                            val destination =
                                canonicalRoot.resolve(relative.toString())

                            val parent = destination.parent

                            if (parent != null) {
                                parent.toFile().mkdirs()

                                check(
                                    parent.toFile().canonicalPath == canonicalRoot.path ||
                                            parent.toFile().canonicalPath.startsWith(
                                                canonicalRoot.path + File.separator
                                            )
                                ) {
                                    "Unsafe archive parent: ${entry.name}"
                                }
                            }

                            when {

                                // DIRECTORIES

                                entry.isDirectory -> {
                                    destination.toFile().mkdirs()
                                }

                                // SYMBOLIC LINKS
                                // Absolute links are valid in Linux rootfs.
                                // They are stored as links, not followed here.

                                entry.isSymbolicLink -> {

                                    val target = Paths.get(entry.linkName)

                                    if (!target.isAbsolute) {
                                        val resolved = destination.parent
                                            .resolve(target)
                                            .normalize()

                                        check(resolved.startsWith(rootPath)) {
                                            "Unsafe symbolic link: ${entry.name}"
                                        }
                                    }

                                    Files.deleteIfExists(destination)

                                    Files.createSymbolicLink(
                                        destination,
                                        target
                                    )
                                }

                                // HARD LINKS

                                entry.isLink -> {

                                    val target = Paths.get(entry.linkName)
                                        .normalize()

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

                                // REGULAR FILES

                                entry.isFile -> {

                                    val outputFile = destination.toFile()

                                    FileOutputStream(outputFile).use { output ->

                                        val buffer = ByteArray(32 * 1024)
                                        var remaining = entry.size

                                        while (remaining > 0) {

                                            val count = tar.read(
                                                buffer,
                                                0,
                                                minOf(buffer.size.toLong(), remaining).toInt()
                                            )

                                            if (count < 0) {
                                                error(
                                                    "Unexpected end of archive: ${entry.name}"
                                                )
                                            }

                                            output.write(buffer, 0, count)
                                            remaining -= count
                                        }
                                    }

                                    // Preserve executable permissions.
                                    val mode = entry.mode

                                    if ((mode and 73) != 0) {
                                        destination.toFile()
                                            .setExecutable(true, false)
                                    }

                                    destination.toFile()
                                        .setReadable(true, false)

                                    destination.toFile()
                                        .setWritable(true, true)
                                }

                                // Device nodes and other special files
                                // are skipped. PRoot will use Android's
                                // mounted /dev, /proc and /sys.
                            }

                            extracted++

                            if (extracted % 200 == 0) {
                                report(
                                    "Extracting Ubuntu: $extracted entries..."
                                )
                            }

                            entry = tar.nextTarEntry
                        }
                    }
                }
            }

            // 4. CREATE HARD LINKS

            report("Finishing filesystem links...")

            for ((destination, source) in hardLinks) {

                check(Files.exists(source)) {
                    "Missing hard link target: $source"
                }

                check(!Files.isSymbolicLink(source)) {
                    "Hard link target is a symbolic link."
                }

                Files.createLink(destination, source)
            }

            // 5. VERIFY ROOTFS

            report("Verifying Ubuntu filesystem...")

            check(File(staging, "bin/bash").exists()) {
                "Ubuntu archive does not contain /bin/bash."
            }

            check(File(staging, "etc/os-release").exists()) {
                "Ubuntu os-release file is missing."
            }

            // 6. INSTALL PROOT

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

            // 7. MARK INSTALLATION

            File(staging, ".flad-installed").writeText(
                "FLAD Ubuntu 24.04 ARM64\n"
            )

            // Keep the old installation until the new one is ready.

            if (rootfs.exists()) {
                check(rootfs.renameTo(backup)) {
                    "Could not back up existing Ubuntu installation."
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
