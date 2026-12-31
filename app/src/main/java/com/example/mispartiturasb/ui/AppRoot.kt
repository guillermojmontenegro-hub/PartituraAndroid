package com.example.mispartiturasb.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.data.ScoreStore
import com.example.mispartiturasb.ui.editor.EditorScreen
import com.example.mispartiturasb.ui.reader.ReaderScreen
import com.example.mispartiturasb.ui.home.HomeScreen
import com.example.mispartiturasb.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Reader(val savedId: String, val score: Score) : AppScreen
    data class Editor(val savedId: String, val initial: Score) : AppScreen
}

@Composable
fun AppRoot(theme: ThemeMode, onTheme: (ThemeMode) -> Unit) {
    val context = LocalContext.current
    val store = remember { ScoreStore(context.applicationContext) }
    var screen by remember { mutableStateOf<AppScreen>(AppScreen.Home) }

    when (val s = screen) {
        is AppScreen.Home -> HomeScreen(
            store = store,
            theme = theme,
            onTheme = onTheme,
            onRead = { id, score -> screen = AppScreen.Reader(id, score) },
            onOpenEditor = { id, score -> screen = AppScreen.Editor(id, score) }
        )
        is AppScreen.Reader -> ReaderScreen(s.savedId, s.score, store) {
            screen = AppScreen.Home
        }
        is AppScreen.Editor -> EditorScreen(
            savedId = s.savedId,
            initialScore = s.initial,
            store = store,
            onExit = { finalScore ->
                // Guardado final síncrono antes de salir, por si el autoguardado aún no había corrido.
                runCatching { runBlocking(Dispatchers.IO) { store.save(s.savedId, finalScore) } }
                screen = AppScreen.Home
            }
        )
    }
}
