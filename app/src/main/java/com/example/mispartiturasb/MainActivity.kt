package com.example.mispartiturasb

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import com.example.mispartiturasb.ui.theme.ThemeMode
import com.example.mispartiturasb.ui.AppRoot
import com.example.mispartiturasb.ui.theme.MisPartiturasBTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var mode by remember {
                mutableStateOf(ThemeMode.entries.find { it.name == prefs.getString("theme", null) }
                    ?: ThemeMode.SYSTEM)
            }
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MisPartiturasBTheme(darkTheme = dark) {
                AppRoot(mode) {
                    mode = it
                    prefs.edit().putString("theme", it.name).apply()
                }
            }
        }
    }
}
