package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.example.ai.configureAppCheck
import com.example.ui.MainScreen
import com.example.ui.theme.StudioDarkBg
import com.example.ui.theme.VideoCraftTheme
import com.example.viewmodel.VideoStudioViewModel

class MainActivity : ComponentActivity() {

    private val studioViewModel: VideoStudioViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            VideoCraftTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = StudioDarkBg
                ) {
                    MainScreen(viewModel = studioViewModel)
                }
            }
        }
    }
}
