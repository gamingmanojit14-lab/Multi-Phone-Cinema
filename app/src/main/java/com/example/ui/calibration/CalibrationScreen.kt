package com.example.ui.calibration

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.models.AspectRatioMode
import com.example.domain.models.CalibrationSettings
import com.example.domain.models.ScreenPosition
import com.example.renderer.VerticalCropCalculator
import com.example.ui.components.OpenGLVideoSurface
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OnCinemaAmber
import com.example.ui.theme.SyncCyan

@Composable
fun CalibrationScreen(
    screenCount: Int,
    position: ScreenPosition,
    calibration: CalibrationSettings,
    flashActive: Boolean,
    onUpdateCalibration: ((CalibrationSettings) -> CalibrationSettings) -> Unit,
    onPositionChange: (ScreenPosition) -> Unit,
    onFlashTest: () -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit
) {
    val positions = ScreenPosition.positionsForCount(screenCount)
    val index = positions.indexOf(position).coerceAtLeast(0)
    val region = remember(index, screenCount, calibration) {
        VerticalCropCalculator.calculateRegion(
            screenIndex = index,
            screenCount = screenCount,
            videoAspectRatio = 16f / 9f,
            singleDisplayAspectRatio = calibration.phoneAspectRatio,
            calibration = calibration
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Column(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                SectionHeader(
                    title = stringResource(R.string.calibration_title),
                    subtitle = "Fine-tune OpenGL ES vertical slice geometry, bezel gaps, and zoom"
                )
            }
        }

        // Live GLES Calibration Test Pattern Preview
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, if (flashActive) CinemaAmber else SyncCyan.copy(alpha = 0.5f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    OpenGLVideoSurface(
                        screenIndex = index,
                        screenCount = screenCount,
                        videoAspectRatio = 16f / 9f,
                        videoRotationDegrees = 0,
                        calibration = calibration,
                        testPatternMode = true,
                        flashHighlight = flashActive,
                        cinemaPlayer = null,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.68f),
                        border = BorderStroke(0.5.dp, CinemaAmber)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = "${position.label} • ${index + 1}/$screenCount",
                                style = MaterialTheme.typography.labelLarge,
                                color = CinemaAmber,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "U %.2f..%.2f  V %.3f..%.3f".format(
                                    region.startU, region.endU, region.startV, region.endV
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = InkPrimary
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = "LIVE GLES 2.0 TEST PATTERN",
                            style = MaterialTheme.typography.labelSmall,
                            color = SyncCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Position Test Selector
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Verify Position Slice", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        StatusPill("${screenCount}-SCREEN STACK", SyncCyan)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        positions.forEach { pos ->
                            FilterChip(
                                selected = pos == position,
                                onClick = { onPositionChange(pos) },
                                label = { Text(pos.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberContainer,
                                    selectedLabelColor = CinemaAmber
                                ),
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onFlashTest,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("flash_position_button"),
                        border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CinemaAmber),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.FlashOn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Flash Position Identification")
                    }
                }
            }
        }

        // Aspect Ratio Modes
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aspect Ratio Mode", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectRatioMode.entries.forEach { mode ->
                            FilterChip(
                                selected = calibration.aspectRatioMode == mode,
                                onClick = { onUpdateCalibration { it.copy(aspectRatioMode = mode) } },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberContainer,
                                    selectedLabelColor = CinemaAmber
                                ),
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }
                    }
                    Text(
                        text = calibration.aspectRatioMode.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                }
            }
        }

        // Fine Geometry Sliders
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CalibrationSlider(
                        label = "Vertical Zoom",
                        valueText = "%.2fx".format(calibration.verticalZoom),
                        value = calibration.verticalZoom,
                        valueRange = 0.5f..2.5f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(verticalZoom = v) } }
                    )
                    CalibrationSlider(
                        label = "Horizontal Zoom",
                        valueText = "%.2fx".format(calibration.horizontalZoom),
                        value = calibration.horizontalZoom,
                        valueRange = 0.5f..2.5f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(horizontalZoom = v) } }
                    )
                    CalibrationSlider(
                        label = "Bezel Compensation Gap",
                        valueText = "%.1f%%".format(calibration.bezelCompensationPercent),
                        value = calibration.bezelCompensationPercent,
                        valueRange = 0f..15f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(bezelCompensationPercent = v) } }
                    )
                    CalibrationSlider(
                        label = "Crop Boundary Adjustment",
                        valueText = "%+.3f".format(calibration.cropBoundaryOffset),
                        value = calibration.cropBoundaryOffset,
                        valueRange = -0.06f..0.06f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(cropBoundaryOffset = v) } }
                    )
                    CalibrationSlider(
                        label = "Vertical Alignment",
                        valueText = "%+.2f".format(calibration.verticalAlignment),
                        value = calibration.verticalAlignment,
                        valueRange = -0.35f..0.35f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(verticalAlignment = v) } }
                    )
                    CalibrationSlider(
                        label = "Black Bar Opacity",
                        valueText = "%.0f%%".format(calibration.blackBarOpacity * 100f),
                        value = calibration.blackBarOpacity,
                        valueRange = 0f..1f,
                        onValueChange = { v -> onUpdateCalibration { it.copy(blackBarOpacity = v) } }
                    )
                }
            }
        }

        // Save / Reset
        item {
            Row(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f).height(50.dp).testTag("reset_calibration_button"),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.calibration_reset))
                }
                Button(
                    onClick = onSave,
                    modifier = Modifier.weight(1.3f).height(50.dp).testTag("save_calibration_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = OnCinemaAmber),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.calibration_save), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CalibrationSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = CinemaAmber)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = CinemaAmber,
                activeTrackColor = CinemaAmber,
                inactiveTrackColor = ObsidianBorder
            )
        )
    }
}
