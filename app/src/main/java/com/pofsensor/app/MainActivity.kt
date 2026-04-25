package com.pofsensor.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.pofsensor.app.ui.navigation.POFNavHost
import com.pofsensor.app.ui.theme.POFSensorAppTheme

/**
 * Single-activity host. All screens are Composables driven by Navigation Compose.
 * No XML layouts — v2.1 §2.1.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Keep the screen awake while the activity is foregrounded. The ROI setup
        // needs the torch ON + live preview running for extended alignment time
        // without the device locking. Capture sessions in Module 3+ will additionally
        // acquire a WakeLock inside BurstCaptureService.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            POFSensorAppTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    POFNavHost()
                }
            }
        }
    }
}
