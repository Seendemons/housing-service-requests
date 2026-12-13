package ru.housing.requests

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException
import java.net.HttpURLConnection
import java.util.UUID

class FileTransfer(private val resolver: ContentResolver, private val uri: Uri) {
    fun upload(connection: HttpURLConnection) {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val name = resolver.query(uri, columns, null, null, null)?.use {
            if (!it.moveToFirst()) return@use null
            if (!it.isNull(1) && it.getLong(1) > MAX_SIZE) throw ApiError(R.string.file_large)
            it.getString(0)
        }?.replace(Regex("[\\\\\"\\r\\n]"), "_") ?: "Вложение"

        val boundary = UUID.randomUUID().toString()
        val header = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; " +
            "filename=\"$name\"\r\nContent-Type: application/octet-stream\r\n\r\n"
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.doOutput = true
        connection.setChunkedStreamingMode(64 * 1024)
        val source = resolver.openInputStream(uri) ?: throw ApiError(R.string.file_error)
        source.use { input ->
            connection.outputStream.use { output ->
                output.write(header.toByteArray())
                val buffer = ByteArray(64 * 1024)
                var size = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > MAX_SIZE) throw ApiError(R.string.file_large)
                    output.write(buffer, 0, count)
                }
                output.write("\r\n--$boundary--\r\n".toByteArray())
            }
        }
    }

    fun download(connection: HttpURLConnection, file: Attachment) {
        val size = connection.contentLengthLong
        if (connection.contentType != file.type || size !in 1L..MAX_SIZE.toLong()) {
            throw ApiError(R.string.unexpected)
        }
        connection.inputStream.use { input ->
            val output = resolver.openOutputStream(uri) ?: throw ApiError(R.string.file_error)
            output.use {
                if (input.copyTo(it) != size) throw IOException("Incomplete file")
            }
        }
    }

    private companion object {
        const val MAX_SIZE = 30_000_000
    }
}
