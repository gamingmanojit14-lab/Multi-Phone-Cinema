package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.navigation.CinemaApp
import com.example.ui.theme.MultiPhoneCinemaTheme
import com.example.viewmodel.CinemaViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MultiPhoneCinemaTheme {
                val cinemaViewModel: CinemaViewModel = viewModel()
                CinemaApp(viewModel = cinemaViewModel)
            }
        }
    }
}
