package com.example

import com.example.core.network.ProtocolCodec
import com.example.core.network.ProtocolTypes
import com.example.core.network.QrPairingJson
import com.example.core.network.WireMessage
import com.example.core.security.SessionSecurity
import com.example.core.synchronization.DriftAction
import com.example.core.synchronization.SyncClockEstimator
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.renderer.BezelCalibration
import com.example.renderer.TextureCoordinateMapper
import com.example.renderer.VerticalCropCalculator
import com.example.session.DeviceAssignmentManager
import com.example.session.HttpRangeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaCoreUnitTest {

    @Test
    fun verticalCrop_twoPhones_exactRegions() {
        val top = VerticalCropCalculator.calculateBaseSlice(0, 2)
        val bot = VerticalCropCalculator.calculateBaseSlice(1, 2)
        assertEquals(ScreenPosition.TOP, top.position)
        assertEquals(0f, top.startV, 0.0001f)
        assertEquals(0.5f, top.endV, 0.0001f)
        assertEquals(ScreenPosition.BOTTOM, bot.position)
        assertEquals(0.5f, bot.startV, 0.0001f)
        assertEquals(1.0f, bot.endV, 0.0001f)
    }

    @Test
    fun verticalCrop_threePhones_exactRegions() {
        val slices = (0..2).map { VerticalCropCalculator.calculateBaseSlice(it, 3) }
        assertEquals(listOf(ScreenPosition.TOP, ScreenPosition.MIDDLE, ScreenPosition.BOTTOM), slices.map { it.position })
        assertEquals(0.0f, slices[0].startV, 0.0001f)
        assertEquals(1f / 3f, slices[0].endV, 0.0001f)
        assertEquals(1f / 3f, slices[1].startV, 0.0001f)
        assertEquals(2f / 3f, slices[1].endV, 0.0001f)
        assertEquals(2f / 3f, slices[2].startV, 0.0001f)
        assertEquals(1.0f, slices[2].endV, 0.0001f)
    }

    @Test
    fun verticalCrop_fourPhones_exactRegions() {
        val slices = (0..3).map { VerticalCropCalculator.calculateBaseSlice(it, 4) }
        assertEquals(
            listOf(ScreenPosition.TOP, ScreenPosition.UPPER_MIDDLE, ScreenPosition.LOWER_MIDDLE, ScreenPosition.BOTTOM),
            slices.map { it.position }
        )
        assertEquals(0.0f, slices[0].startV, 0.0001f)
        assertEquals(0.25f, slices[0].endV, 0.0001f)
        assertEquals(0.25f, slices[1].startV, 0.0001f)
        assertEquals(0.5f, slices[1].endV, 0.0001f)
        assertEquals(0.5f, slices[2].startV, 0.0001f)
        assertEquals(0.75f, slices[2].endV, 0.0001f)
        assertEquals(0.75f, slices[3].startV, 0.0001f)
        assertEquals(1.0f, slices[3].endV, 0.0001f)
    }

    @Test
    fun textureMapper_preservesTopDownOrderInOpenGL() {
        val topSlice = VerticalCropCalculator.calculateBaseSlice(0, 3)
        val coords = TextureCoordinateMapper.buildQuadTexCoords(topSlice, rotationDegrees = 0)
        // Layout: BL(0,1), BR(2,3), TL(4,5), TR(6,7)
        val tlV = coords[5]
        val blV = coords[1]
        // TOP slice in OpenGL bottom-left coordinates must end at V = 1.0 (top edge)
        assertEquals(1.0f, tlV, 0.0001f)
        assertEquals(2f / 3f, blV, 0.0001f)
        assertTrue(tlV > blV)
    }

    @Test
    fun textureMapper_rotation90MapsCorrectly() {
        val (u, v) = TextureCoordinateMapper.rotatePoint(0.5f, 1.0f, 90)
        assertEquals(1.0f, u, 0.0001f)
        assertEquals(0.5f, v, 0.0001f)
    }

    @Test
    fun aspectRatio_fitVsFillVsStretch() {
        val fitTop = VerticalCropCalculator.calculateRegion(
            0, 2, 16f / 9f, 9f / 19.5f, CalibrationSettings(aspectRatioMode = AspectRatioMode.FIT)
        )
        val fillTop = VerticalCropCalculator.calculateRegion(
            0, 2, 16f / 9f, 9f / 19.5f, CalibrationSettings(aspectRatioMode = AspectRatioMode.FILL)
        )
        val stretchTop = VerticalCropCalculator.calculateRegion(
            0, 2, 16f / 9f, 9f / 19.5f, CalibrationSettings(aspectRatioMode = AspectRatioMode.STRETCH)
        )
        // FIT wide movie on tall stacked display extends V outside [0, 1] (black bars)
        assertTrue(fitTop.startV < 0f)
        // FILL crops horizontally inside [0, 1]
        assertTrue(fillTop.startU > 0f && fillTop.endU < 1f)
        // STRETCH maps exact base slice [0.0..0.5]
        assertEquals(0f, stretchTop.startU, 0.0001f)
        assertEquals(1f, stretchTop.endU, 0.0001f)
        assertEquals(0f, stretchTop.startV, 0.0001f)
        assertEquals(0.5f, stretchTop.endV, 0.0001f)
    }

    @Test
    fun bezelCalibration_shiftsInnerBoundaries() {
        val (s0, e0) = BezelCalibration.screenIntervalOnVirtualCanvas(0, 2, 10f)
        val (s1, e1) = BezelCalibration.screenIntervalOnVirtualCanvas(1, 2, 10f)
        assertEquals(0f, s0, 0.0001f)
        assertEquals(1f, e1, 0.0001f)
        assertTrue("Bezel gap must exist between phone 0 and phone 1", s1 > e0)
    }

    @Test
    fun deviceAssignment_hostCanOccupyAnyPositionInFourPhoneMode_noDuplicates() {
        val manager = DeviceAssignmentManager()
        manager.configure(4, ScreenPosition.LOWER_MIDDLE, "host-1", "Host", "192.168.1.10")
        assertFalse(manager.isCompleteForPlayback())

        val rx1 = manager.registerReceiver(mockRx("rx-1", "Phone A")).first
        val rx2 = manager.registerReceiver(mockRx("rx-2", "Phone B")).first
        val rx3 = manager.registerReceiver(mockRx("rx-3", "Phone C")).first

        assertEquals(ScreenPosition.TOP, rx1.assignedPosition)
        assertEquals(ScreenPosition.UPPER_MIDDLE, rx2.assignedPosition)
        assertEquals(ScreenPosition.BOTTOM, rx3.assignedPosition)
        assertFalse(manager.hasDuplicates())
        assertTrue(manager.isCompleteForPlayback())

        // Swap Host to TOP and verify previous occupant moves to LOWER_MIDDLE
        val afterSwap = manager.setHostPosition(ScreenPosition.TOP, "host-1")
        assertEquals(ScreenPosition.TOP, afterSwap.first { it.isHost }.assignedPosition)
        assertEquals(ScreenPosition.LOWER_MIDDLE, afterSwap.first { it.deviceId == "rx-1" }.assignedPosition)
        assertFalse(manager.hasDuplicates())
        assertTrue(manager.isCompleteForPlayback())
    }

    @Test
    fun deviceAssignment_blocksPlaybackWhenSlotsMissing() {
        val manager = DeviceAssignmentManager()
        manager.configure(3, ScreenPosition.MIDDLE, "host-1", "Host", "10.0.0.1")
        manager.registerReceiver(mockRx("rx-1", "Top Phone"))
        assertFalse(manager.isCompleteForPlayback())
        assertEquals(listOf(ScreenPosition.BOTTOM), manager.getMissingPositions())
    }

    @Test
    fun httpRangeParser_handlesAllStandardFormsAndRejectsInvalid() {
        val total = 1000L
        assertEquals(0L to 99L, HttpRangeParser.parse("bytes=0-99", total)?.let { it.start to it.endInclusive })
        assertEquals(500L to 999L, HttpRangeParser.parse("bytes=500-", total)?.let { it.start to it.endInclusive })
        assertEquals(900L to 999L, HttpRangeParser.parse("bytes=-100", total)?.let { it.start to it.endInclusive })
        assertEquals(950L to 999L, HttpRangeParser.parse("bytes=950-5000", total)?.let { it.start to it.endInclusive })
        assertNull(HttpRangeParser.parse("bytes=1000-1200", total))
        assertNull(HttpRangeParser.parse("bytes=500-200", total))
        assertNull(HttpRangeParser.parse("items=0-10", total))
    }

    @Test
    fun sessionSecurity_pinTokenAndExpiryValidation() {
        val pin = SessionSecurity.generatePin()
        assertEquals(6, pin.length)
        assertTrue(SessionSecurity.validatePin(pin, pin))
        assertFalse(SessionSecurity.validatePin(pin, "000000".takeIf { it != pin } ?: "111111"))

        val token = SessionSecurity.generateSessionToken()
        assertTrue(SessionSecurity.constantTimeEquals(token, token))
        assertFalse(SessionSecurity.constantTimeEquals(token, token + "x"))

        assertTrue(SessionSecurity.isExpired(1000L, nowEpochMs = 2000L))
        assertFalse(SessionSecurity.isExpired(5000L, nowEpochMs = 2000L))
    }

    @Test
    fun syncClockEstimator_computesOffsetAndDriftDecisions() {
        val estimator = SyncClockEstimator()
        // Host clock is +50ms ahead of client clock, RTT = 20ms
        estimator.recordSample(clientSendNs = 100_000_000L, serverMonotonicNs = 160_000_000L, clientReceiveNs = 120_000_000L)
        assertEquals(20L, estimator.latestRttMs)
        assertEquals(50L, estimator.estimatedOffsetMs)

        // Small drift (80ms behind) -> micro speed adjustment
        val micro = estimator.evaluateDrift(
            basePositionMs = 10_000L,
            baseSpeed = 1.0f,
            commandHostMonotonicNs = 1_000_000_000L,
            localNowMonotonicNs = 1_950_000_000L, // host now = 2_000_000_000L => elapsed 1000ms => expected 11000
            actualPlayerPositionMs = 10_920L,
            isPlaying = true,
            isBuffering = false
        )
        assertEquals(DriftAction.MICRO_SPEED_ADJUST, micro.action)
        assertTrue(micro.recommendedSpeedMultiplier > 1.0f)

        // Large drift (450ms behind) -> hard seek resync
        val hard = estimator.evaluateDrift(
            basePositionMs = 10_000L,
            baseSpeed = 1.0f,
            commandHostMonotonicNs = 1_000_000_000L,
            localNowMonotonicNs = 1_950_000_000L,
            actualPlayerPositionMs = 10_550L,
            isPlaying = true,
            isBuffering = false
        )
        assertEquals(DriftAction.HARD_RESYNC_SEEK, hard.action)
        assertEquals(11_000L, hard.targetSeekPositionMs)
    }

    @Test
    fun protocolCodec_roundTripsQrAndWireMessages() {
        val qr = QrPairingJson(
            sid = "abc123",
            ip = "192.168.43.1",
            http = 8765,
            ws = 8766,
            pin = "482913",
            tok = "secure_tok_xyz",
            n = 3,
            exp = 9999999999L
        )
        val decodedQr = ProtocolCodec.decodeQr(ProtocolCodec.encodeQr(qr))
        assertNotNull(decodedQr)
        assertEquals(qr, decodedQr)

        val msg = WireMessage(
            type = ProtocolTypes.PLAYBACK_CMD,
            sessionId = "abc123",
            action = "SEEK",
            positionMs = 42_000L,
            playbackSpeed = 1.25f,
            sequence = 7L
        )
        val decodedMsg = ProtocolCodec.decode(ProtocolCodec.encode(msg))
        assertNotNull(decodedMsg)
        assertEquals("SEEK", decodedMsg?.action)
        assertEquals(42_000L, decodedMsg?.positionMs)
    }

    private fun mockRx(id: String, name: String) = ConnectedDevice(
        deviceId = id,
        deviceName = name,
        isHost = false,
        assignedPosition = null,
        screenIndex = null,
        ipAddress = "192.168.1.25",
        isAuthenticated = true
    )
}
