package com.glassnotes.dev

import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * Быстрая заметка — сразу окно записи голосом, без главного экрана.
 *
 * Входы: ярлык «Новая заметка» на иконке, системное действие CREATE_NOTE,
 * `am start -n com.glassnotes.app/com.glassnotes.dev.QuickAddActivity`.
 * Внутри тот же [RecordingScreen] с автостартом записи, что и у ярлыка «Записать»;
 * после сохранения окно закрывается, главный экран перечитывает базу на ON_RESUME.
 */
class QuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Настройки и палитра — те же, что у главного экрана, иначе окно выпадало бы из вида.
        runCatching {
            val settingsStore = NotesStore(applicationContext)
            Design.attach(applicationContext)
            AppSettings.applyAll(settingsStore)
            Design.setTheme(
                AppSettings.themeMode(settingsStore),
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES,
            )
            Log.i(TAG, "быстрая заметка: окно записи, вид %s".format(Design.style))
        }

        setContent {
            GlassTheme {
                RecordingScreen(
                    autoStart = true,
                    onClose = { finish() },
                )
            }
        }
    }

    /** Та же двухрежимная обёртка, что в MainActivity: Material You из обоев или стекло. */
    @Composable
    private fun GlassTheme(content: @Composable () -> Unit) {
        val scheme =
            remember(Design.light, Design.style) {
                if (Design.style == "material") M3.scheme(this, dark = !Design.light) else null
            }
        if (scheme == null) {
            MaterialTheme(
                colorScheme =
                    darkColorScheme(
                        primary = Color(0xFF8AB4F8),
                        surface = Color(0xFF17181C),
                        background = Color(0xFF101114),
                    ),
                content = content,
            )
            return
        }
        MaterialTheme(colorScheme = scheme, content = content)
    }

    companion object {
        const val TAG = "GlasNotesDev"
    }
}
