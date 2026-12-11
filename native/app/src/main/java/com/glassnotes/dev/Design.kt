package com.glassnotes.dev

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Значения взяты из боевого приложения (`index.html`, `ThemeBridge.java`), а не придуманы:
 * дизайн переносится числами, иначе он «похож», но не тот.
 *
 * Два вида: `glass` — стекло GlasNote (как было), `material` — Material You 3, как в штатных
 * приложениях Pixel: цвета берутся из обоев, карточки — обычные M3-поверхности. Экраны о виде
 * не знают, имена цветов те же.
 */
object Design {
    /**
     * Тема — числа из `body.dark` / `body.light` боевого приложения, а не на глаз:
     * стекло 28 30 42 против 252 253 255, текст white / #1a1c2c против
     * rgba(230,235,255,0.9) / #2c3e66, рамка 0.10 белого против 0.10 чёрного.
     */
    var light by mutableStateOf(false)
        private set

    /** Режим из настроек: "auto" | "dark" | "light" — храним как есть, чтобы показать выбор. */
    var themeMode by mutableStateOf("auto")
        private set

    /** Вид интерфейса: "glass" — стекло GlasNote, "material" — Material You 3. */
    var style by mutableStateOf("material")
        private set

    private var app: Context? = null
    private var palette: ColorScheme? = null
    private var paletteKey = ""

    /** Контекст нужен для системной палитры: геттеры цветов не композиция и контекста не имеют. */
    fun attach(context: Context) {
        app = context.applicationContext
    }

    fun applyStyle(mode: String) {
        style = if (mode == "glass") "glass" else "material"
    }

    /** Схема Material 3; пересчитывается только при смене светлоты, а не на каждый кадр. */
    fun m3(): ColorScheme? {
        val context = app ?: return null
        val key = if (light) "light" else "dark"
        palette?.let { if (paletteKey == key) return it }
        val made = M3.scheme(context, dark = !light)
        palette = made
        paletteKey = key
        return made
    }

    /** Цвет в текущем стиле: стекло (тёмный/светлый) или Material 3. */
    private fun pick(
        glassDark: Color,
        glassLight: Color,
        fromM3: (ColorScheme) -> Color,
    ): Color {
        if (style == "material") m3()?.let { return fromM3(it) }
        return if (light) glassLight else glassDark
    }

    /** Переключить тему: auto идёт за системой (isSystemInDarkTheme). */
    fun setTheme(
        mode: String,
        systemDark: Boolean,
    ) {
        themeMode = mode
        light =
            when (mode) {
                "light" -> true
                "dark" -> false
                else -> !systemDark
            }
    }

    /** --glass-rgb: 28 30 42 (тёмная) / 252 253 255 (светлая); в Material — surface. */
    val glassRgb: Color
        get() = pick(Color(0xFF13151D), Color(0xFFFCFDFF)) { it.surface }

    /**
     * --card-alpha. Именно состояние, а не обычная переменная: раньше ползунок менял число,
     * но Compose не знал об изменении, и карточки (они в LazyColumn со стабильными ключами)
     * оставались с прежней плотностью — перерисовывалась только карточка заголовка.
     */
    var cardAlpha by mutableStateOf(0.80f)

    /** --app-veil: матовая подложка под всем приложением. */
    var veil by mutableStateOf(0.35f)

    /** --bg-blur: 14px */
    var backdropBlur by mutableStateOf(14.dp)

    /** --surface-border / --glass-border; в Material — контур схемы. */
    val border: Color
        get() = pick(Color(0x1AFFFFFF), Color(0x1A000000)) { it.outlineVariant }

    /** Верхняя светлая кромка «парящего» стекла. */
    val highlight: Color
        get() = pick(Color(0x33FFFFFF), Color(0xB3FFFFFF)) { it.surfaceVariant }

    /**
     * Мягкая подложка/разделитель под тему: на тёмном стекле — белая, в светлой теме — чёрная.
     * Без этого плитки настроек в светлой теме становились невидимыми (белое на белом).
     */
    fun tint(alpha: Float): Color =
        pick(Color.White.copy(alpha = alpha), Color.Black.copy(alpha = alpha)) {
            it.onSurface.copy(alpha = alpha * 0.5f)
        }

