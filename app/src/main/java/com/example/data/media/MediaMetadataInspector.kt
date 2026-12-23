package com.example.data.media

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.models.CompatibilityCheckItem
import com.example.domain.models.CompatibilityLevel
import com.example.domain.models.CompatibilityReport
import com.example.domain.models.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MediaMetadataInspector(private val context: Context) {

    suspend fun inspectUri(uri: Uri): VideoMetadata = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri) ?: "video/mp4"
        var fileName = "movie.mp4"
        var fileSizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !c.isNull(nameIdx)) fileName = c.getString(nameIdx)
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) fileSizeBytes = c.getLong(sizeIdx)
            }
        }

        val supportsSeekableFd = runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.statSize > 0L
            } ?: false
        }.getOrDefault(false)

        var width = 0
        var height = 0
        var durationMs = 0L
        var bitrateBps = 0L
        var rotation = 0
        var videoCodec = "unknown"
        var audioCodec = "none"
        var hasAudio = false
        var frameRate = 0f

        val retriever = MediaMetadataRetriever()
        runCatching {
            retriever.setDataSource(context, uri)
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val capturedRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            if (capturedRate != null && capturedRate > 0f) frameRate = capturedRate
        }
        runCatching { retriever.release() }

        val extractor = MediaExtractor()
        runCatching {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (trackMime.startsWith("video/")) {
                    videoCodec = trackMime
                    if (width == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                        width = format.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (height == 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        height = format.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (frameRate <= 0f && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        frameRate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                            .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
                    }
                } else if (trackMime.startsWith("audio/")) {
                    hasAudio = true
                    audioCodec = trackMime
                }
            }
        }
        runCatching { extractor.release() }

        if (bitrateBps <= 0L && fileSizeBytes > 0L && durationMs > 0L) {
            bitrateBps = (fileSizeBytes * 8L * 1000L) / durationMs
        }

        VideoMetadata(
            uriString = uri.toString(),
            fileName = fileName,
            mimeType = mimeType,
            fileSizeBytes = fileSizeBytes,
            durationMs = durationMs,
            width = width,
            height = height,
            frameRate = if (frameRate > 0f) frameRate else 30f,
            bitrateBps = bitrateBps,
            rotationDegrees = rotation,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            hasAudio = hasAudio,
            supportsSeekableFd = supportsSeekableFd
        )
    }

    fun evaluateCompatibility(metadata: VideoMetadata, screenCount: Int): CompatibilityReport {
        val items = mutableListOf<CompatibilityCheckItem>()

        // 1. Hardware decoder lookup
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        var hardwareDecoder: String? = null
        var anyDecoder: String? = null
        if (metadata.videoCodec != "unknown") {
            for (info in codecList.codecInfos) {
                if (info.isEncoder) continue
                if (info.supportedTypes.any { it.equals(metadata.videoCodec, ignoreCase = true) }) {
                    if (anyDecoder == null) anyDecoder = info.name
                    val isSoftware = info.name.startsWith("OMX.google.", ignoreCase = true) ||
                        info.name.startsWith("c2.android.", ignoreCase = true)
                    if (!isSoftware) {
                        hardwareDecoder = info.name
                        break
                    }
                }
            }
        }

        val decoderLevel = when {
            hardwareDecoder != null -> CompatibilityLevel.OPTIMAL
            anyDecoder != null -> CompatibilityLevel.WARNING
            metadata.videoCodec == "unknown" -> CompatibilityLevel.WARNING
            else -> CompatibilityLevel.UNSUPPORTED
        }
        items.add(
            CompatibilityCheckItem(
                name = "Video Codec & Decoder",
                value = hardwareDecoder ?: anyDecoder ?: metadata.videoCodec,
                level = decoderLevel,
                detail = when (decoderLevel) {
                    CompatibilityLevel.OPTIMAL -> "Hardware-accelerated decoding available"
                    CompatibilityLevel.WARNING -> "Software decoder fallback or unknown track MIME"
                    CompatibilityLevel.UNSUPPORTED -> "No decoder found for ${metadata.videoCodec}"
                }
            )
        )

        // 2. Resolution check
        val maxDim = maxOf(metadata.displayWidth, metadata.displayHeight)
        val resLevel = when {
            maxDim in 1..2560 -> CompatibilityLevel.OPTIMAL
            maxDim > 2560 -> CompatibilityLevel.WARNING
            else -> CompatibilityLevel.WARNING
        }
        items.add(
            CompatibilityCheckItem(
                name = "Source Resolution",
                value = if (maxDim > 0) "${metadata.displayWidth}×${metadata.displayHeight}" else "Unknown",
                level = resLevel,
                detail = if (maxDim > 2560) "4K+ source requires strong 5 GHz Wi-Fi throughput" else "Well-suited for multi-phone rendering"
            )
        )

        // 3. Bitrate & LAN throughput estimate
        val bitrateMbps = metadata.bitrateBps / 1_000_000f
        val aggregateMbps = bitrateMbps * (screenCount - 1).coerceAtLeast(1)
        val netLevel = when {
            aggregateMbps <= 35f -> CompatibilityLevel.OPTIMAL
            aggregateMbps <= 80f -> CompatibilityLevel.WARNING
            else -> CompatibilityLevel.WARNING
        }
        items.add(
            CompatibilityCheckItem(
                name = "Est. LAN Bandwidth (${screenCount - 1} peers)",
                value = "%.1f Mbps".format(aggregateMbps),
                level = netLevel,
                detail = if (netLevel == CompatibilityLevel.OPTIMAL) "Fits comfortably on local 2.4/5 GHz Wi-Fi" else "Use 5 GHz Wi-Fi or high-speed hotspot"
            )
        )

        // 4. Frame rate
        val fpsLevel = if (metadata.frameRate <= 61f) CompatibilityLevel.OPTIMAL else CompatibilityLevel.WARNING
        items.add(
            CompatibilityCheckItem(
                name = "Frame Rate",
                value = "%.1f fps".format(metadata.frameRate),
                level = fpsLevel,
                detail = if (fpsLevel == CompatibilityLevel.OPTIMAL) "Standard synchronized refresh cadence" else "High FPS may strain mid-range decoders"
            )
        )

        // 5. Available Memory
        val am = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val memLevel = when {
            availMb >= 512L -> CompatibilityLevel.OPTIMAL
            availMb >= 256L -> CompatibilityLevel.WARNING
            else -> CompatibilityLevel.WARNING
        }
        items.add(
            CompatibilityCheckItem(
                name = "Available RAM",
                value = "$availMb MB",
                level = memLevel,
                detail = if (memLevel == CompatibilityLevel.OPTIMAL) "Sufficient buffer headroom" else "Close background apps before playback"
            )
        )

        val overall = when {
            items.any { it.level == CompatibilityLevel.UNSUPPORTED } -> CompatibilityLevel.UNSUPPORTED
            items.any { it.level == CompatibilityLevel.WARNING } -> CompatibilityLevel.WARNING
            else -> CompatibilityLevel.OPTIMAL
        }

        val summary = when (overall) {
            CompatibilityLevel.OPTIMAL -> "Ready for full-quality synchronized screening"
            CompatibilityLevel.WARNING -> "Playable with minor hardware or Wi-Fi cautions"
            CompatibilityLevel.UNSUPPORTED -> "Codec unsupported by this device's MediaCodec"
        }

        val recommended = when (overall) {
            CompatibilityLevel.OPTIMAL -> "Original source preserved for all connected displays."
            CompatibilityLevel.WARNING -> "Connect all phones to the same 5 GHz Wi-Fi or Host hotspot."
            CompatibilityLevel.UNSUPPORTED -> "Select an H.264/HEVC MP4 file supported by all phones."
        }

        return CompatibilityReport(
            overallLevel = overall,
            summary = summary,
            recommendedAction = recommended,
            hardwareDecoderName = hardwareDecoder,
            availableMemoryMb = availMb,
            estimatedBitrateMbps = bitrateMbps,
            items = items
        )
    }
}
