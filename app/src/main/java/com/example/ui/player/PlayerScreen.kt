package com.example.ui.player

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.AudioRoutingMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.playback.CinemaPlayer
import com.example.playback.PlayerSnapshot
import com.example.renderer.VerticalCropCalculator
import com.example.ui.components.OpenGLVideoSurface
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncDot
import com.example.ui.components.formatTimecode
import com.example.ui.components.syncHealthColor
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OnCinemaAmber
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.SyncEmerald

@Composable
fun PlayerScreen(
    isHost: Boolean,
    screenIndex: Int,
    screenCount: Int,
    position: ScreenPosition,
    videoAspectRatio: Float,
    videoRotationDegrees: Int,
    calibration: CalibrationSettings,
    testPatternMode: Boolean,
    cinemaPlayer: CinemaPlayer,
    snapshot: PlayerSnapshot,
    volume: Float,
    brightness: Float,
    playbackSpeed: Float,
    audioMode: AudioRoutingMode,
    connectedPeers: Int,
    syncHealth: SyncHealth,
    keepScreenAwake: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onAspectModeChange: (AspectRatioMode) -> Unit,
    onEndAndBack: () -> Unit
) {
    BackHandler { onEndAndBack() }

    val view = LocalView.current
    var controlsVisible by remember { mutableStateOf(true) }

    DisposableEffect(keepScreenAwake) {
        val window = (view.context as? Activity)?.window
        if (keepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(brightness) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val lp = window.attributes
        lp.screenBrightness = brightness.coerceIn(0.05f, 1.0f)
        window.attributes = lp
    }

    val slice = remember(screenIndex, screenCount) {
        VerticalCropCalculator.calculateBaseSlice(
            screenIndex.coerceIn(0, screenCount - 1),
            screenCount
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlsVisible = !controlsVisible }
    ) {
        // Real Hardware OpenGL ES 2.0 Vertical Crop Video Surface
        OpenGLVideoSurface(
            screenIndex = screenIndex.coerceIn(0, screenCount - 1),
            screenCount = screenCount,
            videoAspectRatio = videoAspectRatio,
            videoRotationDegrees = videoRotationDegrees,
            calibration = calibration,
            testPatternMode = testPatternMode,
            flashHighlight = false,
            cinemaPlayer = cinemaPlayer,
            modifier = Modifier.fillMaxSize()
        )

        if (snapshot.isBuffering && !testPatternMode) {
            CircularProgressIndicator(
                color = CinemaAmber,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
            )
        }

        if (!snapshot.errorMessage.isNullOrBlank() && !testPatternMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, AlertCoral)
            ) {
                Text(
                    text = snapshot.errorMessage,
                    color = AlertCoral,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // Translucent Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.78f),
                            0.25f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.88f)
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = onEndAndBack) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = InkPrimary
                            )
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${position.label} • ${screenIndex + 1}/$screenCount",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                                StatusPill(
                                    label = if (isHost) "HOST" else "RECEIVER",
                                    color = if (isHost) CinemaAmber else SyncCyan
                                )
                            }
                            Text(
                                text = "V %.3f–%.3f • %s".format(
                                    slice.startV,
                                    slice.endV,
                                    if (testPatternMode) "GLES Test Pattern" else audioMode.label
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        border = BorderStroke(0.5.dp, syncHealthColor(syncHealth).copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SyncDot(syncHealth)
                            Text(
                                text = if (isHost) "$connectedPeers peer(s)" else syncHealth.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = SyncEmerald
                            )
                        }
                    }
                }

                // Bottom Cinema HUD
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Aspect ratio quick chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AspectRatioMode.entries.forEach { mode ->
                            FilterChip(
                                selected = calibration.aspectRatioMode == mode,
                                onClick = { onAspectModeChange(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberContainer,
                                    selectedLabelColor = CinemaAmber
                                ),
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }
                    }

                    // Seek Bar
                    if (!testPatternMode) {
                        val duration = snapshot.durationMs.coerceAtLeast(1L)
                        val progress = (snapshot.currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                        Column {
                            Slider(
                                value = progress,
                                onValueChange = { frac -> onSeekTo((frac * duration).toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = CinemaAmber,
                                    activeTrackColor = CinemaAmber,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.fillMaxWidth().testTag("player_seek_slider")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(formatTimecode(snapshot.currentPositionMs), style = MaterialTheme.typography.labelSmall, color = InkPrimary)
                                Text(formatTimecode(snapshot.durationMs), style = MaterialTheme.typography.labelSmall, color = InkSecondary)
                            }
                        }

                        // Primary Transport Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onSeekTo((snapshot.currentPositionMs - 10_000L).coerceAtLeast(0L)) }
                            ) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 10 seconds", tint = InkPrimary, modifier = Modifier.size(30.dp))
                            }
                            Surface(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .testTag("player_play_pause_button")
                                    .clickable(onClick = onTogglePlayPause),
                                color = CinemaAmber,
                                shape = CircleShape
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (snapshot.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.cd_play_pause),
                                        tint = OnCinemaAmber,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onSeekTo((snapshot.currentPositionMs + 10_000L).coerceAtMost(duration)) }
                            ) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds", tint = InkPrimary, modifier = Modifier.size(30.dp))
                            }
                        }
                    }

                    // Volume + Brightness
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (!isHost && audioMode == AudioRoutingMode.HOST_ONLY) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Volume",
                            tint = if (isHost) InkPrimary else InkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Slider(
                            value = volume,
                            onValueChange = onVolumeChange,
                            enabled = isHost || audioMode == AudioRoutingMode.WEBRTC_MIX,
                            colors = SliderDefaults.colors(thumbColor = SyncCyan, activeTrackColor = SyncCyan),
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.BrightnessHigh,
                            contentDescription = "Brightness",
                            tint = CinemaAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Slider(
                            value = brightness,
                            onValueChange = onBrightnessChange,
                            valueRange = 0.1f..1f,
                            colors = SliderDefaults.colors(thumbColor = CinemaAmber, activeTrackColor = CinemaAmber),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Playback Speed & End Session
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSpeedChange(spd) },
                                    color = if (playbackSpeed == spd) SyncCyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                                    border = BorderStroke(0.5.dp, if (playbackSpeed == spd) SyncCyan else Color.White.copy(alpha = 0.2f)),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "${spd}x",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (playbackSpeed == spd) SyncCyan else InkPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .testTag("player_end_button")
                                .clickable(onClick = onEndAndBack),
                            color = AlertCoral.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = AlertCoral, modifier = Modifier.size(16.dp))
                                Text(stringResource(R.string.player_end_session), style = MaterialTheme.typography.labelLarge, color = AlertCoral)
                            }
                        }
                    }
                }
            }
        }
    }
}
