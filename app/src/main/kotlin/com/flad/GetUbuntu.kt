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

    private const val DOWNLOAD_WEIGHT = 0.4f

    private data class SymbolicLink(
        val destination: Path,
        val target: Path
    )

    private data class HardLink(
        val destination: Path,
        val target: Path
    )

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

        suspend fun updateStatus(message: String) {
            withContext(Dispatchers.Main) {
                status(message)
            }
        }

        suspend fun updateProgress(value: Float) {
            withContext(Dispatchers.Main) {
                progress(value.coerceIn(0f, 1f))
            }
        }

        suspend fun updateExtracting(value: Boolean) {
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

            // =====================================
            // DOWNLOAD UBUNTU
            // =====================================

            updateStatus("Connecting to Ubuntu servers...")
            updateProgress(0f)

            partial.delete()

            val connection =
                URL(UBUNTU_URL).openConnection() as HttpURLConnection

            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true

            try {

                connection.connect()

                check(connection.responseCode == 200) {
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
                "Downloaded Ubuntu archive is empty."
            }

            check(partial.renameTo(archive)) {
                "Could not save Ubuntu archive."
            }

            // =====================================
            // PREPARE EXTRACTION
            // =====================================

            updateStatus("Preparing Ubuntu filesystem...")
            updateExtracting(true)

            staging.deleteRecursively()
            backup.deleteRecursively()

            check(staging.mkdirs()) {
                "Cannot create Ubuntu directory."
            }

            val rootPath: Path =
                staging.canonicalFile.toPath()

            val symbolicLinks = mutableListOf<SymbolicLink>()
            val hardLinks = mutableListOf<HardLink>()

            var extracted = 0

            // =====================================
            // EXTRACT TAR.GZ
            // =====================================

            updateStatus("Extracting Ubuntu filesystem...")

            BufferedInputStream(FileInputStream(archive)).use { input ->

                GzipCompressorInputStream(input).use { gzip ->

                    TarArchiveInputStream(gzip).use { tar ->

                        var entry = tar.nextTarEntry

                        while (entry != null) {

                            val relative =
                                Paths.get(entry.name).normalize()

                            check(!relative.isAbsolute) {
                                "Unsafe absolute archive path: ${entry.name}"
                            }

                            check(!relative.startsWith("..")) {
                                "Unsafe archive path: ${entry.name}"
                            }

                            if (relative.toString().isEmpty()) {
                                entry = tar.nextTarEntry
                                continue
                            }

                            val destination =
                                rootPath.resolve(relative).normalize()

                            check(destination.startsWith(rootPath)) {
                                "Archive path escapes rootfs: ${entry.name}"
                            }

                            val file = destination.toFile()

                            // DIRECTORY

                            if (entry.isDirectory) {

                                file.mkdirs()

                                file.setReadable(true, false)
                                file.setWritable(true, true)
                                file.setExecutable(true, false)

                            }

                            // SYMBOLIC LINK

                            else if (entry.isSymbolicLink) {

                                val target =
                                    Paths.get(entry.linkName)

                                symbolicLinks.add(
                                    SymbolicLink(destination, target)
                                )

                            }

                            // HARD LINK

                            else if (entry.isLink) {

                                val target =
                                    Paths.get(entry.linkName).normalize()

                                hardLinks.add(
                                    HardLink(destination, target)
                                )

                            }

                            // REGULAR FILE

                            else if (entry.isFile) {

                                val parent = destination.parent.toFile()

                                parent.mkdirs()

                                check(
                                    parent.canonicalFile.toPath()
                                        .startsWith(rootPath)
                                ) {
                                    "Unsafe extraction directory: ${entry.name}"
                                }

                                FileOutputStream(file).use { output ->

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

                                file.setReadable(true, false)
                                file.setWritable(true, true)

                                if ((mode and 73) != 0) {
                                    file.setExecutable(true, false)
                                }
                            }

                            extracted++

                            if (extracted % 250 == 0) {
                                updateStatus(
                                    "Extracting Ubuntu: $extracted files..."
                                )

                                updateProgress(
                                    DOWNLOAD_WEIGHT +
                                            (extracted % 10000) /
                                            10000f * 0.3f
                                )
                            }

                            entry = tar.nextTarEntry
                        }
                    }
                }
            }

            // =====================================
            // CREATE HARD LINKS
            // =====================================

            updateStatus("Creating Linux hard links...")

            for (link in hardLinks) {

                val target = if (link.target.isAbsolute) {

                    rootPath.resolve(
                        link.target.toString().removePrefix("/")
                    ).normalize()

                } else {

                    rootPath.resolve(link.target).normalize()
                }

                check(target.startsWith(rootPath)) {
                    "Unsafe hard link target: ${link.target}"
                }

                check(Files.exists(target)) {
                    "Missing hard link target: $target"
                }

                check(!Files.isSymbolicLink(target)) {
                    "Hard link target is a symbolic link."
                }

                link.destination.parent?.let {
                    Files.createDirectories(it)
                }

                Files.createLink(link.destination, target)
            }

            // =====================================
            // CREATE SYMBOLIC LINKS
            // =====================================

            updateStatus("Creating Ubuntu symbolic links...")

            for (link in symbolicLinks) {

                val destination = link.destination
                val target = link.target

                val resolvedTarget = if (target.isAbsolute) {

                    // /usr/bin/perl becomes:
                    // rootfs/usr/bin/perl

                    rootPath.resolve(
                        target.toString().removePrefix("/")
                    ).normalize()

                } else {

                    // Relative links are resolved from
                    // the symbolic link's parent directory.

                    destination.parent.resolve(target).normalize()
                }

                check(resolvedTarget.startsWith(rootPath)) {
                    "Unsafe symbolic link: $destination -> $target"
                }

                destination.parent?.let {
                    Files.createDirectories(it)
                }

                Files.deleteIfExists(destination)

                // Convert absolute Ubuntu links into
                // relative links inside the rootfs.

                val relativeTarget =
                    destination.parent.relativize(resolvedTarget)

                Files.createSymbolicLink(
                    destination,
                    relativeTarget
                )
            }

            // =====================================
            // VERIFY ROOTFS
            // =====================================

            updateStatus("Verifying Ubuntu installation...")

            check(File(staging, "etc/os-release").exists()) {
                "Ubuntu os-release is missing."
            }

            check(File(staging, "usr/bin").exists()) {
                "Ubuntu /usr/bin is missing."
            }

            check(
                File(staging, "bin/bash").exists() ||
                        File(staging, "usr/bin/bash").exists()
            ) {
                "Ubuntu Bash is missing."
            }

            // =====================================
            // INSTALL PROOT
            // =====================================

            updateStatus("Installing PRoot...")

            val proot = File(context.filesDir, "usr/bin/proot")

            check(proot.parentFile?.mkdirs() == true ||
                    proot.parentFile?.exists() == true) {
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

            check(proot.exists() && proot.canExecute()) {
                "PRoot executable is missing."
            }

            // =====================================
            // MARK INSTALLATION
            // =====================================

            File(staging, ".flad-installed").writeText(
                "FLAD Ubuntu 24.04 ARM64"
            )

            // =====================================
            // ACTIVATE ROOTFS
            // =====================================

            updateStatus("Activating Ubuntu...")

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
            updateExtracting(false)

            updateStatus("Ubuntu installed successfully!")

        } catch (e: Exception) {

            staging.deleteRecursively()
            partial.delete()

            updateExtracting(false)

            updateStatus(
                "Installation failed: ${e.message}"
            )

            throw e
        }
    }
}
