package com.glassnotes.dev

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * Палитра Material You 3 — та же, что у системных приложений на Pixel: цвета берутся из обоев
 * (`dynamicLightColorScheme` / `dynamicDarkColorScheme`), поэтому интерфейс попадает в общую
 * палитру телефона без ручного подбора.
 *
 * Ниже Android 12 системной палитры нет — тогда остаётся базовая схема Material 3.
 */
object M3 {

    fun scheme(context: Context, dark: Boolean): ColorScheme {
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
        }
        return if (dark) darkColorScheme() else lightColorScheme()
    }
}