    /**
     * Фон приложения — тот же вертикальный градиент, что за списком. Нужен экранам, которые
     * открываются поверх (утреннее ревью на весь экран): иначе композиция «экран в экране»
     * выглядит как всплывающая карточка, а не как отдельный экран.
     */
    fun appBackground(): Brush =
        if (style == "material") {
            val base = m3()?.background ?: Color(0xFF101114)
            Brush.verticalGradient(listOf(base, base))
        } else if (light) {
            Brush.verticalGradient(listOf(Color(0xFFE8EDF5), Color(0xFFD0D8E8)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF192337), Color(0xFF0A0C12)))
        }

    /**
     * Подложка «чуть светлее/темнее фона» для плиток, полей и строк списка.
     * Белые 6 % в светлой теме невидимы — там это затемнение (аудит светлой темы, 12.11.2026).
     */
    val surfaceSoft: Color
        get() = pick(Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.05f)) { it.surfaceVariant }

    /**
     * Фон карточки: в стекле — стекло с плотностью [cardAlpha], в Material — поверхность M3
     * (как карточки в CallScribe и штатных приложениях Pixel).
     */
    val cardSurface: Color
        get() =
            pick(glassRgb.copy(alpha = cardAlpha), glassRgb.copy(alpha = cardAlpha)) {
                it.surfaceContainerHigh
            }

    /** Заголовок сворачиваемой группы (было «белый 0.75»): в светлой теме — тёмный. */
    val labelSoft: Color
        get() = pick(Color.White.copy(alpha = 0.75f), Color(0xFF1A1C2C).copy(alpha = 0.78f)) { it.onSurfaceVariant }

    /** Мелкая приглушённая подпись-капс (было «белый 0.3»): в светлой теме — тёмный. */
    val labelDim: Color
        get() = pick(Color.White.copy(alpha = 0.30f), Color(0xFF1A1C2C).copy(alpha = 0.55f)) {
            it.onSurfaceVariant.copy(alpha = 0.80f)
        }

    /** --text-primary / --text-secondary */
    val textPrimary: Color
        get() = pick(Color.White, Color(0xFF1A1C2C)) { it.onSurface }
    val textSecondary: Color
        get() = pick(Color(0xE6E6EBFF), Color(0xFF2C3E66)) { it.onSurfaceVariant }

    /**
     * Текст поверх цветной плашки (бейдж категории, активный чип). В светлой теме белый
     * на полупрозрачном цвете не читался (#107) — там берём основной цвет текста.
     */
    val chipText: Color
        get() = if (light) Color(0xFF1A1C2C) else Color.White

    /**
     * Текст поверх заливки акцентом. В монохромной палитре Pixel primary почти белый — белый
     * текст на такой кнопке не читался (баг #212), поэтому цвет считается по яркости заливки.
     */
    val onAccent: Color
        get() = onFill(accentDefault)

    /** Текст поверх произвольной заливки: тёмный на светлой, белый на тёмной. */
    fun onFill(fill: Color): Color =
        if (0.299f * fill.red + 0.587f * fill.green + 0.114f * fill.blue > 0.62f) {
            Color(0xFF1A1C2C)
        } else {
            Color.White
        }

    /** --accent: #007aff (в Material — primary схемы). */
    val accentDefault: Color
        get() = pick(Color(0xFF007AFF), Color(0xFF007AFF)) { it.primary }

    /** --tab-done-color: #34c759 (в Material — tertiary схемы). */
    val done: Color
        get() = Color(0xFF34C759)

    /** цвет кнопки «Стоп»: border rgba(255,59,48,0.4), background rgba(255,59,48,0.15) */
    val stopRed: Color
        get() = pick(Color(0xFFFF3B30), Color(0xFFFF3B30)) { it.error }

    // ---- размеры (CSS px) ----
    /** padding у .glass-app: 0.35rem сверху + инсет, 0.8rem по бокам, 0.4rem снизу */
    val padTop = 5.6.dp
    val padSide = 12.8.dp
    val padBottom = 6.4.dp

    /** .cancel-fab: 130px (116px на узких экранах) */
    val fab = 130.dp
    val fabIcon = 52.dp

    /**
     * .rec-cat-chip: в приложении padding 9px 15px, radius 12px, min-height 42px, font 0.9rem.
     * Владелец просил чипы крупнее — размеры увеличены примерно в 1.25 раза (42 → 52 px и т. д.).
     */
    val chipPadH = 20.dp
    val chipPadV = 13.dp
    val chipRadius = 14.dp
    val chipMinHeight = 52.dp
    val chipGap = 10.dp
    val chipFont = 16.5.sp

    /**
     * Шкала шрифтов. До неё размеры задавались в 181 месте руками, и в коде жили 26 значений,
     * включая случайные дробные (13.6, 12.5, 11.2). Семь ступеней покрывают всё: 11 · 12 · 13 ·
     * 15 · 17 · 20 · 26. Меняется здесь — меняется во всём приложении.
     */
    val textMicro = 11.sp

    val textCaption = 12.sp

    val textSmall = 13.sp

    val textBody = 15.sp

    val textBodyLarge = 17.sp

    val textTitle = 20.sp

    val textHeadline = 26.sp

    /**
     * Свечение кнопки. В приложении это box-shadow (`0 0 calc(10px + 30px*level) accent`), то есть
     * мягкое размытие; владелец сказал, что сплошное пятно по формуле 0.22 + 0.7·уровень слишком яркое,
     * поэтому здесь тише: 0.04 … 0.18.
     */
    const val glowAlphaMin = 0.04f
    const val glowAlphaRange = 0.14f
    val glowRadiusMin = 10.dp
    val glowRadiusMax = 40.dp

    /**
     * Подложка групп и полей (шапка списка, строка поиска, карточки настроек): в Material —
     * поверхность M3, в стекле — прежняя лёгкая вуаль 6 %.
     */
    val groupSurface: Color
        get() = pick(tint(0.06f), tint(0.06f)) { it.surfaceContainerHigh }

    /** Фон выбранной плитки: в Material — secondaryContainer, в стекле — акцент 12 %. */
    fun selectedFill(accent: Color): Color =
        pick(accent.copy(alpha = 0.12f), accent.copy(alpha = 0.12f)) { it.secondaryContainer }

    /** Текст на выбранной плитке: в Material — onSecondaryContainer. */
    fun selectedText(accent: Color): Color =
        pick(Design.textPrimary, Design.textPrimary) { it.onSecondaryContainer }

    /** Рамка выбранной плитки: в Material контур не нужен, плашку держит цвет. */
    fun selectedBorder(accent: Color): Color =
        pick(accent.copy(alpha = 0.25f), accent.copy(alpha = 0.25f)) { Color.Transparent }

    /** Скругление карточки: в Material — 24 dp (M3 Expressive, как карточки Pixel), в стекле — 14 dp. */
    fun cardRadius(): Dp = if (style == "material") 24.dp else 14.dp

    /** М3: контейнер чипа/сегмента — «капсула». В стекле — прежние 14 dp. */
    fun chipShape(): androidx.compose.foundation.shape.RoundedCornerShape =
        if (style == "material") {
            androidx.compose.foundation.shape.RoundedCornerShape(50)
        } else {
            androidx.compose.foundation.shape.RoundedCornerShape(chipRadius)
        }

    /** М3: крупный заголовок экрана (displaySmall 30 sp платформы Pixel). */
    val textDisplay = 30.sp

    /**
     * Фон карточки списка. В стекле — градиент «парящего» стекла (верх плотнее, низ прозрачнее),
     * в Material — ровная поверхность M3, как карточки в CallScribe и приложениях Pixel.
     */
    fun cardBrush(): Brush =
        if (style == "material") {
            Brush.verticalGradient(listOf(cardSurface, cardSurface))
        } else {
            Brush.verticalGradient(
                listOf(
                    glassRgb.copy(alpha = (cardAlpha + 0.08f).coerceIn(0.05f, 0.98f)),
                    glassRgb.copy(alpha = (cardAlpha - 0.12f).coerceIn(0.02f, 0.95f)),
                ),
            )
        }

    /**
     * Заливка главной кнопки. `systemAccent` берёт system_accent1_200 — в тёмной теме Material You
     * это светлый пастельный тон: плашка выходила почти белой, да ещё и с белой подписью, то есть
     * кнопка просто не читалась. Светлый акцент плавно темнеем по оттенку до средней яркости.
     */
    fun accentFill(accent: Color): Color {
        val r = accent.red
        val g = accent.green
        val b = accent.blue
        val chroma = maxOf(r, g, b) - minOf(r, g, b)
        // Акцент почти без цвета (монохромная палитра Pixel: primary чёрный в светлой теме и
        // белый в тёмной) давал то чёрную, то светло-серую кнопку. Для заливки берём брендовый
        // синий, а не primary, иначе кнопка сливается с фоном или выглядит чужеродно.
        val base = if (chroma < 0.08f) Color(0xFF007AFF) else accent
        val luminance = 0.299f * base.red + 0.587f * base.green + 0.114f * base.blue
        // Белая подпись нужна контраст ≥3:1 — это яркость плашки около 0,22.
        if (luminance <= 0.24f) return base
        val k = 0.24f / luminance
        return Color(base.red * k, base.green * k, base.blue * k, base.alpha)
    }

    /**
     * Главная кнопка («Сохранить», «Прикрепить», «Экспорт», «Скачать», выбранная вкладка).
     * Пара собрана здесь, чтобы заливка и подпись никогда не расходились: раньше заливку писали
     * `accent.copy(alpha = 0.92f)`, а подпись — `Color.White`, и в монохромной теме выходило
     * светло-серое на светлом (#212), а в светлой — чёрное на чёрном.
     */
    fun btnFill(accent: Color): Color = accentFill(accent)

    fun btnText(accent: Color): Color = onFill(accentFill(accent))

    fun btnBorder(accent: Color): Color = btnText(accent).copy(alpha = 0.30f)

    /**
     * Активный цвет тумблеров, ползунков и индикаторов. Без этого они берут `primary` из темы,
     * а в монохромной палитре это чёрный (светлая тема) или белый (тёмная) — рядом с синими
     * кнопками выглядело разнобоем.
     */
    val controlTint: Color
        get() = accentFill(accentDefault)

    val onControlTint: Color
        get() = onFill(controlTint)
}

