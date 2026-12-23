package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.permissions.QrCodeGenerator
import com.example.data.database.CinemaDatabase
import com.example.data.repositories.CalibrationRepository
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.CalibrationSettings
import com.example.session.LocalMediaServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34]) // API 34 runs cleanly on both JDK 17 (GitHub Actions) and JDK 21
class ExampleRobolectricTest {

    @Test
    fun appNameMatchesMultiPhoneCinema() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Multi-Phone Cinema", context.getString(R.string.app_name))
    }

    @Test
    fun qrCodeGeneratorProducesValidBitmap() {
        val bmp = QrCodeGenerator.generateQrBitmap("""{"v":1,"ip":"192.168.43.1","pin":"123456"}""", 256)
        assertNotNull(bmp)
        assertEquals(256, bmp!!.width)
        assertEquals(256, bmp.height)
    }

    @Test
    fun calibrationPersistsAndRestoresViaRoom() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CinemaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = CalibrationRepository(db.calibrationDao())
            val custom = CalibrationSettings(
                aspectRatioMode = AspectRatioMode.CUSTOM,
                verticalZoom = 1.35f,
                horizontalZoom = 1.1f,
                bezelCompensationPercent = 4.5f,
                cropBoundaryOffset = 0.02f,
                verticalAlignment = -0.05f,
                blackBarOpacity = 0.8f
            )
            repo.save(custom)
            val loaded = repo.loadOnce()
            assertEquals(AspectRatioMode.CUSTOM, loaded.aspectRatioMode)
            assertEquals(1.35f, loaded.verticalZoom, 0.001f)
            assertEquals(4.5f, loaded.bezelCompensationPercent, 0.001f)
            assertEquals(0.02f, loaded.cropBoundaryOffset, 0.001f)
        } finally {
            db.close()
        }
    }

    @Test
    fun localMediaServerServesAuthenticatedByteRangeAndBlocksUnauthorized() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleFile = File.createTempFile("cinema_test_", ".mp4")
        val content = ByteArray(1024) { (it % 256).toByte() }
        sampleFile.writeBytes(content)

        val server = LocalMediaServer(context)
        try {
            val token = "unit_test_secret_token"
            server.configureFile(sampleFile, "video/mp4", token)
            val port = server.start(0)
            assertTrue(port > 0)

            // 1. Unauthorized request must return 401
            val unauthConn = (URL("http://127.0.0.1:$port/media?token=wrong").openConnection() as HttpURLConnection)
            assertEquals(401, unauthConn.responseCode)
            unauthConn.disconnect()

            // 2. Authorized Range request must return 206 Partial Content with exact slice
            val rangeConn = (URL("http://127.0.0.1:$port/media?token=$token").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=100-199")
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 100-199/1024", rangeConn.getHeaderField("Content-Range"))
            val body = rangeConn.inputStream.readBytes()
            assertEquals(100, body.size)
            assertEquals(100.toByte(), body[0])
            assertEquals(199.toByte(), body[99])
            rangeConn.disconnect()
        } finally {
            server.stop()
            sampleFile.delete()
        }
    }
}
