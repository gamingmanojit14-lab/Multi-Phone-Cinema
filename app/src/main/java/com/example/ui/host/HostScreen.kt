package com.example.ui.host

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.permissions.QrCodeGenerator
import com.example.domain.models.CompatibilityLevel
import com.example.domain.models.CompatibilityReport
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.domain.models.VideoMetadata
import com.example.ui.components.CompatibilityBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncDot
import com.example.ui.components.VerticalStackDiagram
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimecode
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OnCinemaAmber
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.SyncEmerald
import com.example.ui.theme.WarningGold

@Composable
fun HostScreen(
    screenCount: Int,
    hostPosition: ScreenPosition,
    selectedMovie: VideoMetadata?,
    compatibilityReport: CompatibilityReport?,
    isInspectingMovie: Boolean,
    sessionActive: Boolean,
    hostIp: String,
    httpPort: Int,
    wsPort: Int,
    pin: String,
    qrJson: String,
    devices: List<ConnectedDevice>,
    webRtcPeerCount: Int,
    onSelectMovieUri: (android.net.Uri) -> Unit,
    onScreenCountChange: (Int) -> Unit,
    onHostPositionChange: (ScreenPosition) -> Unit,
    onReassignDevice: (String, ScreenPosition) -> Unit,
    onRefreshCompatibility: () -> Unit,
    onStartRoom: () -> Unit,
    onEndRoom: () -> Unit,
    onStartCinemaPlayback: (soloPreview: Boolean) -> Unit
) {
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSelectMovieUri(uri)
    }

    val missingSlots = remember(screenCount, devices, hostPosition) {
        val allowed = ScreenPosition.positionsForCount(screenCount)
        val assigned = devices.mapNotNull { it.assignedPosition }.toSet()
        if (devices.isEmpty()) allowed.filter { it != hostPosition } else allowed.filter { it !in assigned }
    }
    val allPositionsFilled = sessionActive && missingSlots.isEmpty()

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
                    title = stringResource(R.string.host_title),
                    subtitle = "Configure stack layout, select movie, and pair receivers over Wi-Fi"
                )
            }
        }

        // 1. Movie Picker Card
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, if (selectedMovie != null) CinemaAmber.copy(alpha = 0.45f) else ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CinemaAmberContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Movie, contentDescription = null, tint = CinemaAmber)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedMovie?.fileName ?: "No local movie selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selectedMovie != null) {
                                    "${selectedMovie.displayWidth}×${selectedMovie.displayHeight} • %.1f fps • ${formatTimecode(selectedMovie.durationMs)} • ${formatFileSize(selectedMovie.fileSizeBytes)}".format(selectedMovie.frameRate)
                                } else {
                                    "Pick a local MP4/MKV/MOV via Storage Access Framework"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary
                            )
                        }
                        if (isInspectingMovie) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = CinemaAmber,
                                strokeWidth = 2.dp
                            )
                        }
                    }

                    Button(
                        onClick = { filePicker.launch(arrayOf("video/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("select_movie_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinemaAmber,
                            contentColor = OnCinemaAmber
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (selectedMovie == null) stringResource(R.string.host_select_movie) else stringResource(R.string.host_change_movie),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 2. Display Stack Count + Interactive Host Position Selector
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.host_screen_count),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        StatusPill(label = "$screenCount PHONES", color = CinemaAmber)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(2, 3, 4).forEach { count ->
                            FilterChip(
                                selected = screenCount == count,
                                onClick = { onScreenCountChange(count) },
                                label = {
                                    Text(
                                        text = "$count Screens",
                                        modifier = Modifier.padding(vertical = 4.dp),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinemaAmberContainer,
                                    selectedLabelColor = CinemaAmber
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("screen_count_${count}_chip")
                            )
                        }
                    }

                    Text(
                        text = "Tap any screen slot below to assign the Host phone position:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )

                    VerticalStackDiagram(
                        screenCount = screenCount,
                        hostPosition = hostPosition,
                        devices = devices,
                        interactive = true,
                        onSelectHostPosition = onHostPositionChange
                    )
                }
            }
        }

        // 3. Auto Compatibility Check Card
        if (compatibilityReport != null) {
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
                            Text(
                                text = stringResource(R.string.host_compat_check),
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CompatibilityBadge(compatibilityReport.overallLevel)
                                IconButton(onClick = onRefreshCompatibility) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = stringResource(R.string.cd_refresh),
                                        tint = InkSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = compatibilityReport.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = compatibilityReport.recommendedAction,
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary
                        )

                        HorizontalDivider(color = ObsidianBorder)

                        compatibilityReport.items.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
                                    Text(item.detail, style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                }
                                Text(
                                    text = item.value,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when (item.level) {
                                        CompatibilityLevel.OPTIMAL -> SyncEmerald
                                        CompatibilityLevel.WARNING -> WarningGold
                                        CompatibilityLevel.UNSUPPORTED -> AlertCoral
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Open / Active Cinema Room + QR Code & PIN Panel
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, if (sessionActive) SyncCyan.copy(alpha = 0.5f) else ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Pairing & Local Servers", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                            Text(
                                text = if (sessionActive) "HTTP :$httpPort • WS :$wsPort • WebRTC Peers: $webRtcPeerCount" else "Starts embedded HTTP Range & WebSocket servers",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary
                            )
                        }
                        if (sessionActive) {
                            StatusPill("LIVE", SyncEmerald)
                        }
                    }

                    AnimatedVisibility(visible = sessionActive && qrJson.isNotBlank()) {
                        val qrBitmap = remember(qrJson) { QrCodeGenerator.generateQrBitmap(qrJson, 480) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .size(210.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White)
                                        .padding(10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = stringResource(R.string.cd_qr_code),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianCard,
                                border = BorderStroke(1.dp, ObsidianBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("ROOM PIN", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                        Text(
                                            text = pin.chunked(3).joinToString(" "),
                                            style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 2.sp),
                                            color = CinemaAmber
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("HOST IP", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                        Text(
                                            text = hostIp,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = SyncCyan
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!sessionActive) {
                        Button(
                            onClick = onStartRoom,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("start_room_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SyncCyan, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.host_start_server), fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onEndRoom,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("end_room_button"),
                            border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.7f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertCoral),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.host_end_session))
                        }
                    }
                }
            }
        }

        // 5. Connected Devices & Manual Position Reassignment
        if (sessionActive) {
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
                            Text(
                                text = stringResource(R.string.host_devices_connected),
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                            Text(
                                text = "${devices.size}/$screenCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (allPositionsFilled) SyncEmerald else WarningGold
                            )
                        }
                        if (missingSlots.isNotEmpty()) {
                            Text(
                                text = "Missing positions: ${missingSlots.joinToString { it.label }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = WarningGold
                            )
                        }
                        devices.forEach { device ->
                            DeviceAssignmentRow(
                                device = device,
                                screenCount = screenCount,
                                onReassign = { newPos -> onReassignDevice(device.deviceId, newPos) }
                            )
                        }
                    }
                }
            }
        }

        // 6. Start Cinema Playback Controls
        item {
            Column(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onStartCinemaPlayback(false) },
                    enabled = allPositionsFilled && selectedMovie != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_cinema_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaAmber,
                        contentColor = OnCinemaAmber
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = if (allPositionsFilled) stringResource(R.string.host_start_cinema) else "Waiting for all $screenCount devices...",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { onStartCinemaPlayback(selectedMovie == null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("preview_local_slice_button"),
                    border = BorderStroke(1.dp, ObsidianBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (selectedMovie != null) "Preview This Phone's Video Slice (${hostPosition.label})" else "Preview OpenGL Slice Test Pattern"
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceAssignmentRow(
    device: ConnectedDevice,
    screenCount: Int,
    onReassign: (ScreenPosition) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val positions = ScreenPosition.positionsForCount(screenCount)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        border = BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                SyncDot(device.syncHealth)
                Column {
                    Text(
                        text = device.deviceName + if (device.isHost) " (Host)" else "",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (device.isHost) {
                            "Authoritative Clock • ${device.ipAddress}"
                        } else {
                            "${device.ipAddress} • RTT ${device.rttMs}ms • Offset ${device.clockOffsetMs}ms • ${if (device.webRtcConnected) "WebRTC" else "WS"}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = InkMuted
                    )
                }
            }
            Box {
                OutlinedButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    border = BorderStroke(1.dp, if (device.isHost) CinemaAmber else SyncCyan),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = device.assignedPosition?.shortLabel ?: "SET",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (device.isHost) CinemaAmber else SyncCyan
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = ObsidianCard
                ) {
                    positions.forEach { pos ->
                        DropdownMenuItem(
                            text = { Text(pos.label, color = InkPrimary) },
                            onClick = {
                                menuExpanded = false
                                onReassign(pos)
                            }
                        )
                    }
                }
            }
        }
    }
}