/**
 * Акцент из системной палитры — та же логика, что в `ThemeBridge` боевого приложения:
 * `system_accent1_200`, иначе `system_accent1_500`; на Android < 12 палитры нет.
 *
 * В виде Material акцент берём из схемы M3 (`primary`) — тогда кнопки и чипы совпадают
 * с остальными приложениями Pixel, а не с брендовым синим.
 */
fun systemAccent(context: Context): Color {
    if (Design.style == "material") {
        Design.m3()?.let { return it.primary }
    }
    if (Build.VERSION.SDK_INT < 31) return Design.accentDefault
    val value = firstColor(context, "system_accent1_200", "system_accent1_500")
    return if (value != 0) Color(value) else Design.accentDefault
}

/** Цвет текста на акценте — по яркости акцента (в боевом приложении это --on-accent). */
fun onAccent(accent: Color): Color {
    val luminance = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
    return if (luminance > 0.6f) Color(0xFF101114) else Color.White
}

private fun firstColor(
    context: Context,
    vararg names: String,
): Int {
    for (name in names) {
        val id = context.resources.getIdentifier(name, "color", "android")
        if (id == 0) continue
        try {
            val value = context.getColor(id)
            if (value != 0) return value
        } catch (_: Throwable) {
        }
    }
    return 0
}

