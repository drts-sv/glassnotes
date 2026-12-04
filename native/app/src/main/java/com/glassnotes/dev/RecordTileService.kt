package com.glassnotes.dev

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log

/**
 * #195: быстрый вызов записи — плитка в шторке. Тап открывает приложение сразу на экране записи
 * (тот же путь, что кнопка микрофона: extra `record`).
 *
 * Ссылка `glasnote://record` нужна, чтобы система не переиспользовала старый интент:
 * без неё повторный тап может «открыть приложение» без нового запуска записи.
 */
class RecordTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "Записать"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = "заметка на ходу"
            }
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent =
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("glasnote://record")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("record", true)
            }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi =
                    PendingIntent.getActivity(
                        this,
                        7901,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            Log.i("GlasNotesDev", "плитка шторки: старт записи")
        }.onFailure { Log.w("GlasNotesDev", "плитка шторки: не удалось открыть запись", it) }
    }
}
