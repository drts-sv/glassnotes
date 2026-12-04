package com.glassnotes.dev

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp

/**
 * Быстрое добавление заметки текстом: отдельное окно без главного экрана.
 *
 * Входы: ярлык «Новая заметка» на иконке, системное действие CREATE_NOTE,
 * `am start -n com.glassnotes.app/com.glassnotes.dev.QuickAddActivity`.
 * Заметка пишется тем же [NotesStore.add], что и голосовая, поэтому список
 * подхватывает её на возврате (NotesScreen перечитывает базу по ON_RESUME).
 */
class QuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = NotesStore(applicationContext)
        Log.i(TAG, "быстрая заметка: окно открыто")

        setContent {
            val scheme = M3.scheme(this, isSystemInDarkTheme())
            MaterialTheme(colorScheme = scheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var text by remember { mutableStateOf("") }
                    val focus = remember { FocusRequester() }
                    // Клавиатура и курсор сразу в поле: одно касание меньше.
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.systemBars)
                                .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Новая заметка",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            modifier = Modifier.fillMaxWidth().weight(1f).focusRequester(focus),
                            placeholder = { Text("Что записать?") },
                            shape = RoundedCornerShape(18.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    val body = text.trim()
                                    if (body.isEmpty()) {
                                        finish()
                                        return@Button
                                    }
                                    val id = store.add(body)
                                    Log.i(TAG, "быстрая заметка: id=$id, символов ${body.length}")
                                    Ui.toast(this@QuickAddActivity, "Заметка добавлена")
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(52.dp),
                            ) {
                                Text("Сохранить")
                            }
                            OutlinedButton(
                                onClick = { finish() },
                                modifier = Modifier.width(120.dp).height(52.dp),
                            ) {
                                Text("Отмена")
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val TAG = "GlasNotesDev"
    }
}