/**
 * Фон приложения: обои пользователя с размытием + матирование, как `backdrop-filter` в боевом
 * приложении. В виде Material — ровный фон схемы: обои с размытием в обычном приложении Pixel
 * читались бы как чужой фон.
 */
@Composable
fun GlassBackdrop() {
    val context = LocalContext.current
    val wallpaper = remember { runCatching { WallpaperManager.getInstance(context).drawable }.getOrNull() }

    Box(modifier = Modifier.fillMaxSize()) {
        if (Design.style == "material") {
            Box(modifier = Modifier.fillMaxSize().background(Design.glassRgb))
            return@Box
        }
        if (Design.light) {
            // body.light: --bg-start #e8edf5, --bg-end #d0d8e8 — обои в светлой теме не показываем,
            // иначе тёмный текст на фотографии нечитаем.
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFFE8EDF5), Color(0xFFD0D8E8)))),
            )
        } else if (wallpaper != null && Build.VERSION.SDK_INT >= 31) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        setImageDrawable(wallpaper)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                modifier = Modifier.fillMaxSize().blur(Design.backdropBlur),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xF2192337), Color(0xFF0A0C12)),
                            ),
                        ),
            )
        }

        // Матовая подложка: без неё на светлых обоях текст нечитаем (то же решение, что в приложении).
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        if (Design.light) {
                            Color.White.copy(alpha = Design.veil * 0.8f)
                        } else {
                            Design.glassRgb.copy(alpha = Design.veil)
                        },
                    ),
        )
    }
}
