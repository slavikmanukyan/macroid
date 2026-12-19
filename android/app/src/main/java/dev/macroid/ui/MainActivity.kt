package dev.macroid.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.macroid.ui.navigation.MacroidNavHost
import dev.macroid.ui.theme.MacroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MacroidTheme {
                MacroidNavHost()
            }
        }
    }
}
