package com.example.ui.components

import android.opengl.GLSurfaceView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.CompatibilityLevel
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.playback.CinemaPlayer
import com.example.renderer.OpenGLRenderer
import com.example.renderer.VerticalCropCalculator
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.SyncCyanContainer
import com.example.ui.theme.SyncEmerald
import com.example.ui.theme.WarningGold

@Composable
fun VerticalStackDiagram(
    screenCount: Int,
    hostPosition: ScreenPosition,
    devices: List<ConnectedDevice>,
    interactive: Boolean = false,
    onSelectHostPosition: ((ScreenPosition) -> Unit)? = null,
    highlightPosition: ScreenPosition? = null,
    modifier: Modifier = Modifier
) {
    val positions = ScreenPosition.positionsForCount(screenCount)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        positions.forEachIndexed { index, pos ->
            val slice = VerticalCropCalculator.calculateBaseSlice(index, screenCount)
            val assignedDevice = devices.firstOrNull { it.assignedPosition == pos }
            val isHostSlot = pos == hostPosition || assignedDevice?.isHost == true
            val isHighlighted = highlightPosition == pos
            val borderColor by animateColorAsState(
                targetValue = when {
                    isHighlighted -> SyncCyan
                    isHostSlot -> CinemaAmber
                    assignedDevice != null -> SyncCyan.copy(alpha = 0.75f)
                    else -> ObsidianBorder
                },
                label = "slot_border"
            )
            val bgBrush = when {
                isHostSlot -> Brush.horizontalGradient(
                    listOf(CinemaAmberContainer.copy(alpha = 0.9f), ObsidianCard)
                )
                assignedDevice != null -> Brush.horizontalGradient(
                    listOf(SyncCyanContainer.copy(alpha = 0.85f), ObsidianCard)
                )
                else -> Brush.horizontalGradient(listOf(ObsidianElevated, ObsidianSurface))
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("stack_slot_${pos.name.lowercase()}")
                    .clip(RoundedCornerShape(14.dp))
                    .then(
                        if (interactive && onSelectHostPosition != null) {
                            Modifier.clickable { onSelectHostPosition(pos) }
                        } else Modifier
                    ),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(if (isHostSlot || isHighlighted) 1.5.dp else 1.dp, borderColor),
                color = Color.Transparent
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgBrush)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        isHostSlot -> CinemaAmber.copy(alpha = 0.18f)
                                        assignedDevice != null -> SyncCyan.copy(alpha = 0.18f)
                                        else -> ObsidianBorder.copy(alpha = 0.35f)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhoneAndroid,
                                contentDescription = "${pos.label} screen slot",
                                tint = when {
                                    isHostSlot -> CinemaAmber
                                    assignedDevice != null -> SyncCyan
                                    else -> InkMuted
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${index + 1}. ${pos.label}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = InkPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                if (isHostSlot) {
                                    StatusPill(label = "HOST", color = CinemaAmber)
                                } else if (assignedDevice != null) {
                                    StatusPill(label = "PEER", color = SyncCyan)
                                }
                            }
                            Text(
                                text = when {
                                    assignedDevice != null -> assignedDevice.deviceName
                                    isHostSlot -> "This device (Authoritative Clock)"
                                    interactive -> "Tap to place Host here"
                                    else -> "Waiting for receiver..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "V %.2f–%.2f".format(slice.startV, slice.endV),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isHostSlot) CinemaAmber else SyncCyan
                        )
                        if (assignedDevice != null && !assignedDevice.isHost) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${assignedDevice.syncHealth.label} • ${assignedDevice.driftMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = syncHealthColor(assignedDevice.syncHealth)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.5f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CompatibilityBadge(level: CompatibilityLevel) {
    val (icon, color, text) = when (level) {
        CompatibilityLevel.OPTIMAL -> Triple(Icons.Rounded.CheckCircle, SyncEmerald, "OPTIMAL")
        CompatibilityLevel.WARNING -> Triple(Icons.Rounded.WarningAmber, WarningGold, "CAUTION")
        CompatibilityLevel.UNSUPPORTED -> Triple(Icons.Rounded.ErrorOutline, AlertCoral, "UNSUPPORTED")
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = text, tint = color, modifier = Modifier.size(14.dp))
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SyncDot(health: SyncHealth) {
    Box(
        modifier = Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(syncHealthColor(health))
    )
}

fun syncHealthColor(health: SyncHealth): Color = when (health) {
    SyncHealth.SYNCED -> SyncEmerald
    SyncHealth.MINOR_DRIFT -> WarningGold
    SyncHealth.RESYNCING -> CinemaAmber
    SyncHealth.BUFFERING -> SyncCyan
    SyncHealth.CONNECTING -> InkSecondary
    SyncHealth.DISCONNECTED -> AlertCoral
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun OpenGLVideoSurface(
    screenIndex: Int,
    screenCount: Int,
    videoAspectRatio: Float,
    videoRotationDegrees: Int,
    calibration: CalibrationSettings,
    testPatternMode: Boolean,
    flashHighlight: Boolean,
    cinemaPlayer: CinemaPlayer?,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var glViewRef = remember { arrayOfNulls<GLSurfaceView>(1) }
    val renderer = remember {
        OpenGLRenderer(
            onSurfaceReady = { surface ->
                cinemaPlayer?.attachSurface(surface)
            },
            onSurfaceReleased = { surface ->
                cinemaPlayer?.detachSurface(surface)
            }
        )
    }

    renderer.screenIndex = screenIndex
    renderer.screenCount = screenCount
    renderer.videoAspectRatio = videoAspectRatio
    renderer.videoRotationDegrees = videoRotationDegrees
    renderer.calibrationSettings = calibration
    renderer.testPatternMode = testPatternMode
    renderer.flashHighlight = flashHighlight

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> runCatching { glViewRef[0]?.onResume() }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> runCatching { glViewRef[0]?.onPause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val glView = glViewRef[0]
            glViewRef[0] = null
            if (glView != null) {
                runCatching {
                    glView.queueEvent {
                        renderer.releaseGlResources()
                    }
                    glView.onPause()
                }
            } else {
                cinemaPlayer?.detachSurface()
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                runCatching { setEGLConfigChooser(8, 8, 8, 8, 0, 0) }
                preserveEGLContextOnPause = true
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                glViewRef[0] = this
            }
        },
        update = { view ->
            glViewRef[0] = view
            view.requestRender()
        }
    )
}

fun formatTimecode(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) "%.2f GB".format(mb / 1024.0) else "%.1f MB".format(mb)
}
