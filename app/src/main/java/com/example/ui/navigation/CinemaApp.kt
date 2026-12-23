package com.example.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.domain.models.ScreenPosition
import com.example.domain.models.SyncHealth
import com.example.ui.calibration.CalibrationScreen
import com.example.ui.home.HomeScreen
import com.example.ui.host.HostScreen
import com.example.ui.player.PlayerScreen
import com.example.ui.receiver.ReceiverScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CinemaAmberContainer
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.viewmodel.CinemaViewModel

object CinemaRoutes {
    const val HOME = "home"
    const val HOST = "host"
    const val RECEIVER = "receiver"
    const val CALIBRATION = "calibration"
    const val SETTINGS = "settings"
    const val PLAYER = "player"
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val mainTabs = listOf(
    NavTab(CinemaRoutes.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    NavTab(CinemaRoutes.HOST, R.string.nav_host, Icons.Rounded.Cast, Icons.Outlined.Cast),
    NavTab(CinemaRoutes.RECEIVER, R.string.nav_receiver, Icons.Rounded.QrCodeScanner, Icons.Outlined.QrCodeScanner),
    NavTab(CinemaRoutes.CALIBRATION, R.string.nav_calibrate, Icons.Rounded.Tune, Icons.Outlined.Tune),
    NavTab(CinemaRoutes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
fun CinemaApp(viewModel: CinemaViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: CinemaRoutes.HOME
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recentMovies by viewModel.recentMovies.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()

    val hostDevices by viewModel.hostDevices.collectAsStateWithLifecycle()
    val hostSessionActive by viewModel.hostSessionActive.collectAsStateWithLifecycle()
    val hostQrJson by viewModel.hostQrJson.collectAsStateWithLifecycle()
    val hostPin by viewModel.hostPin.collectAsStateWithLifecycle()
    val hostIp by viewModel.hostIp.collectAsStateWithLifecycle()
    val hostHttpPort by viewModel.hostHttpPort.collectAsStateWithLifecycle()
    val hostWsPort by viewModel.hostWsPort.collectAsStateWithLifecycle()
    val hostWebRtcPeers by viewModel.hostWebRtcPeers.collectAsStateWithLifecycle()

    val rxConnected by viewModel.receiverConnected.collectAsStateWithLifecycle()
    val rxStatus by viewModel.receiverStatus.collectAsStateWithLifecycle()
    val rxPosition by viewModel.receiverPosition.collectAsStateWithLifecycle()
    val rxIndex by viewModel.receiverIndex.collectAsStateWithLifecycle()
    val rxScreenCount by viewModel.receiverScreenCount.collectAsStateWithLifecycle()
    val rxMovieInfo by viewModel.receiverMovieInfo.collectAsStateWithLifecycle()
    val rxSyncHealth by viewModel.receiverSyncHealth.collectAsStateWithLifecycle()
    val rxWebRtcConnected by viewModel.receiverWebRtcConnected.collectAsStateWithLifecycle()
    val rxError by viewModel.receiverError.collectAsStateWithLifecycle()
    val rxAudioMode by viewModel.receiverAudioMode.collectAsStateWithLifecycle()

    val playerSnapshot by viewModel.playerSnapshot.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearBanner()
    }

    val navigateTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val showChrome = currentRoute != CinemaRoutes.PLAYER

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
    ) {
        val useRail = maxWidth >= 600.dp && showChrome

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    containerColor = ObsidianSurface,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                ) {
                    mainTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTab(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CinemaAmber,
                                selectedTextColor = CinemaAmber,
                                indicatorColor = CinemaAmberContainer,
                                unselectedIconColor = InkMuted,
                                unselectedTextColor = InkMuted
                            )
                        )
                    }
                }
            }

            Scaffold(
                containerColor = ObsidianVoid,
                contentWindowInsets = if (showChrome) WindowInsets.safeDrawing else WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showChrome && !useRail) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            mainTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = CinemaAmber,
                                        selectedTextColor = CinemaAmber,
                                        indicatorColor = CinemaAmberContainer,
                                        unselectedIconColor = InkMuted,
                                        unselectedTextColor = InkMuted
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = CinemaRoutes.HOME
                    ) {
                        composable(CinemaRoutes.HOME) {
                            HomeScreen(
                                localIp = uiState.localIpAddress,
                                screenCount = uiState.screenCount,
                                recentMovies = recentMovies,
                                onCreateCinema = { navigateTab(CinemaRoutes.HOST) },
                                onJoinCinema = { navigateTab(CinemaRoutes.RECEIVER) },
                                onOpenCalibration = { navigateTab(CinemaRoutes.CALIBRATION) },
                                onOpenSettings = { navigateTab(CinemaRoutes.SETTINGS) },
                                onSelectRecentMovie = { movie ->
                                    viewModel.loadRecentMovie(movie)
                                    navigateTab(CinemaRoutes.HOST)
                                },
                                onDeleteRecentMovie = viewModel::removeRecentMovie
                            )
                        }

                        composable(CinemaRoutes.HOST) {
                            HostScreen(
                                screenCount = uiState.screenCount,
                                hostPosition = uiState.hostPosition,
                                selectedMovie = uiState.selectedMovie,
                                compatibilityReport = uiState.compatibilityReport,
                                isInspectingMovie = uiState.isInspectingMovie,
                                sessionActive = hostSessionActive,
                                hostIp = hostIp,
                                httpPort = hostHttpPort,
                                wsPort = hostWsPort,
                                pin = hostPin,
                                qrJson = hostQrJson,
                                devices = hostDevices,
                                webRtcPeerCount = hostWebRtcPeers,
                                onSelectMovieUri = viewModel::selectLocalMovie,
                                onScreenCountChange = viewModel::setScreenCount,
                                onHostPositionChange = viewModel::setHostPosition,
                                onReassignDevice = viewModel::reassignDevice,
                                onRefreshCompatibility = viewModel::refreshCompatibility,
                                onStartRoom = viewModel::startHostRoom,
                                onEndRoom = viewModel::endHostRoom,
                                onStartCinemaPlayback = { soloPreview ->
                                    viewModel.prepareHostPlayer(testPatternFallback = soloPreview)
                                    navController.navigate(CinemaRoutes.PLAYER)
                                }
                            )
                        }

                        composable(CinemaRoutes.RECEIVER) {
                            ReceiverScreen(
                                deviceName = preferences.deviceName,
                                isConnected = rxConnected,
                                connectionStatus = rxStatus,
                                assignedPosition = rxPosition,
                                assignedIndex = rxIndex,
                                screenCount = rxScreenCount,
                                movieInfo = rxMovieInfo,
                                syncHealth = rxSyncHealth,
                                webRtcConnected = rxWebRtcConnected,
                                errorMessage = rxError,
                                onDeviceNameChange = viewModel::setDeviceName,
                                onQrScanned = viewModel::connectReceiverWithQr,
                                onManualConnect = viewModel::connectReceiverManual,
                                onDisconnect = viewModel::disconnectReceiver,
                                onOpenPlayer = {
                                    viewModel.prepareReceiverPlayer()
                                    navController.navigate(CinemaRoutes.PLAYER)
                                }
                            )
                        }

                        composable(CinemaRoutes.CALIBRATION) {
                            CalibrationScreen(
                                screenCount = uiState.screenCount,
                                position = uiState.hostPosition,
                                calibration = uiState.calibrationDraft,
                                flashActive = uiState.calibrationFlashActive,
                                onUpdateCalibration = viewModel::updateCalibrationDraft,
                                onPositionChange = viewModel::setHostPosition,
                                onFlashTest = viewModel::triggerPositionTestFlash,
                                onSave = viewModel::saveCalibration,
                                onReset = viewModel::resetCalibration
                            )
                        }

                        composable(CinemaRoutes.SETTINGS) {
                            SettingsScreen(
                                preferences = preferences,
                                localIp = uiState.localIpAddress,
                                httpPort = hostHttpPort,
                                wsPort = hostWsPort,
                                sessionActive = hostSessionActive,
                                onDeviceNameChange = viewModel::setDeviceName,
                                onDefaultScreenCountChange = viewModel::setDefaultScreenCount,
                                onAudioModeChange = viewModel::setAudioRoutingMode,
                                onKeepAwakeChange = viewModel::setKeepScreenAwake,
                                onAutoReconnectChange = viewModel::setAutoReconnect,
                                onRefreshIp = viewModel::refreshLocalIp,
                                onClearCache = viewModel::clearStagedCache,
                                onClearHistory = viewModel::clearRecentMovies
                            )
                        }

                        composable(CinemaRoutes.PLAYER) {
                            val isHost = uiState.isHostMode
                            val activeCount = if (isHost) uiState.screenCount else rxScreenCount
                            val activePosition = if (isHost) {
                                uiState.hostPosition
                            } else {
                                rxPosition ?: ScreenPosition.BOTTOM
                            }
                            val activeIndex = if (isHost) {
                                ScreenPosition.indexOf(activePosition, activeCount)
                            } else {
                                rxIndex ?: (activeCount - 1)
                            }
                            val movieAr = if (isHost) {
                                uiState.selectedMovie?.aspectRatio ?: (16f / 9f)
                            } else {
                                val m = rxMovieInfo
                                if (m != null && m.height > 0) m.width.toFloat() / m.height.toFloat() else (16f / 9f)
                            }
                            val movieRot = if (isHost) {
                                uiState.selectedMovie?.rotationDegrees ?: 0
                            } else {
                                rxMovieInfo?.rotationDegrees ?: 0
                            }

                            PlayerScreen(
                                isHost = isHost,
                                screenIndex = activeIndex,
                                screenCount = activeCount,
                                position = activePosition,
                                videoAspectRatio = movieAr,
                                videoRotationDegrees = movieRot,
                                calibration = uiState.calibrationDraft,
                                testPatternMode = uiState.playerTestPatternOnly,
                                cinemaPlayer = viewModel.cinemaPlayer,
                                snapshot = playerSnapshot,
                                volume = uiState.localVolume,
                                brightness = uiState.screenBrightness,
                                playbackSpeed = uiState.playbackSpeed,
                                audioMode = if (isHost) preferences.audioRoutingMode else rxAudioMode,
                                connectedPeers = if (isHost) (hostDevices.size - 1).coerceAtLeast(0) else 1,
                                syncHealth = if (isHost) SyncHealth.SYNCED else rxSyncHealth,
                                keepScreenAwake = preferences.keepScreenAwake,
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onSeekTo = viewModel::seekTo,
                                onSpeedChange = viewModel::setPlaybackSpeed,
                                onVolumeChange = viewModel::setVolume,
                                onBrightnessChange = viewModel::setBrightness,
                                onAspectModeChange = viewModel::setAspectRatioModeQuick,
                                onEndAndBack = {
                                    viewModel.cinemaPlayer.pause()
                                    navController.popBackStack()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
