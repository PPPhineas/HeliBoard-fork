// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

internal object DeepSeekAsr {
    private const val RATE = 16000
    private const val MAX_BYTES = RATE * 2 * 120

    @SuppressLint("MissingPermission") // Checked in the IME before starting the recorder
    suspend fun record(stopRequested: () -> Boolean): ByteArray {
        val mono = AudioFormat.CHANNEL_IN_MONO
        val pcm = AudioFormat.ENCODING_PCM_16BIT
        val bufferSize = AudioRecord.getMinBufferSize(RATE, mono, pcm)
        if (bufferSize <= 0) throw IOException("audio format unavailable")
        val mic = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, mono, pcm, maxOf(4096, bufferSize))
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED)
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val samples = ByteArrayOutputStream()
            val block = ByteArray(2048)
            while (samples.size() < MAX_BYTES && !stopRequested()) {
                coroutineContext.ensureActive()
                val count = mic.read(block, 0, minOf(block.size, MAX_BYTES - samples.size()))
                if (count <= 0) throw IOException("microphone read failed")
                samples.write(block, 0, count)
            }
            coroutineContext.ensureActive()
            return samples.toByteArray()
        } finally {
            try { if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop() }
            finally { mic.release() }
        }
    }

    fun wavHeader(size: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + size); put("WAVEfmt ".toByteArray())
        putInt(16); putShort(1); putShort(1); putInt(RATE); putInt(RATE * 2)
        putShort(2); putShort(16); put("data".toByteArray()); putInt(size)
    }.array()

    class HttpError(val status: Int) : IOException()

    fun transcribe(key: String, pcm: ByteArray,
                   connection: HttpsURLConnection = URL("https://api.deepseek.com/v1/tools/asr").openConnection() as HttpsURLConnection,
                   register: (HttpsURLConnection) -> Unit): String {
        val boundary = UUID.randomUUID().toString()
        try {
            register(connection)
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 60000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            val prefix = "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray()
            val suffix = "\r\n--$boundary--\r\n".toByteArray()
            connection.setFixedLengthStreamingMode(prefix.size + 44 + pcm.size + suffix.size)
            connection.outputStream.use { body ->
                body.write(prefix); body.write(wavHeader(pcm.size)); body.write(pcm); body.write(suffix)
            }
            if (connection.responseCode !in 200..299) throw HttpError(connection.responseCode)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()).getString("text").trim() }
        } finally { connection.disconnect() }
    }
}
