// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.app.Application
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.HttpsURLConnection
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DeepSeekAsrTest {
    @Test fun sendsWavMultipartAndReadsChineseTranscript() {
        val conn = mock(HttpsURLConnection::class.java)
        val out = ByteArrayOutputStream()
        `when`(conn.outputStream).thenReturn(out)
        `when`(conn.responseCode).thenReturn(200)
        `when`(conn.inputStream).thenReturn("""{"text":"北京天气","duration_ms":200}""".byteInputStream())
        val pcm = byteArrayOf(0, -1, 3, 1)
        assertEquals("北京天气", DeepSeekAsr.transcribe("test-key", pcm, conn) {})
        verify(conn).setRequestProperty("Authorization", "Bearer test-key")
        verify(conn).setFixedLengthStreamingMode(out.size())
        verify(conn).disconnect()
        val body = out.toByteArray().toString(Charsets.ISO_8859_1)
        val boundary = body.substringBefore("\r\n").removePrefix("--")
        verify(conn).setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        assertTrue(body.contains("""name="file"; filename="voice.wav""""))
        assertTrue(body.endsWith("\r\n--$boundary--\r\n"))
        val data = body.substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        val header = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", data.decodeToString(0, 4))
        assertEquals("WAVEfmt ", data.decodeToString(8, 16))
        assertEquals(16000, header.getInt(24))
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(16, header.getShort(34).toInt())
        assertEquals(pcm.size, header.getInt(40))
        assertTrue(pcm.contentEquals(data.copyOfRange(44, 44 + pcm.size)))
    }

    @Test fun authenticationFailureNeverBecomesInsertedText() {
        val conn = mock(HttpsURLConnection::class.java)
        `when`(conn.outputStream).thenReturn(ByteArrayOutputStream())
        `when`(conn.responseCode).thenReturn(401)
        assertEquals(401, assertFailsWith<DeepSeekAsr.HttpError> {
            DeepSeekAsr.transcribe("test-key", byteArrayOf(0, 0), conn) {}
        }.status)
        verify(conn, never()).inputStream
        verify(conn).disconnect()
    }
}
