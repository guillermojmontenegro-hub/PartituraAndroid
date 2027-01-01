package com.guillermomontenegro.cleftone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.guillermomontenegro.cleftone.ui.theme.ThemeMode
import com.guillermomontenegro.cleftone.ui.theme.isDark
import com.guillermomontenegro.cleftone.ui.AppRoot
import com.guillermomontenegro.cleftone.ui.theme.ClefTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Antes de super.onCreate(): captura los atributos splash del tema del
        // manifest y conmuta la actividad a postSplashScreenTheme (Theme.Cleftone).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var mode by remember {
                mutableStateOf(ThemeMode.entries.find { it.name == prefs.getString("theme", null) }
                    ?: ThemeMode.SYSTEM)
            }
            val dark = mode.isDark(isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            ClefTheme(darkTheme = dark) {
                AppRoot(mode) {
                    mode = it
                    prefs.edit().putString("theme", it.name).apply()
                }
            }
        }
    }
}
