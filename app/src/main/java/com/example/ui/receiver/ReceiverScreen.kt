package com.example.ui.receiver

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.permissions.QrCodeAnalyzer
import com.example.domain.models.ConnectedDevice
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.session.ReceiverMovieInfo
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.SyncDot
import com.example.ui.components.VerticalStackDiagram
import com.example.ui.components.formatTimecode
import com.example.ui.components.syncHealthColor
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.OnSyncCyan
import com.example.ui.theme.SyncCyan
import com.example.ui.theme.SyncEmerald
import java.util.concurrent.Executors

@Composable
fun ReceiverScreen(
    deviceName: String,
    isConnected: Boolean,
    connectionStatus: String,
    assignedPosition: ScreenPosition?,
    assignedIndex: Int?,
    screenCount: Int,
    movieInfo: ReceiverMovieInfo?,
    syncHealth: SyncHealth,
    webRtcConnected: Boolean,
    errorMessage: String?,
    onDeviceNameChange: (String) -> Unit,
    onQrScanned: (String) -> Boolean,
    onManualConnect: (ip: String, wsPort: Int, pin: String) -> Unit,
    onDisconnect: () -> Unit,
    onOpenPlayer: () -> Unit
) {
    val context = LocalContext.current
    var showScanner by remember { mutableStateOf(false) }
    var hostIpInput by remember { mutableStateOf("192.168.43.1") }
    var wsPortInput by remember { mutableStateOf("8766") }
    var pinInput by remember { mutableStateOf("") }
    var editableName by remember(deviceName) { mutableStateOf(deviceName) }
    var permissionDeniedMsg by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDeniedMsg = null
            showScanner = true
        } else {
            permissionDeniedMsg = context.getString(R.string.camera_permission_rationale)
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SyncCyan,
        unfocusedBorderColor = ObsidianBorder,
        focusedTextColor = InkPrimary,
        unfocusedTextColor = InkPrimary,
        focusedLabelColor = SyncCyan,
        unfocusedLabelColor = InkSecondary,
        cursorColor = SyncCyan
    )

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
                    title = stringResource(R.string.receiver_title),
                    subtitle = "Pair offline via QR code or manual Host IP and 6-digit PIN"
                )
            }
        }

        // Live Connection Status Card
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(
                    1.dp,
                    when {
                        isConnected && assignedPosition != null -> SyncEmerald.copy(alpha = 0.55f)
                        errorMessage != null -> AlertCoral.copy(alpha = 0.6f)
                        else -> ObsidianBorder
                    }
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SyncDot(syncHealth)
                            Text(
                                text = if (isConnected) "Connected" else "Standby",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                        }
                        StatusPill(
                            label = if (webRtcConnected) "WEBRTC LIVE" else syncHealth.label.uppercase(),
                            color = if (webRtcConnected) SyncEmerald else syncHealthColor(syncHealth)
                        )
                    }
                    Text(
                        text = connectionStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = AlertCoral
                        )
                    }
                    if (movieInfo != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianCard,
                            border = BorderStroke(1.dp, ObsidianBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Movie Ready from Host", style = MaterialTheme.typography.labelSmall, color = SyncEmerald)
                                    Text(movieInfo.name, style = MaterialTheme.typography.titleMedium, color = InkPrimary, maxLines = 1)
                                    Text(
                                        "${movieInfo.width}×${movieInfo.height} • ${formatTimecode(movieInfo.durationMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InkMuted
                                    )
                                }
                                StatusPill("HTTP RANGE", SyncCyan)
                            }
                        }
                    }
                }
            }
        }

        // Assigned Position Visualizer when paired
        if (assignedPosition != null) {
            item {
                Card(
                    modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                    border = BorderStroke(1.dp, SyncCyan.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Assigned Screen Region", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                            StatusPill("${assignedPosition.label} (${(assignedIndex ?: 0) + 1}/$screenCount)", SyncCyan)
                        }
                        VerticalStackDiagram(
                            screenCount = screenCount,
                            hostPosition = ScreenPosition.positionsForCount(screenCount)
                                .firstOrNull { it != assignedPosition } ?: ScreenPosition.TOP,
                            devices = listOf(
                                ConnectedDevice(
                                    deviceId = "self",
                                    deviceName = editableName,
                                    isHost = false,
                                    assignedPosition = assignedPosition,
                                    screenIndex = assignedIndex,
                                    ipAddress = "This device",
                                    isAuthenticated = true,
                                    syncHealth = syncHealth,
                                    webRtcConnected = webRtcConnected
                                )
                            ),
                            highlightPosition = assignedPosition
                        )
                        Button(
                            onClick = onOpenPlayer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("receiver_open_player_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = if (movieInfo != null) "Enter Synchronized Cinema" else "Preview Slice Test Pattern",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Offline QR Scanner Section
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.receiver_scan_qr), style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        if (showScanner) {
                            IconButton(onClick = { showScanner = false }) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_close), tint = InkSecondary)
                            }
                        }
                    }

                    AnimatedVisibility(visible = showScanner) {
                        OfflineQrScannerBox(
                            onQrDecoded = { text ->
                                if (onQrScanned(text)) {
                                    showScanner = false
                                }
                            }
                        )
                    }

                    if (!permissionDeniedMsg.isNullOrBlank()) {
                        Text(permissionDeniedMsg!!, style = MaterialTheme.typography.labelSmall, color = AlertCoral)
                    }

                    if (!showScanner) {
                        Button(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    showScanner = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("scan_qr_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = SyncCyan, contentColor = OnSyncCyan),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.receiver_scan_qr), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Manual IP + PIN Pairing Card
        item {
            Card(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ObsidianElevated),
                border = BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.receiver_enter_pin), style = MaterialTheme.typography.titleMedium, color = InkPrimary)

                    OutlinedTextField(
                        value = editableName,
                        onValueChange = {
                            editableName = it
                            onDeviceNameChange(it)
                        },
                        label = { Text("Device Name") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("device_name_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = hostIpInput,
                            onValueChange = { hostIpInput = it },
                            label = { Text("Host IP Address") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.weight(1.5f).testTag("host_ip_input")
                        )
                        OutlinedTextField(
                            value = wsPortInput,
                            onValueChange = { wsPortInput = it.filter(Char::isDigit).take(5) },
                            label = { Text("WS Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = fieldColors,
                            modifier = Modifier.weight(0.9f).testTag("host_port_input")
                        )
                    }

                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter(Char::isDigit).take(6) },
                        label = { Text("6-Digit Cinema PIN") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("pin_input")
                    )

                    if (!isConnected) {
                        Button(
                            onClick = {
                                val port = wsPortInput.toIntOrNull() ?: 8766
                                onManualConnect(hostIpInput, port, pinInput)
                            },
                            enabled = hostIpInput.isNotBlank() && pinInput.length == 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("connect_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.receiver_connect), fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("disconnect_button"),
                            border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.7f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertCoral),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.receiver_disconnect))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfflineQrScannerBox(
    onQrDecoded: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ObsidianCard)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    cameraProviderFuture.addListener({
                        runCatching {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(surfaceProvider)
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also {
                                    it.setAnalyzer(executor, QrCodeAnalyzer(onQrDecoded))
                                }
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                }
            }
        )
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(160.dp)
                .background(androidx.compose.ui.graphics.Color.Transparent)
                .padding(2.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(2.dp, SyncCyan)
            ) {}
        }
    }
}
