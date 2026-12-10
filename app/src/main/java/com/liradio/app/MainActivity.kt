package com.liradio.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.liradio.app.data.StationRepository
import com.liradio.app.timer.TimerScheduler
import com.liradio.app.ui.MainScreen
import com.liradio.app.ui.SplashScreen
import com.liradio.app.ui.theme.LiRadioTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }

        setContent {
            LiRadioTheme {
                LiRadioApp()
            }
        }
    }

    @Composable
    private fun LiRadioApp() {
        val showSplash = remember { mutableStateOf(true) }
        if (showSplash.value) {
            SplashScreen(onFinished = { showSplash.value = false })
        } else {
            MainScreen(
                repository = StationRepository.get(this),
                scheduler = TimerScheduler(this)
            )
        }
    }
}
