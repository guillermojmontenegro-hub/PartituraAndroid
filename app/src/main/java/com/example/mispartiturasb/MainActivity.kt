package com.example.mispartiturasb

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.mispartiturasb.ui.AppRoot
import com.example.mispartiturasb.ui.theme.MisPartiturasBTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MisPartiturasBTheme {
                AppRoot()
            }
        }
    }
}
