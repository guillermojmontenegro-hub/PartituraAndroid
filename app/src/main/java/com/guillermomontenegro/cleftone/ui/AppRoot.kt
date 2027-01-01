package com.guillermomontenegro.cleftone.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.data.ScoreStore
import com.guillermomontenegro.cleftone.ui.editor.EditorScreen
import com.guillermomontenegro.cleftone.ui.pdf.PdfReaderScreen
import com.guillermomontenegro.cleftone.ui.reader.ReaderScreen
import com.guillermomontenegro.cleftone.ui.home.HomeScreen
import com.guillermomontenegro.cleftone.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File

private sealed interface AppScreen {
    data object Home : AppScreen
    data class Reader(val savedId: String, val score: Score) : AppScreen
    data class Editor(val savedId: String, val initial: Score) : AppScreen
    data class PdfDocument(val file: File) : AppScreen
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
            onOpenEditor = { id, score -> screen = AppScreen.Editor(id, score) },
            onOpenPdf = { file -> screen = AppScreen.PdfDocument(file) }
        )
        is AppScreen.Reader -> ReaderScreen(s.savedId, s.score, store) {
            screen = AppScreen.Home
        }
        is AppScreen.PdfDocument -> PdfReaderScreen(s.file) {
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
