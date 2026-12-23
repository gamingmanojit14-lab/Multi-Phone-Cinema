package com.example

import android.app.Application
import com.example.data.database.CinemaDatabase
import com.example.data.media.MediaMetadataInspector
import com.example.data.repositories.CalibrationRepository
import com.example.data.repositories.PreferencesRepository
import com.example.data.repositories.RecentMoviesRepository
import com.example.playback.AudioController
import com.example.playback.CinemaPlayer
import com.example.playback.PlaybackCoordinator
import com.example.session.HostSessionManager
import com.example.session.ReceiverSessionManager

class CinemaApplication : Application() {
    lateinit var database: CinemaDatabase
        private set
    lateinit var recentMoviesRepository: RecentMoviesRepository
        private set
    lateinit var calibrationRepository: CalibrationRepository
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var metadataInspector: MediaMetadataInspector
        private set
    lateinit var hostSessionManager: HostSessionManager
        private set
    lateinit var receiverSessionManager: ReceiverSessionManager
        private set
    lateinit var cinemaPlayer: CinemaPlayer
        private set
    lateinit var audioController: AudioController
        private set
    lateinit var playbackCoordinator: PlaybackCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        database = CinemaDatabase.getInstance(this)
        recentMoviesRepository = RecentMoviesRepository(database.recentMovieDao())
        calibrationRepository = CalibrationRepository(database.calibrationDao())
        preferencesRepository = PreferencesRepository(this)
        metadataInspector = MediaMetadataInspector(this)
        hostSessionManager = HostSessionManager(this)
        receiverSessionManager = ReceiverSessionManager(this)
        cinemaPlayer = CinemaPlayer(this)
        audioController = AudioController(this)
        playbackCoordinator = PlaybackCoordinator(
            context = this,
            player = cinemaPlayer,
            audioController = audioController,
            hostManager = hostSessionManager,
            receiverManager = receiverSessionManager
        )
    }
}
