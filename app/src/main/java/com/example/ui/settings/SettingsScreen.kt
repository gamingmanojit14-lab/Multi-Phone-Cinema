package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.models.AppPreferences
import com.example.domain.models.AudioRoutingMode
import com.example.ui.components.SectionHeader
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SyncCyan

@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    localIp: String,
    httpPort: Int,
    wsPort: Int,
    sessionActive: Boolean,
    onDeviceNameChange: (String) -> Unit,
    onDefaultScreenCountChange: (Int) -> Unit,
    onAudioModeChange: (AudioRoutingMode) -> Unit,
    onKeepAwakeChange: (Boolean) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onRefreshIp: () -> Unit,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit
) {
    var nameDraft by remember(preferences.deviceName) { mutableStateOf(preferences.deviceName) }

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
                    title = stringResource(R.string.settings_title),
                    subtitle = "Device identity, audio routing, and offline LAN diagnostics"
                )
            }
        }

        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Device Identity & Default Stack", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = {
                            nameDraft = it
                            onDeviceNameChange(it)
                        },
                        label = { Text("Display Name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CinemaAmber,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = InkPrimary,
                            unfocusedTextColor = InkPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("settings_device_name_input")
                    )

                    Text("Default Screen Count", style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4).forEach { count ->
                            FilterChip(
                                selected = preferences.defaultScreenCount == count,
                                onClick = { onDefaultScreenCountChange(count) },
                                label = { Text("$count Phones") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberContainer,
                                    selectedLabelColor = CinemaAmber
                                ),
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Audio Routing Policy", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                    Text(
                        "Prevents duplicate echo audio across phones. Host Speaker is active by default.",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                    AudioRoutingMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.audioRoutingMode == mode,
                            onClick = { onAudioModeChange(mode) },
                            label = {
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(mode.label, style = MaterialTheme.typography.labelLarge)
                                    Text(mode.description, style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CinemaAmberContainer,
                                selectedLabelColor = CinemaAmber
                            ),
                            modifier = Modifier.fillMaxWidth().height(64.dp)
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow(
                        title = "Keep Screen Awake",
                        subtitle = "Prevent display sleep during synchronized cinema playback",
                        checked = preferences.keepScreenAwake,
                        onCheckedChange = onKeepAwakeChange
                    )
                    HorizontalDivider(color = ObsidianBorder)
                    ToggleRow(
                        title = "Auto-Reconnect Receivers",
                        subtitle = "Automatically recover WebSocket & WebRTC sessions after Wi-Fi drops",
                        checked = preferences.autoReconnect,
                        onCheckedChange = onAutoReconnectChange
                    )
                }
            }
        }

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
                        Text("LAN & Engine Diagnostics", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        IconButton(onClick = onRefreshIp) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh IP", tint = SyncCyan)
                        }
                    }
                    DiagnosticRow("Local IPv4", localIp)
                    DiagnosticRow("HTTP Range Server", if (sessionActive) "Active (:$httpPort)" else "Standby")
                    DiagnosticRow("WebSocket Signaling", if (sessionActive) "Active (:$wsPort)" else "Standby")
                    DiagnosticRow("Sync Transport", "WebRTC DataChannel + RFC 6455 WS")
                    DiagnosticRow("Renderer Pipeline", "OpenGL ES 2.0 + SurfaceTexture OES")
                    DiagnosticRow("Cloud Dependency", "None (100% offline LAN)")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onClearCache,
                    modifier = Modifier.weight(1f).height(48.dp),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Clear Staging")
                }
                OutlinedButton(
                    onClick = onClearHistory,
                    modifier = Modifier.weight(1f).height(48.dp),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Clear History")
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = InkPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianVoid,
                checkedTrackColor = CinemaAmber
            )
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
        Text(value, style = MaterialTheme.typography.labelMedium, color = InkPrimary)
    }
}
