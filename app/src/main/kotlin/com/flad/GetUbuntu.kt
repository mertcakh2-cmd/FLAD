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
import java.nio.file.Paths

object UbuntuInstaller {

    private const val UBUNTU_URL =
        "https://cdimages.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz"

    private const val ARCHIVE_NAME = "ubuntu-base.tar.gz"

    private const val PROOT_ASSET =
        "proot/arm64-v8a/proot"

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
        val temporaryArchive = File(context.filesDir, "$ARCHIVE_NAME.part")

        val rootfs = File(context.filesDir, "ubuntu-rootfs")
        val staging = File(context.filesDir, "ubuntu-rootfs-installing")

        try {
            // STEP 1: DOWNLOAD

            report("Connecting to Ubuntu servers...")
            updateProgress(0f)

            temporaryArchive.delete()

            val connection = URL(UBUNTU_URL)
                .openConnection() as HttpURLConnection

            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = true

            try {
                connection.connect()

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    error("Ubuntu download failed: HTTP ${connection.responseCode}")
                }

                val total = connection.contentLengthLong

                connection.inputStream.use { input ->
                    FileOutputStream(temporaryArchive).use { output ->

                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L

                        while (true) {
                            val count = input.read(buffer)

                            if (count == -1) break

                            output.write(buffer, 0, count)
                            downloaded += count

                            if (total > 0) {
                                updateProgress(
                                    downloaded.toFloat() / total * 0.45f
                                )
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }

            check(temporaryArchive.exists() && temporaryArchive.length() > 0) {
                "Ubuntu archive is empty."
            }

            check(temporaryArchive.renameTo(archive)) {
                "Could not save Ubuntu archive."
            }

            // STEP 2: PREPARE ROOTFS

            report("Preparing Ubuntu filesystem...")
            setExtracting(true)

            staging.deleteRecursively()

            check(staging.mkdirs()) {
                "Could not create root filesystem directory."
            }

            val canonicalRoot = staging.canonicalFile

            // STEP 3: EXTRACT TAR.GZ

            var extractedFiles = 0

            BufferedInputStream(FileInputStream(archive)).use { fileInput ->

                GzipCompressorInputStream(fileInput).use { gzip ->

                    TarArchiveInputStream(gzip).use { tar ->

                        var entry = tar.nextTarEntry

                        while (entry != null) {

                            val relative = Paths.get(entry.name).normalize()

                            if (relative.isAbsolute ||
                                relative.startsWith("..") ||
                                relative.toString().isEmpty()
                            ) {
                                error("Unsafe archive path: ${entry.name}")
                            }

                            val destination = File(
                                canonicalRoot,
                                relative.toString()
                            )

                            if (entry.isDirectory) {

                                destination.mkdirs()

                                check(destination.canonicalPath.startsWith(
                                    canonicalRoot.path + File.separator
                                ) || destination.canonicalPath == canonicalRoot.path) {
                                    "Unsafe directory path: ${entry.name}"
                                }

                            } else if (entry.isSymbolicLink) {

                                val linkName = entry.linkName
                                val target = Paths.get(linkName)

                                check(!target.isAbsolute) {
                                    "Unsafe absolute symbolic link."
                                }

                                val resolved = destination.parentFile
                                    .toPath()
                                    .resolve(target)
                                    .normalize()

                                check(resolved.startsWith(canonicalRoot.toPath())) {
                                    "Unsafe symbolic link: ${entry.name}"
                                }

                                destination.parentFile?.mkdirs()

                                check(
                                    destination.parentFile?.canonicalPath
                                        ?.startsWith(canonicalRoot.path) == true
                                ) {
                                    "Symbolic link parent escaped rootfs."
                                }

                                Files.deleteIfExists(destination.toPath())

                                Files.createSymbolicLink(
                                    destination.toPath(),
                                    target
                                )

                            } else if (entry.isLink) {

                                val target = Paths.get(entry.linkName).normalize()

                                check(!target.isAbsolute && !target.startsWith("..")) {
                                    "Unsafe hard link: ${entry.name}"
                                }

                                val source = File(
                                    canonicalRoot,
                                    target.toString()
                                )

                                destination.parentFile?.mkdirs()

                                check(source.exists() &&
                                        source.canonicalPath.startsWith(
                                            canonicalRoot.path + File.separator
                                        )) {
                                    "Invalid hard link: ${entry.name}"
                                }

                                Files.createLink(
                                    destination.toPath(),
                                    source.toPath()
                                )

                            } else if (entry.isFile) {

                                destination.parentFile?.mkdirs()

                                check(destination.parentFile?.canonicalPath
                                    ?.startsWith(canonicalRoot.path) == true) {
                                    "Unsafe file path: ${entry.name}"
                                }

                                FileOutputStream(destination).use { output ->
                                    tar.copyTo(output)
                                }

                                if ((entry.mode and 73) != 0) {
                                    destination.setExecutable(true, false)
                                }

                                destination.setReadable(true, false)
                                destination.setWritable(true, true)
                            }

                            extractedFiles++

                            if (extractedFiles % 200 == 0) {
                                report("Extracting Ubuntu: $extractedFiles files...")
                            }

                            entry = tar.nextTarEntry
                        }
                    }
                }
            }

            // STEP 4: INSTALL PROOT

            report("Installing PRoot...")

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

            // STEP 5: VERIFY ROOTFS

            check(File(staging, "bin/bash").exists()) {
                "Ubuntu archive does not contain /bin/bash."
            }

            File(staging, ".flad-installed").writeText(
                "FLAD Ubuntu installation complete"
            )

            // Replace previous installation only after successful extraction.

            val backup = File(context.filesDir, "ubuntu-rootfs-backup")
            backup.deleteRecursively()

            if (rootfs.exists()) {
                check(rootfs.renameTo(backup)) {
                    "Could not back up existing Ubuntu installation."
                }
            }

            if (!staging.renameTo(rootfs)) {
                backup.renameTo(rootfs)
                error("Could not activate Ubuntu rootfs.")
            }

            backup.deleteRecursively()

            archive.delete()

            setExtracting(false)
            updateProgress(1f)

            report("Ubuntu installed successfully! You can open the terminal.")

        } catch (e: Exception) {

            staging.deleteRecursively()

            setExtracting(false)

            report("Installation failed: ${e.message}")

            throw e
        }
    }
}
