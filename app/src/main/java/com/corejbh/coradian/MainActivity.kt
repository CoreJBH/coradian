package com.corejbh.coradian

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.corejbh.coradian.ui.CoradianApp
import com.corejbh.coradian.ui.theme.CoradianTheme
import com.corejbh.coradian.ui.theme.Ink

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge, with transparent bars over the app's own night field.
        // Every screen pads itself with WindowInsets.safeDrawing, so nothing
        // sits under the status or navigation bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            CoradianTheme {
                Surface(color = Ink.Night, modifier = Modifier.fillMaxSize()) {
                    CoradianApp()
                }
            }
        }
    }
}
