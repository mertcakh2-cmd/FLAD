package com.flad

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UbuntuInstaller {

    private const val UBUNTU_URL =
        "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04-base-arm64.tar.gz"

    suspend fun download(
        context: Context?,
        progress: (Float) -> Unit,
        status: (String) -> Unit
    ) = withContext(Dispatchers.IO) {

        requireNotNull(context) {
            "Android context is required"
        }

        val output = File(
            context.filesDir,
            "ubuntu-base.tar.gz"
        )

        status("Connecting to Ubuntu servers...")

        val connection = URL(UBUNTU_URL)
            .openConnection() as HttpURLConnection

        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.requestMethod = "GET"

        try {
            connection.connect()

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("Download failed: HTTP ${connection.responseCode}")
            }

            val total = connection.contentLengthLong

            connection.inputStream.use { input ->
                output.outputStream().use { outputStream ->

                    val buffer = ByteArray(8192)
                    var downloaded = 0L

                    while (true) {
                        val count = input.read(buffer)

                        if (count == -1) break

                        outputStream.write(buffer, 0, count)
                        downloaded += count

                        if (total > 0) {
                            progress(
                                downloaded.toFloat() / total
                            )
                        }
                    }
                }
            }

            status("Ubuntu archive downloaded. Extraction is not implemented yet.")

        } finally {
            connection.disconnect()
        }
    }
}
