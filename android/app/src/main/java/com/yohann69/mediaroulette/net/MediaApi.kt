package com.yohann69.mediaroulette.net

import com.yohann69.mediaroulette.crypto.RoomCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Sends and receives the game's encrypted files. */
class MediaApi(private val serverUrl: String, base: OkHttpClient) {
    // A transfer that hangs is given up and retried, instead of holding the game back.
    private val http = base.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()

    /** Encrypts in memory and sends. Returns the server's name for the file. One retry. */
    suspend fun upload(file: File, roomKey: ByteArray, token: String, mediaId: String): String = withContext(Dispatchers.IO) {
        val encrypted = RoomCrypto.encryptMedia(file.readBytes(), roomKey)
        val request = Request.Builder().url("$serverUrl/upload")
            .header("x-upload-token", token)
            .header("x-media-id", mediaId)
            .post(
                MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("media", "$mediaId.bin", encrypted.toRequestBody("application/octet-stream".toMediaType()))
                    .build(),
            ).build()
        val send = suspend {
            runInterruptible {
                http.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    AppJson.decodeFromString<UploadResponse>(r.body.string()).filename
                }
            }
        }
        try { send() } catch (_: IOException) { send() }
    }

    /** Downloads and decrypts one file into [output]. */
    suspend fun download(pin: String, item: SyncItem, roomKey: ByteArray, token: String, output: File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$serverUrl/media/$pin/${item.filename}").header("x-upload-token", token).build()
        val encrypted = runInterruptible {
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                if (r.body.contentLength() > MAX_BYTES + 1024) throw IOException("Too large")
                r.body.bytes()
            }
        }
        val plain = RoomCrypto.decryptMedia(encrypted, roomKey)
        // Another player's phone made this file: only the formats the app itself produces
        // reach the image and video decoders.
        if (!looksLikeGameMedia(plain, item.mediaType)) throw IOException("Unexpected media format")
        output.parentFile?.mkdirs()
        output.writeBytes(plain)
    }

    companion object {
        private const val MAX_BYTES = 12 * 1024 * 1024

        /** JPEG for photos, MP4 ("ftyp" box) for videos. */
        fun looksLikeGameMedia(b: ByteArray, mediaType: String): Boolean {
            if (b.size < 12 || b.size > MAX_BYTES) return false
            return if (mediaType == "photo") b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()
            else String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        }
    }
}
