package com.glassnotes.dev

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.gigapisar.model.ModelManager
import ru.gigapisar.speech.GigaAmOnnxRecognizer
import kotlin.math.roundToInt

private const val TAG = "GlasNotesDev"

/**
 * Настройки — окно как `#settingsModal` в боевом приложении: центрированная стеклянная карточка
 * (max 420, радиус 40, поля 1.8/1.5rem), заголовок «⚙️ Настройки» с крестиком 36 и разделы-аккордеоны
 * (🎨 Тема и стекло, 🎛 График записи, ⏱ Таймеры, 🏷 Категории, ⏰ Время по умолчанию,
 * 🌅 Утреннее ревью, 🧠 Модель, ↺ Сброс) плюс кнопка «✓ Применить».
 *
 * Ползунки графика записи переехали сюда с экрана записи: там остался только сам график.
 * Значения пишутся в таблицу `kv` в момент отпускания ползунка, поэтому окно можно закрыть
 * крестиком без потери настроек.
 */
@Composable
fun SettingsScreen(
    store: NotesStore,
    accent: Color,
    onClose: () -> Unit,
    onExport: () -> Unit = {},
    onImport: () -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current

    var glass by remember {
        mutableFloatStateOf(AppSettings.int(store, AppSettings.GLASS_ALPHA, AppSettings.DEFAULT_GLASS_ALPHA, 15..95).toFloat())
    }
    var veil by remember {
        mutableFloatStateOf(AppSettings.int(store, AppSettings.APP_VEIL, AppSettings.DEFAULT_APP_VEIL, 0..90).toFloat())
    }
    var blur by remember {
        mutableFloatStateOf(AppSettings.int(store, AppSettings.BG_BLUR, AppSettings.DEFAULT_BG_BLUR, 0..40).toFloat())
    }
    // Тема: "auto" — за системой (isSystemInDarkTheme), иначе явный выбор.
    val systemDark = isSystemInDarkTheme()
    var themeMode by remember { mutableStateOf(AppSettings.themeMode(store)) }
    // Вид интерфейса: "material" — Material You как в приложениях Pixel, "glass" — стекло.
    var uiStyle by remember { mutableStateOf(AppSettings.uiStyle(store)) }

    // График записи: числа по умолчанию — из боевого (шкала 65 дБ, порог 0.11, кривая 0.54).
    var dbWindow by remember { mutableFloatStateOf(store.getKv("dbWindow")?.toFloatOrNull() ?: 65f) }
    var noiseGate by remember { mutableFloatStateOf(store.getKv("noiseGate")?.toFloatOrNull() ?: 0.11f) }
    var curve by remember { mutableFloatStateOf(store.getKv("curve")?.toFloatOrNull() ?: 0.54f) }
    // 1.0.64: настройки потоков распознавания убраны — ONNX сам подбирает потоки.

    var silenceSec by remember { mutableFloatStateOf(store.getKv("silenceSec")?.toFloatOrNull() ?: 3f) }

    var catSheetSec by remember {
        mutableFloatStateOf(AppSettings.num(store, AppSettings.CAT_SHEET_SEC, AppSettings.DEFAULT_CAT_SHEET_SEC.toFloat(), 0f..15f))
    }

    // Удержание свайпа: сколько держать карточку за порогом, чтобы сработало действие.
    var holdDoneSec by remember {
        mutableFloatStateOf(AppSettings.num(store, AppSettings.HOLD_DONE_SEC, AppSettings.DEFAULT_HOLD_DONE_SEC.toFloat(), 0f..10f))
    }
    var holdDeleteSec by remember {
        mutableFloatStateOf(
            AppSettings.num(store, AppSettings.HOLD_DELETE_SEC, AppSettings.DEFAULT_HOLD_DELETE_SEC.toFloat(), 0f..10f),
        )
    }

    // Зона свайпа от края карточки, % ширины. Временная настройка: владелец подбирает под палец.
    var swipeEdgePct by remember {
        mutableFloatStateOf(
            AppSettings.num(
                store,
                AppSettings.SWIPE_EDGE_PCT,
                AppSettings.DEFAULT_SWIPE_EDGE_PCT.toFloat(),
                5f..60f,
            ),
        )
    }

    // Сколько дней хранить выполненные заметки: 0 — не удалять (заметка #68).
    var doneRetention by remember {
        mutableFloatStateOf(
            AppSettings.int(store, AppSettings.DONE_RETENTION_DAYS, AppSettings.DEFAULT_DONE_RETENTION_DAYS, 0..365).toFloat(),
        )
    }

    var askCategory by remember { mutableStateOf(AppSettings.flag(store, AppSettings.ASK_CATEGORY, true)) }
    var voiceCategory by remember { mutableStateOf(AppSettings.flag(store, AppSettings.VOICE_CATEGORY, true)) }
    var filler by remember { mutableStateOf(AppSettings.flag(store, AppSettings.FILLER, true)) }

    var fabPos by remember { mutableStateOf(store.getKv("fabPos") ?: "right") }
    // Размер кнопки записи: 40…130 dp, по умолчанию 83 (было 46, просили крупнее).
    var fabSize by remember { mutableStateOf(store.getKv("fabSize")?.toFloatOrNull() ?: 83f) }
    // Предел одной заметки: 10…120 с (было 3…60, просили минимум 10).
    var recordMaxSec by remember {
        mutableStateOf((store.getKv("recordMaxSec")?.toFloatOrNull() ?: 30f).coerceIn(10f, 120f))
    }

    // Ключ DeepSeek живёт в Android Keystore (ApiKeyStore), в базе и в APK его нет.
    // Открытая копия из старых версий переносится и стирается при первом открытии настроек.
    val (dsStored, dsMoved) = ApiKeyStore.takeOver(context, DeepSeek.KEY, store.getKv(DeepSeek.KEY))
    if (dsMoved) store.setKv(DeepSeek.KEY, "")
    var dsKey by remember { mutableStateOf(dsStored) }
    var dsDraft by remember { mutableStateOf(dsStored) }
    var dsOpen by remember { mutableStateOf(false) }
    var dsShow by remember { mutableStateOf(false) }

    // #84: доступ к контактам — только по кнопке. Без него кружок контакта на заметке
    // не появится и фамилия из текста не подставится.
    var contactsOpen by remember { mutableStateOf(false) }
    var contactsGranted by remember { mutableStateOf(Contacts.hasAccess(context)) }
    // Второй рубильник — поверх разрешения: можно оставить доступ, но не искать контакты в тексте.
    var contactsOn by remember { mutableStateOf(AppSettings.flag(store, AppSettings.CONTACTS, true)) }
    val contactsLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { ok ->
            contactsGranted = ok
            Contacts.invalidate()
            android.util.Log.i("GlasNotesDev", "доступ к контактам: %s".format(if (ok) "разрешён" else "отклонён"))
        }

    // Общая папка Download/GigaAM: модель одна на GlasNote и CallScribe.
    var sharedReady by remember { mutableStateOf(runCatching { ModelManager(context).sharedReady() }.getOrDefault(false)) }
    var sharing by remember { mutableStateOf(false) }
    var hasStorage by remember { mutableStateOf(runCatching { ModelManager(context).canUseDirect() }.getOrDefault(false)) }
    var sharePercent by remember { mutableIntStateOf(0) }
    val shareScope = androidx.compose.runtime.rememberCoroutineScope()

    var reviewOn by remember { mutableStateOf(AppSettings.flag(store, AppSettings.REVIEW_ENABLED, true)) }
    var reviewTime by remember { mutableStateOf(store.getKv(Reminders.REVIEW_TIME_KEY) ?: Reminders.DEFAULT_REVIEW_TIME) }

    val times = remember { HashMap<String, String>() }
    for (row in AppSettings.timeRows) {
        if (!times.containsKey(row.second)) times[row.second] = AppSettings.periodTime(store, row.second)
    }
    // Время меняется системным диалогом: текстовое поле «ЧЧ:ММ» требовало попасть
    // пальцем в цифры и молча ничего не сохраняло при опечатке.
    val setTime: (String, String) -> Unit = { key, text ->
        if (key == "review") {
            reviewTime = text
            store.setKv(Reminders.REVIEW_TIME_KEY, text)
            Reminders.scheduleReview(context)
        } else {
            times[key] = text
            store.setKv(AppSettings.timeKey(key), text)
            TimeDefaults.load(store)
        }
        Log.i(TAG, "настройки: время %s = %s".format(key, text))
    }

    var openTheme by remember { mutableStateOf(true) }
    var openWave by remember { mutableStateOf(false) }
    var openTimers by remember { mutableStateOf(false) }
    var openSwipes by remember { mutableStateOf(false) }
    var openCats by remember { mutableStateOf(false) }
    var openTimes by remember { mutableStateOf(false) }
    var openReview by remember { mutableStateOf(false) }
    var openModel by remember { mutableStateOf(false) }
    var openData by remember { mutableStateOf(false) }
    var openAbout by remember { mutableStateOf(false) }
    var openLicenses by remember { mutableStateOf(false) }
    // Сброс живёт фолдером внутри «О приложении»: случайно не нажмётся.
    var resetOpen by remember { mutableStateOf(false) }

    var model by remember {
        mutableStateOf(
            runCatching {
                val manager = ModelManager(context)
                val installed = manager.isInstalled()
                val sizeMb = if (installed) manager.modelFile.length() / (1024 * 1024) else 0L
                installed to sizeMb
            }.getOrElse { false to 0L },
        )
    }

    // #110/#111: докачка модели из настроек, но качает foreground-сервис: экран можно гасить.
    var downloadState by remember { mutableStateOf(ModelDownloadService.state(context)) }
    var progress by remember { mutableIntStateOf(ModelDownloadService.progress(context)) }
    var downloadError by remember { mutableStateOf(ModelDownloadService.message(context)) }
    var wifiOnly by remember { mutableStateOf(AppSettings.flag(store, "model_wifi_only", true)) }
    // Сколько уже скачано в .part: при обрыве следующая попытка продолжит с этого места.
    var partial by remember { mutableStateOf(runCatching { ModelManager(context).partialBytes() }.getOrDefault(0L)) }
    val downloading = downloadState == ModelDownloadService.STATE_RUNNING
    var batteryExempt by remember { mutableStateOf(SettingsScreenHelpers.ignoringBattery(context)) }

    // Модель из общей папки: GlasNote и CallScribe читают ОДНИ файлы (242 МБ не качать дважды).
    var manualDir by remember { mutableStateOf(runCatching { ModelManager(context).manualDirName() }.getOrNull()) }
    val modelFolderLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                ModelManager(context).setManualTree(uri)
            }
            val manager = ModelManager(context)
            manualDir = manager.manualDirName()
            val ok = manager.isInstalled()
            model = ok to runCatching { manager.modelFile.length() / (1024 * 1024) }.getOrDefault(0L)
            if (!ok) {
                downloadError = "В папке нет модели v4: нужны model.int8.onnx, preprocessor.onnx, tokens.txt"
            }
            android.util.Log.i("GlasNotesDev", "модель: папка %s, установлена %s".format(manualDir ?: "своя", ok))
        }


    // Прогресс живёт в SharedPreferences сервиса — опрашиваем, пока экран открыт.
    LaunchedEffect(Unit) {
        while (true) {
            val state = ModelDownloadService.state(context)
            val percent = ModelDownloadService.progress(context)
            val message = ModelDownloadService.message(context)
            if (state != downloadState) {
                if (state == ModelDownloadService.STATE_OK && downloadState == ModelDownloadService.STATE_RUNNING) {
                    Haptics.confirm(view)
                    Ui.toast(context, "Модель установлена")
                }
                if (state == ModelDownloadService.STATE_ERROR) {
                    val have = runCatching { ModelManager(context).partialBytes() }.getOrDefault(0L)
                    downloadError =
                        (message ?: "Не удалось скачать") +
                            if (have > 0) ". Скачано %d МБ — продолжим с этого места.".format(have / (1024 * 1024)) else ""
                }
                if (state == ModelDownloadService.STATE_OK) {
                    downloadError = null
                }
                downloadState = state
            }
            if (percent != progress) progress = percent
            if (state == ModelDownloadService.STATE_OK) {
                model = true to runCatching { ModelManager(context).modelFile.length() / (1024 * 1024) }.getOrDefault(231L)
                partial = 0L
                ModelDownloadService.clearResult(context)
                downloadState = ModelDownloadService.STATE_IDLE
                progress = -1
            }
            if (state == ModelDownloadService.STATE_ERROR) {
                partial = runCatching { ModelManager(context).partialBytes() }.getOrDefault(0L)
            }
            delay(600)
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                // Окно диалога не вычитает системные панели: лист сам решает, где начаться и кончиться.
                decorFitsSystemWindows = false,
            ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = if (Design.style == "material") Alignment.TopCenter else Alignment.Center,
        ) {
            // Material: настройки на весь экран, как системные настройки Pixel. Стекло — карточка 420×700.
            val m3sheet = Design.style == "material"
            // Окно диалога по высоте wrap_content: fillMaxSize внутри получает бесконечность и список
            // вылезает за экран без прокрутки. Поэтому высоту задаём явно — по экрану.
            val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
            val density = androidx.compose.ui.platform.LocalDensity.current
            // Лист идёт от статус-бара до низа экрана: сверху — строка телефона, снизу — зазор,
            // чтобы последняя строка («Сброс») не липла к краю и точно доскролливалась.
            val statusBarDp =
                with(density) { WindowInsets.statusBars.getTop(this).toDp() }
            val navBarDp =
                with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
            Column(
                modifier =
                    Modifier
                        .then(
                            if (m3sheet) {
                                // Окно диалога на весь экран (decorFitsSystemWindows=false): высота = экран,
                                // а insets лист вычитает сам паддингами ниже.
                                Modifier.fillMaxWidth().height(screenH)
                            } else {
                                Modifier.padding(16.dp).widthIn(max = 420.dp).heightIn(max = 700.dp)
                            },
                        )
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(if (m3sheet) 0.dp else 40.dp))
                        .background(
                            if (Design.style == "material") {
                                Design.m3()?.surfaceContainerHigh ?: Design.glassRgb
                            } else {
                                Design.glassRgb.copy(alpha = 0.94f)
                            },
                        ).then(
                            if (Design.style == "material") {
                                Modifier
                            } else {
                                Modifier.border(1.dp, Design.border, RoundedCornerShape(40.dp))
                            },
                        ).padding(
                            start = if (m3sheet) 20.dp else 24.dp,
                            end = if (m3sheet) 20.dp else 24.dp,
                            // Верх — под строкой состояния телефона, низ — зазор под последнюю строку настроек.
                            top = if (m3sheet) statusBarDp + 8.dp else 28.8.dp,
                            bottom = if (m3sheet) navBarDp + 24.dp else 28.8.dp,
                        ),
            ) {
                // .modal-header: заголовок слева, крестик 36 справа.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 9.6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (Design.style == "material") "Настройки" else "⚙️ Настройки",
                        color = Design.textPrimary,
                        fontSize = if (Design.style == "material") Design.textTitle else Design.textBodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Box(
                        modifier =
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Design.tint(0.06f))
                                .clickable {
                                    Haptics.tick(view)
                                    onClose()
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "✕", color = Design.textSecondary, fontSize = Design.textBody)
                    }
                }

                val sc = rememberScrollState()
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(sc),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // ---------- 🎨 Оформление ----------
                    SettingsGroup(
                        "🎨 Оформление",
                        if (uiStyle == "material") "Material You" else "Стекло",
                        openTheme,
                        { openTheme = !openTheme },
                    ) {
                        // Вид и тема — иконками одного размера: пять квадратов 52 dp в одном ряду.
                        // Подписи ушли в строку состояния под рядом, поэтому кнопки не растягиваются.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconTile("🎨", uiStyle == "material", accent) {
                                uiStyle = "material"
                                store.setKv(AppSettings.UI_STYLE, "material")
                                Design.applyStyle("material")
                            }
                            IconTile("🪟", uiStyle == "glass", accent) {
                                uiStyle = "glass"
                                store.setKv(AppSettings.UI_STYLE, "glass")
                                Design.applyStyle("glass")
                            }
                            Spacer(Modifier.size(10.dp))
                            IconTile("🌙", themeMode == "dark", accent) {
                                themeMode = "dark"
                                store.setKv(AppSettings.THEME, "dark")
                                Design.setTheme("dark", systemDark)
                            }
                            IconTile("☀️", themeMode == "light", accent) {
                                themeMode = "light"
                                store.setKv(AppSettings.THEME, "light")
                                Design.setTheme("light", systemDark)
                            }
                            IconTile("⚙", themeMode == "auto", accent) {
                                themeMode = "auto"
                                store.setKv(AppSettings.THEME, "auto")
                                Design.setTheme("auto", systemDark)
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        Text(
                            text = "Вид: " +
                                (if (uiStyle == "material") "Material You" else "стекло") +
                                " · тема: " +
                                when (themeMode) {
                                    "dark" -> "тёмная"
                                    "light" -> "светлая"
                                    else -> "системная"
                                },
                            color = Design.labelSoft,
                            fontSize = Design.textMicro,
                        )
                        // Плотность и размытие стекла в Material-виде ничего не меняют — не показываем.
                        if (uiStyle != "material") {
                        SliderRow("Плотность стекла", glass, 15f..95f, 15, "%d%%".format(glass.roundToInt()), accent, { glass = it }) {
                            store.setKv(AppSettings.GLASS_ALPHA, glass.roundToInt().toString())
                            Design.cardAlpha = glass / 100f
                        }
                        SliderRow("Затемнение фона", veil, 0f..90f, 17, "%d%%".format(veil.roundToInt()), accent, { veil = it }) {
                            store.setKv(AppSettings.APP_VEIL, veil.roundToInt().toString())
                            Design.veil = veil / 100f
                        }
                        SliderRow("Размытие фона (стекло)", blur, 0f..40f, 19, "%dpx".format(blur.roundToInt()), accent, { blur = it }) {
                            store.setKv(AppSettings.BG_BLUR, blur.roundToInt().toString())
                            Design.backdropBlur = blur.roundToInt().dp
                        }
                        }
                    }

                    // ---------- 🧩 Кнопка записи ----------
                    Column {
                        GroupTitle("🧩 Кнопка записи")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Tile("⇤ Слева", fabPos == "left", accent, Modifier.weight(1f)) {
                                fabPos = "left"
                                store.setKv("fabPos", "left")
                            }
                            Tile("⇔ Центр", fabPos == "center", accent, Modifier.weight(1f)) {
                                fabPos = "center"
                                store.setKv("fabPos", "center")
                            }
                            Tile("Справа ⇥", fabPos == "right", accent, Modifier.weight(1f)) {
                                fabPos = "right"
                                store.setKv("fabPos", "right")
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                        SliderRow(
                            "Размер кнопки",
                            fabSize,
                            40f..130f,
                            17,
                            "%d dp".format(fabSize.roundToInt()),
                            accent,
                            { fabSize = it },
                        ) {
                            store.setKv("fabSize", fabSize.roundToInt().toString())
                        }
                        Spacer(Modifier.size(8.dp))
                        SliderRow(
                            "Время заметки",
                            recordMaxSec,
                            10f..120f,
                            21,
                            "%d с".format(recordMaxSec.roundToInt()),
                            accent,
                            { recordMaxSec = it },
                        ) {
                            store.setKv("recordMaxSec", recordMaxSec.roundToInt().toString())
                        }
                    }

                    // ---------- 🎙 Звук и распознавание (звук записи и распознавание) ----------
                    SettingsGroup(
                        "🎙 Звук и распознавание",
                        "%.0f дБ · %.2f".format(dbWindow, noiseGate),
                        openWave,
                        { openWave = !openWave },
                    ) {
                        SliderRow("Чувствительность (шкала, дБ)", dbWindow, 40f..90f, 49, "%.0f".format(dbWindow), accent, { dbWindow = it }) {
                            store.setKv("dbWindow", dbWindow.toString())
                        }
                        SliderRow("Порог тишины", noiseGate, 0f..0.30f, 29, "%.2f".format(noiseGate), accent, { noiseGate = it }) {
                            store.setKv("noiseGate", noiseGate.toString())
                        }
                        SliderRow("Отзывчивость на тихий голос", curve, 0.40f..1.30f, 17, "%.2f".format(curve), accent, { curve = it }) {
                            store.setKv("curve", curve.toString())
                        }
                        SliderRow(
                            "Окончание записи по тишине",
                            silenceSec,
                            0f..10f,
                            9,
                            "%d с".format(silenceSec.roundToInt()),
                            accent,
                            { silenceSec = it },
                        ) {
                            store.setKv("silenceSec", silenceSec.toString())
                        }
                        ToggleRow("Чистить слова-паразиты", filler) {
                            filler = it
                            store.setKv(AppSettings.FILLER, if (it) "1" else "0")
                            NluOptions.fillerCleanup = it
                        }
                    }

                    // ---------- 🧠 Модель распознавания ----------
                    // Вид и управление одинаковы в GlasNote и CallScribe: строка параметров, статус,
                    // одна кнопка действия, три иконки (⟳ перекачать, 📂 папка, 🏠 по умолчанию)
                    // и два переключателя (Wi-Fi, сон). Никаких «сделать общей» — папка одна.
                    SettingsGroup("🧠 Модель распознавания", if (model.first) "на месте" else "нет", openModel, { openModel = !openModel }) {
                        val installed = model.first
                        val fullMb = (ru.gigapisar.model.ModelConfig.EXPECTED_MODEL_SIZE / (1024 * 1024)).toInt()
                        val location = runCatching { ModelManager(context).locationText() }.getOrDefault("своя папка")
                        val startDownload = {
                            val wifi = SettingsScreenHelpers.isWifi(context)
                            if (wifiOnly && !wifi) {
                                downloadError = "Нет Wi-Fi. Подключите сеть или выключите «Только Wi-Fi»."
                            } else {
                                downloadError = null
                                progress = 0
                                Haptics.tick(view)
                                // Качает сервис: экран можно гасить, Doze не обрывает сеть.
                                ModelDownloadService.clearResult(context)
                                ModelDownloadService.start(context)
                                downloadState = ModelDownloadService.STATE_RUNNING
                            }
                        }

                        Text(
                            text = "GigaAM v4 · ctc-e2e · int8 · 146 классов · WER 6,7 %",
                            color = Design.textPrimary,
                            fontSize = Design.textSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text =
                                when {
                                    sharing -> "кладу в папку · %d %%".format(sharePercent)
                                    !hasStorage -> "нет доступа к папке Загрузки"
                                    sharedReady -> "лежит в папке Загрузки/GigaAM · одна на два приложения"
                                    manualDir != null && installed -> "из выбранной папки · качать не нужно"
                                    installed -> "установлена · %d МБ".format(model.second)
                                    else -> "не скачана · %d МБ".format(fullMb)
                                },
                            color = if (downloadError != null) Color(0xFFFF6B6B) else Design.textSecondary.copy(alpha = 0.8f),
                            fontSize = Design.textCaption,
                        )

                        if ((downloading || sharing) && progress >= 0) {
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Design.border),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth(progress / 100f)
                                            .height(4.dp)
                                            .background(Design.btnFill(accent)),
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            when {
                                downloading || sharing ->
                                    Tile("Стоп", false, accent, Modifier.weight(1f)) {
                                        ModelDownloadService.stop(context)
                                        progress = -1
                                        partial = runCatching { ModelManager(context).partialBytes() }.getOrDefault(0L)
                                        downloadError = "Остановлено. Продолжим с %d МБ.".format(partial / (1024 * 1024))
                                    }
                                !hasStorage ->
                                    Tile("🔑 Разрешить доступ", false, accent, Modifier.weight(1f)) {
                                        runCatching { context.startActivity(ModelManager(context).storageAccessIntent()) }
                                        Ui.toast(context, "Включите «Все файлы» и вернитесь")
                                        hasStorage = runCatching { ModelManager(context).canUseDirect() }.getOrDefault(false)
                                    }
                                !installed && partial > 0 ->
                                    Tile("⬇ Продолжить %d МБ".format(partial / (1024 * 1024)), false, accent, Modifier.weight(1f)) {
                                        startDownload()
                                    }
                                !installed ->
                                    Tile("⬇ Скачать %d МБ".format(fullMb), false, accent, Modifier.weight(1f)) {
                                        startDownload()
                                    }
                            }
                            GlyphTile("⟳", false, accent) { startDownload() }
                            GlyphTile("📂", manualDir != null, accent) { modelFolderLauncher.launch(null) }
                            if (manualDir != null) {
                                GlyphTile("🏠", false, accent) {
                                    ModelManager(context).setManualTree(null)
                                    manualDir = null
                                    downloadError = null
                                    Ui.toast(context, "Папка по умолчанию: Загрузки/GigaAM")
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        ToggleRow("📶 Только Wi-Fi", wifiOnly) { on ->
                            wifiOnly = on
                            AppSettings.setFlag(store, "model_wifi_only", on)
                        }
                        Spacer(Modifier.height(4.dp))
                        ToggleRow("⏻ Не уходить в сон при скачивании", batteryExempt) { on ->
                            if (on) {
                                SettingsScreenHelpers.requestIgnoreBattery(context) { batteryExempt = it }
                            } else {
                                Ui.toast(context, "Выключить можно в настройках батареи Android")
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Модель хранится в папке, по умолчанию «Загрузки/GigaAM»: её находит и второе " +
                                "приложение владельца, второй раз качать не нужно. Скачанное переносится в папку само.",
                            color = Design.textSecondary.copy(alpha = 0.6f),
                            fontSize = Design.textMicro,
                            lineHeight = 15.sp,
                        )
                        if (hasStorage) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "лежит: $location",
                                color = Design.textSecondary.copy(alpha = 0.5f),
                                fontSize = Design.textMicro,
                            )
                        }
                        downloadError?.let { err ->
                            Spacer(Modifier.height(4.dp))
                            Text(text = err, color = Color(0xFFFF6B6B), fontSize = Design.textMicro, lineHeight = 15.sp)
                        }
                    }

                    // ---------- ✨ DeepSeek (#117/#118) ----------
                    SettingsGroup(
                        "✨ DeepSeek",
                        if (dsKey.isBlank()) "ключ не задан" else "ключ задан",
                        dsOpen,
                        { dsOpen = !dsOpen },
                    ) {
                        Text(
                            text = "Кнопка ✨ в редакторе просит DeepSeek сократить и причесать заметку. " +
                                "Запрос короткий: одно сообщение туда, до 1200 токенов ответа.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = Design.textCaption,
                            lineHeight = 16.sp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = dsDraft,
                                onValueChange = { dsDraft = it },
                                singleLine = true,
                                textStyle = TextStyle(color = Design.textPrimary, fontSize = Design.textSmall),
                                visualTransformation =
                                    if (dsShow) androidx.compose.ui.text.input.VisualTransformation.None
                                    else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Design.tint(0.06f))
                                        .border(1.dp, Design.border, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Tile(if (dsShow) "🙈" else "👁", dsShow, accent) { dsShow = !dsShow }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Tile("Сохранить ключ", false, accent, Modifier.weight(1f)) {
                                dsKey = dsDraft.trim()
                                // В хранилище Keystore; в SQLite ключа нет намеренно.
                                ApiKeyStore.save(context, DeepSeek.KEY, dsKey)
                                store.setKv(DeepSeek.KEY, "")
                                Haptics.confirm(view)
                                Ui.toast(context, if (dsKey.isEmpty()) "Ключ очищен" else "Ключ сохранён")
                            }
                            Tile("Очистить", false, accent, Modifier.weight(1f)) {
                                dsDraft = ""
                                dsKey = ""
                                ApiKeyStore.clear(context, DeepSeek.KEY)
                                store.setKv(DeepSeek.KEY, "")
                                Haptics.tick(view)
                            }
                        }
                        Text(
                            text = "Ключ берётся на platform.deepseek.com и хранится зашифрованным " +
                                "в Android Keystore — в базу, бэкап и экспорт он не попадает. " +
                                "Модель " + DeepSeek.MODEL + " с выключенными размышлениями: " +
                                "около 0,005 ₽ за заметку. Точную цену каждого запроса показывает " +
                                "панель ✨, пункты «что изменено» — отдельным запросом.",
                            color = Design.textSecondary.copy(alpha = 0.55f),
                            fontSize = Design.textMicro,
                            lineHeight = 15.sp,
                        )
                    }

                    // ---------- 🏷 Категории ----------
                    SettingsGroup("🏷 Категории", if (voiceCategory) "голосом" else "вручную", openCats, { openCats = !openCats }) {
                        ToggleRow("Спрашивать категорию после записи", askCategory) {
                            askCategory = it
                            AppSettings.setFlag(store, AppSettings.ASK_CATEGORY, it)
                        }
                        ToggleRow("Распознавать категории голосом", voiceCategory) {
                            voiceCategory = it
                            AppSettings.setFlag(store, AppSettings.VOICE_CATEGORY, it)
                            NluOptions.voiceCategory = it
                            Log.i(TAG, "настройки: категория голосом %s".format(if (it) "вкл" else "выкл"))
                        }
                    }

                    // ---------- ⏰ Время по умолчанию ----------
                    SettingsGroup("⏰ Время по умолчанию", null, openTimes, { openTimes = !openTimes }) {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Design.tint(0.06f))
                                    .border(1.dp, Design.border, RoundedCornerShape(16.dp)),
                        ) {
                            AppSettings.timeRows.forEachIndexed { index, row ->
                                val label = row.first
                                val key = row.second
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                Haptics.tick(view)
                                                pickTime(context, times[key] ?: "") { picked -> setTime(key, picked) }
                                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(text = label, color = Design.textPrimary.copy(alpha = 0.85f), fontSize = Design.textSmall)
                                    Text(text = times[key] ?: "", color = accent, fontSize = Design.textSmall, fontWeight = FontWeight.Medium)
                                }
                                if (index < AppSettings.timeRows.size - 1) {
                                    Box(Modifier.fillMaxWidth().size(1.dp).background(Design.tint(0.03f)))
                                }
                            }
                        }
                    }

                    // ---------- 🌅 Утреннее ревью ----------
                    SettingsGroup("🌅 Утреннее ревью", if (reviewOn) reviewTime else "выключено", openReview, { openReview = !openReview }) {
                        ToggleRow("Показывать дела на день", reviewOn) { on ->
                            reviewOn = on
                            AppSettings.setFlag(store, AppSettings.REVIEW_ENABLED, on)
                            if (on) Reminders.scheduleReview(context) else Reminders.cancelReview(context)
                            Log.i(TAG, "настройки: утреннее ревью %s".format(if (on) "включено" else "выключено"))
                        }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Design.tint(0.06f))
                                    .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                                    .clickable {
                                        Haptics.tick(view)
                                        pickTime(context, reviewTime) { picked -> setTime("review", picked) }
                                    }.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("⏰ Во сколько", color = Design.textPrimary.copy(alpha = 0.85f), fontSize = Design.textSmall)
                            Text(text = reviewTime, color = accent, fontSize = Design.textSmall, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            text = "Утром приходит напоминание, а при первом открытии после этого времени " +
                                "показывается список дел: просроченные, на сегодня и без срока.",
                            color = Design.textSecondary.copy(alpha = 0.7f),
                            fontSize = Design.textCaption,
                            lineHeight = 16.sp,
                        )
                    }

                    // ---------- 👉 Свайпы по заметке ----------
                    SettingsGroup(
                        "👉 Свайпы по заметке",
                        "держ. %.1f с вправо · %.1f с влево · край %d%%".format(
                            holdDoneSec,
                            holdDeleteSec,
                            swipeEdgePct.roundToInt(),
                        ),
                        openSwipes,
                        { openSwipes = !openSwipes },
                    ) {
                        // Удержание свайпа: вправо — «выполнено», влево — «удалить». Удаление дольше,
                        // чтобы не снести заметку случайным движением.
                        // Шаг полсекунды: range 0..10 и 19 промежуточных точек дают 0.5 с.
                        SliderRow("Удержание свайпа вправо (выполнено)", holdDoneSec, 0f..10f, 19, "%.1f с".format(holdDoneSec), accent, { holdDoneSec = it }) {
                            store.setKv(AppSettings.HOLD_DONE_SEC, "%.1f".format(java.util.Locale.US, holdDoneSec))
                        }
                        SliderRow("Удержание свайпа влево (удалить)", holdDeleteSec, 0f..10f, 19, "%.1f с".format(holdDeleteSec), accent, { holdDeleteSec = it }) {
                            store.setKv(AppSettings.HOLD_DELETE_SEC, "%.1f".format(java.util.Locale.US, holdDeleteSec))
                        }
                        // Зона свайпа: доля ширины карточки от каждого края. Временная настройка —
                        // подобрать ширину под палец, потом убрать.
                        SliderRow(
                            "Зона свайпа от края",
                            swipeEdgePct,
                            5f..60f,
                            10,
                            "%d%%".format(swipeEdgePct.roundToInt()),
                            accent,
                            { swipeEdgePct = it },
                        ) {
                            store.setKv(AppSettings.SWIPE_EDGE_PCT, swipeEdgePct.roundToInt().toString())
                            Log.i(TAG, "настройки: зона свайпа %d%%".format(swipeEdgePct.roundToInt()))
                        }
                    }

                    // ---------- ⏱ Таймеры ----------
                    SettingsGroup(
                        "⏱ Таймеры",
                        "сплэш %.1f с · выполн. %s".format(
                            catSheetSec,
                            if (doneRetention < 1f) "всегда" else "%d дн".format(doneRetention.roundToInt()),
                        ),
                        openTimers,
                        { openTimers = !openTimers },
                    ) {
                        SliderRow("Таймер сплэша категорий", catSheetSec, 0f..15f, 29, "%.1f с".format(catSheetSec), accent, { catSheetSec = it }) {
                            store.setKv(AppSettings.CAT_SHEET_SEC, "%.1f".format(java.util.Locale.US, catSheetSec))
                        }
                        // Автоудаление выполненных (заметка #68): 0 — хранить всегда.
                        // Чистка идёт при запуске приложения, чтобы не трогать список под пальцем.
                        SliderRow(
                            "Хранить выполненные",
                            doneRetention,
                            0f..90f,
                            89,
                            if (doneRetention < 1f) "всегда" else "%d дн".format(doneRetention.roundToInt()),
                            accent,
                            { doneRetention = it },
                        ) {
                            store.setKv(AppSettings.DONE_RETENTION_DAYS, doneRetention.roundToInt().toString())
                            Log.i(TAG, "настройки: хранить выполненные %d дн".format(doneRetention.roundToInt()))
                        }
                    }

                    // ---------- 👤 Контакты (#84) ----------
                    SettingsGroup(
                        "👤 Контакты",
                        if (contactsOn) if (contactsGranted) "включены" else "нет доступа" else "выключены",
                        contactsOpen,
                        { contactsOpen = !contactsOpen },
                    ) {
                        Text(
                            text = "С доступом к телефонной книге приложение ищет фамилию из текста заметки " +
                                "и прикрепляет контакт: в заметке кружок, тап — набор номера. " +
                                "Если в тексте есть «позвонить», контакт крепится сразу; в остальных случаях " +
                                "спрашиваем кнопкой. Список контактов никуда не отправляется.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = Design.textCaption,
                            lineHeight = 16.sp,
                        )
                        if (!contactsGranted) {
                            Tile("👤 Разрешить доступ", false, accent, Modifier.fillMaxWidth()) {
                                contactsLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                            }
                        }
                        ToggleRow("Искать контакты в тексте", contactsOn) {
                            contactsOn = it
                            AppSettings.setFlag(store, AppSettings.CONTACTS, it)
                            Log.i(TAG, "настройки: контакты в тексте %s".format(if (it) "вкл" else "выкл"))
                        }
                    }

                    // ---------- 💾 Данные ----------
                    SettingsGroup(
                        "💾 Данные",
                        "экспорт и импорт",
                        openData,
                        { openData = !openData },
                    ) {
                        Text(
                            text = "Файл JSON: те же записи, что в базе. Импорт перезаписывает " +
                                "совпадающие заметки и добавляет новые — перед импортом чужих " +
                                "копий лучше сделать экспорт.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = Design.textCaption,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(40.dp))
                                        .background(Design.btnFill(accent))
                                        .clickable {
                                            Haptics.tick(view)
                                            onExport()
                                        }.padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⬇ Экспорт", color = Design.btnText(accent), fontSize = Design.textBody, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(40.dp))
                                        .background(Design.tint(0.08f))
                                        .border(1.dp, Design.border, RoundedCornerShape(40.dp))
                                        .clickable {
                                            Haptics.tick(view)
                                            onImport()
                                        }.padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⬆ Импорт", color = Design.textPrimary, fontSize = Design.textBody)
                            }
                        }
                    }

                    // ---------- ℹ️ О приложении: версия, обновление, лицензии, сброс ----------
                    SettingsGroup(
                        "ℹ️ О приложении",
                        "GlasNote %s".format(BuildConfig.VERSION_NAME),
                        openAbout,
                        { openAbout = !openAbout },
                    ) {
                        Text(
                            text = "GlasNote — голосовые заметки",
                            color = Design.textPrimary,
                            fontSize = Design.textSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Запись превращается в текст прямо на телефоне — модель GigaAM v4 e2e " +
                                "(ONNX int8) работает без интернета. Дата, время и категория разбираются " +
                                "из самой фразы. Интернет нужен только для загрузки модели и для " +
                                "DeepSeek, если он включён.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = Design.textCaption,
                            lineHeight = 16.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        InfoRow("Версия", "%s · код %d".format(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
                        InfoRow("Пакет", context.packageName)
                        InfoRow("Сборка", BuildConfig.BUILD_TYPE)
                        Spacer(Modifier.height(8.dp))
                        LinkRow("Проект на GitHub", "https://github.com/drts-sv/glassnotes")
                        LinkRow("Релизы и APK", "https://github.com/drts-sv/glassnotes/releases")
                        LinkRow("Модель распознавания", "https://github.com/drts-sv/GigaAM/releases/tag/model-v4")
                        Spacer(Modifier.height(10.dp))
                        // Проверка обновлений — часть «О приложении», отдельной секции в конце нет.
                        UpdateGroup(accent = accent)
                        Spacer(Modifier.height(6.dp))
                        // Лицензии — свёрнутый фолдер: раскрывается одним тапом, не занимает экран.
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(if (Design.style == "material") 16.dp else 12.dp))
                                    .clickable { openLicenses = !openLicenses }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = if (openLicenses) "📄 Лицензии ▾" else "📄 Лицензии ▸",
                                color = Design.textPrimary,
                                fontSize = Design.textBody,
                            )
                        }
                        if (openLicenses) {
                            Text(
                                text = "Приложение открытое, внутри — чужие библиотеки и модель. " +
                                    "Всё под свободными лицензиями:",
                                color = Design.textSecondary.copy(alpha = 0.75f),
                                fontSize = Design.textCaption,
                                lineHeight = 16.sp,
                            )
                            Spacer(Modifier.height(8.dp))
                            LicenseRow("GlasNote — приложение и движок", "MIT", "https://github.com/drts-sv/glassnotes/blob/main/LICENSE")
                            LicenseRow("GigaAM v4 — модель и словарь", "MIT · © GigaChat Team (SaluteDevices)", "https://github.com/salute-developers/GigaAM")
                            LicenseRow("Веса v4 ctc-e2e int8", "MIT · ai-babai", "https://huggingface.co/ai-babai/gigaam-v4-onnx")
                            LicenseRow("Silero VAD", "MIT · © Silero Team", "https://github.com/snakers4/silero-vad")
                            LicenseRow("ONNX Runtime 1.22.0", "MIT · © Microsoft", "https://github.com/microsoft/onnxruntime")
                            LicenseRow("Jetpack Compose, AndroidX", "Apache 2.0 · © Google", "https://developer.android.com/jetpack/androidx")
                            LicenseRow("Kotlin, kotlinx.coroutines", "Apache 2.0 · © JetBrains", "https://kotlinlang.org")
                            LicenseRow("DeepSeek API — по желанию", "сервис, условия DeepSeek", "https://platform.deepseek.com")
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Текст лицензий MIT и Apache 2.0 — по ссылкам выше. " +
                                    "Сторонние товарные знаки принадлежат их владельцам.",
                                color = Design.textSecondary.copy(alpha = 0.5f),
                                fontSize = Design.textMicro,
                                lineHeight = 15.sp,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        // Сброс — тоже фолдер: строка, а под ней кнопка. Случайно не нажмётся.
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(if (Design.style == "material") 16.dp else 12.dp))
                                    .clickable { resetOpen = !resetOpen }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = if (resetOpen) "↺ Сброс ▾" else "↺ Сброс ▸",
                                color = Color(0xFFFF6B6B).copy(alpha = 0.9f),
                                fontSize = Design.textBody,
                            )
                        }
                        if (resetOpen) {
                            Text(
                                text = "Вернутся заводские значения таймеров, звука, вида и категорий. " +
                                    "Заметки, покупки и ключ DeepSeek останутся.",
                                color = Design.textSecondary.copy(alpha = 0.7f),
                                fontSize = Design.textCaption,
                                lineHeight = 16.sp,
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(if (Design.style == "material") 16.dp else 14.dp))
                                        .background(
                                            if (Design.style == "material") Design.m3()?.surfaceContainerHighest ?: Color(0x0DFF4646) else Color(0x0DFF4646),
                                        ).clickable {
                                            Haptics.destructive(view)
                                            resetAll(store)
                                            AppSettings.applyAll(store)
                                            glass = (Design.cardAlpha * 100).roundToInt().toFloat()
                                            veil = (Design.veil * 100).roundToInt().toFloat()
                                            blur = Design.backdropBlur.value
                                            holdDoneSec = AppSettings.DEFAULT_HOLD_DONE_SEC.toFloat()
                                            holdDeleteSec = AppSettings.DEFAULT_HOLD_DELETE_SEC.toFloat()
                                            catSheetSec = AppSettings.DEFAULT_CAT_SHEET_SEC.toFloat()
                                            dbWindow = 65f
                                            noiseGate = 0.11f
                                            curve = 0.54f
                                            silenceSec = 3f
                                            askCategory = true
                                            voiceCategory = true
                                            filler = true
                                            contactsOn = true
                                            fabPos = "right"
                                            fabSize = 83f
                                            recordMaxSec = 30f
                                            reviewOn = true
                                            reviewTime = Reminders.DEFAULT_REVIEW_TIME
                                            NluOptions.voiceCategory = true
                                            NluOptions.fillerCleanup = true
                                            for (row in AppSettings.timeRows) times[row.second] = row.third
                                            Reminders.scheduleReview(context)
                                            resetOpen = false
                                            Log.i(TAG, "настройки сброшены на значения по умолчанию")
                                        }.padding(horizontal = 14.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = "Сбросить все настройки", color = Color(0xFFFF6B6B), fontSize = Design.textBody)
                            }
                        }
                    }

                    // Разделитель в конце списка: последняя карточка отделена от края листа.
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

}

/** Сброс настроек: ключи возвращаются к значениям по умолчанию (заметки не трогаем). */
private fun resetAll(store: NotesStore) {
    val keys =
        mutableListOf(
            AppSettings.GLASS_ALPHA, AppSettings.APP_VEIL, AppSettings.BG_BLUR,
            AppSettings.HOLD_DONE_SEC, AppSettings.HOLD_DELETE_SEC, AppSettings.CAT_SHEET_SEC,
            AppSettings.SWIPE_EDGE_PCT,
            AppSettings.ASK_CATEGORY, AppSettings.VOICE_CATEGORY, AppSettings.FILLER, AppSettings.CONTACTS,
            AppSettings.REVIEW_ENABLED, Reminders.REVIEW_TIME_KEY,
            "dbWindow", "noiseGate", "curve", "threads", "silenceSec", "fabPos",
        )
    for (row in AppSettings.timeRows) keys.add(AppSettings.timeKey(row.second))
    for (key in keys) store.setKv(key, "")
    store.setKv(AppSettings.GLASS_ALPHA, AppSettings.DEFAULT_GLASS_ALPHA.toString())
    store.setKv(AppSettings.APP_VEIL, AppSettings.DEFAULT_APP_VEIL.toString())
    store.setKv(AppSettings.BG_BLUR, AppSettings.DEFAULT_BG_BLUR.toString())
    store.setKv(AppSettings.HOLD_DONE_SEC, AppSettings.DEFAULT_HOLD_DONE_SEC.toString())
    store.setKv(AppSettings.HOLD_DELETE_SEC, AppSettings.DEFAULT_HOLD_DELETE_SEC.toString())
    store.setKv(AppSettings.CAT_SHEET_SEC, AppSettings.DEFAULT_CAT_SHEET_SEC.toString())
    store.setKv(Reminders.REVIEW_TIME_KEY, Reminders.DEFAULT_REVIEW_TIME)
}

/** Заголовок группы — .group-title: 0.7rem, капсом, белый 0.3. */
@Composable
private fun GroupTitle(text: String) {
    Text(
        text = text.uppercase(),
        color = Design.labelDim,
        fontSize = Design.textMicro,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

/**
 * Раздел настроек — карточка-аккордеон, как в CallScribe: заголовок с текущим состоянием всегда
 * виден, содержимое раскрывается тапом внутри той же плашки (18 dp, поверхность M3).
 */
@Composable
private fun SettingsGroup(
    title: String,
    value: String?,
    open: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    // M3: раздел — карточка 24 dp на surfaceContainer, без обводки. Стекло — 18 dp с рамкой.
    val m3 = Design.style == "material"
    // В Material эмодзи из заголовка убираем: в системных настройках Pixel их нет, а цветные
    // глифы спорят с тональной поверхностью.
    val shownTitle =
        if (m3) title.replace(Regex("^[\\s\\p{So}\\uFE0F\\u200D]+"), "") else title
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(if (m3) 24.dp else 18.dp))
                .background(
                    if (m3) Design.m3()?.surfaceContainer ?: Design.groupSurface else Design.groupSurface,
                ).then(
                    if (m3) Modifier else Modifier.border(1.dp, Design.border, RoundedCornerShape(18.dp)),
                ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        Haptics.tick(view)
                        onToggle()
                    }.padding(horizontal = if (m3) 18.dp else 14.dp, vertical = if (m3) 16.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = shownTitle,
                    color = Design.textPrimary,
                    fontSize = if (m3) Design.textBodyLarge else Design.textBody,
                    fontWeight = if (m3) FontWeight.Medium else FontWeight.SemiBold,
                )
                if (value != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = value,
                        color = if (open) Design.labelDim else Design.labelSoft,
                        fontSize = Design.textMicro,
                        maxLines = if (open) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(
                text = if (open) "▾" else "▸",
                color = Design.textSecondary.copy(alpha = 0.7f),
                fontSize = Design.textSmall,
            )
        }
        if (open) {
            Column(
                modifier =
                    Modifier.fillMaxWidth().padding(
                        start = if (m3) 12.dp else 14.dp,
                        end = if (m3) 12.dp else 14.dp,
                        bottom = if (m3) 12.dp else 14.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(if (m3) 8.dp else 10.dp),
            ) {
                content()
            }
        }
    }
}

/** .slider-card: плитка стекла 0.06, радиус 16, поля 12×14; подпись, значение, ползунок. */
@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    text: String,
    accent: Color,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    val m3 = Design.style == "material"
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (m3) Design.m3()?.surfaceContainerHigh ?: Design.tint(0.06f) else Design.tint(0.06f),
                ).then(
                    if (m3) Modifier else Modifier.border(1.dp, Design.border, RoundedCornerShape(16.dp)),
                ).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            color = if (m3) Design.textPrimary else Design.textPrimary.copy(alpha = 0.85f),
            fontSize = Design.textSmall,
            fontWeight = FontWeight.Medium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value,
                onValueChange = onChange,
                onValueChangeFinished = onFinished,
                valueRange = range,
                steps = steps,
                colors =
                    if (m3) {
                        SliderDefaults.colors()
                    } else {
                        SliderDefaults.colors(
                            thumbColor = Design.controlTint,
                            activeTrackColor = Design.controlTint,
                            activeTickColor = Design.onControlTint,
                        )
                    },
                modifier = Modifier.weight(1f),
            )
            Text(
                text = text,
                color = accent,
                fontSize = Design.textCaption,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
    }
}

/** Переключатель с подписью. */
@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val m3 = Design.style == "material"
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (m3) Design.m3()?.surfaceContainerHigh ?: Design.tint(0.06f) else Design.tint(0.06f),
                ).then(
                    if (m3) Modifier else Modifier.border(1.dp, Design.border, RoundedCornerShape(16.dp)),
                ).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (m3) Design.textPrimary else Design.textPrimary.copy(alpha = 0.85f),
            fontSize = Design.textSmall,
            modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors =
                if (m3) {
                    SwitchDefaults.colors()
                } else {
                    SwitchDefaults.colors(
                        checkedThumbColor = Design.onControlTint,
                        checkedTrackColor = Design.controlTint,
                        checkedBorderColor = Design.controlTint,
                        checkedIconColor = Design.controlTint,
                    )
                },
        )
    }
}

/** Квадратная иконка-кнопка рядом с плитками: ⟳ перекачать, 📂 папка, 🏠 сброс. */
@Composable
private fun GlyphTile(
    glyph: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val m3 = Design.style == "material"
    val scheme = Design.m3()
    Box(
        modifier =
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(if (m3) 12.dp else 14.dp))
                .background(
                    when {
                        m3 && active -> scheme?.secondaryContainer ?: Design.selectedFill(accent)
                        m3 -> scheme?.surfaceContainerHighest ?: Design.surfaceSoft
                        active -> Design.selectedFill(accent)
                        else -> Design.surfaceSoft
                    },
                ).then(
                    if (m3) {
                        Modifier
                    } else {
                        Modifier.border(
                            1.dp,
                            if (active) Design.selectedBorder(accent) else Design.border,
                            RoundedCornerShape(14.dp),
                        )
                    },
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = glyph,
            color =
                when {
                    m3 && active -> scheme?.onSecondaryContainer ?: Design.selectedText(accent)
                    m3 -> Design.textSecondary
                    active -> Design.selectedText(accent)
                    else -> Design.textSecondary.copy(alpha = 0.85f)
                },
            fontSize = Design.textBodyLarge,
        )
    }
}

/** Плитка выбора (как `.tile`): радиус 16, стекло; выбранная — акцент 12 %. */
@Composable
private fun Tile(
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val m3 = Design.style == "material"
    val scheme = Design.m3()
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(if (m3) 20.dp else 16.dp))
                .background(
                    when {
                        m3 && active -> scheme?.secondaryContainer ?: Design.selectedFill(accent)
                        m3 -> scheme?.surfaceContainerHighest ?: Design.surfaceSoft
                        active -> Design.selectedFill(accent)
                        else -> Design.surfaceSoft
                    },
                ).then(
                    if (m3) {
                        Modifier
                    } else {
                        Modifier.border(
                            1.dp,
                            if (active) Design.selectedBorder(accent) else Design.border,
                            RoundedCornerShape(16.dp),
                        )
                    },
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                }.padding(horizontal = 8.dp, vertical = if (m3) 14.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color =
                when {
                    m3 && active -> scheme?.onSecondaryContainer ?: Design.selectedText(accent)
                    m3 -> Design.textSecondary
                    active -> Design.selectedText(accent)
                    else -> Design.textSecondary.copy(alpha = 0.6f)
                },
            fontSize = Design.textSmall,
            textAlign = TextAlign.Center,
        )
    }
}


/** Квадратная кнопка-иконка 52 dp: вид и тема без подписей, все одного размера. */
@Composable
private fun IconTile(
    glyph: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val m3 = Design.style == "material"
    val scheme = Design.m3()
    Box(
        modifier =
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(if (m3) 16.dp else 16.dp))
                .background(
                    when {
                        m3 && active -> scheme?.secondaryContainer ?: Design.selectedFill(accent)
                        m3 -> scheme?.surfaceContainerHighest ?: Design.surfaceSoft
                        active -> Design.selectedFill(accent)
                        else -> Design.surfaceSoft
                    },
                ).then(
                    if (m3) {
                        Modifier
                    } else {
                        Modifier.border(
                            1.dp,
                            if (active) Design.selectedBorder(accent) else Design.border,
                            RoundedCornerShape(16.dp),
                        )
                    },
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = glyph,
            color =
                when {
                    m3 && active -> scheme?.onSecondaryContainer ?: Design.selectedText(accent)
                    m3 -> Design.textSecondary
                    active -> Design.selectedText(accent)
                    else -> Design.textSecondary.copy(alpha = 0.85f)
                },
            fontSize = Design.textTitle,
        )
    }
}

/** Мелкие проверки окружения для настроек: сеть в первую очередь. */
object SettingsScreenHelpers {
    /** Пользуется ли система исключением для нас из оптимизации батареи. */
    fun ignoringBattery(context: android.content.Context): Boolean {
        return try {
            val power = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            power.isIgnoringBatteryOptimizations(context.packageName)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Системный диалог «Не оптимизировать батарею». Без него Doze (mState=IDLE) отрезает
     * сеть даже foreground-сервису, и загрузка модели встаёт.
     */
    fun requestIgnoreBattery(context: android.content.Context, onResult: (Boolean) -> Unit) {
        try {
            val intent =
                android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + context.packageName),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            onResult(ignoringBattery(context))
        } catch (e: Throwable) {
            onResult(false)
        }
    }

    /** true, если активная сеть — Wi-Fi (мобильная и отсутствие сети дают false). */
    fun isWifi(context: android.content.Context): Boolean {
        return try {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as? android.net.ConnectivityManager ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
        } catch (_: Throwable) {
            false
        }
    }
}

/** Системный выбор времени вместо текстового поля: результат всегда «ЧЧ:ММ». */
private fun pickTime(
    context: android.content.Context,
    current: String,
    onPicked: (String) -> Unit,
) {
    val hour = current.substringBefore(':').trim().toIntOrNull()?.coerceIn(0, 23) ?: 9
    val minute = current.substringAfter(':', "").trim().toIntOrNull()?.coerceIn(0, 59) ?: 0
    android.app.TimePickerDialog(
        context,
        { _, h, m -> onPicked("%02d:%02d".format(h, m)) },
        hour,
        minute,
        true,
    ).show()
}

/** Строка «подпись — значение» в окне «О приложении». */
@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Design.textSecondary.copy(alpha = 0.6f),
            fontSize = Design.textCaption,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, color = Design.textPrimary, fontSize = Design.textCaption, fontWeight = FontWeight.Medium)
    }
}

/** Кликабельная ссылка: открывает браузер. */
@Composable
private fun LinkRow(label: String, url: String) {
    val context = LocalContext.current
    val view = LocalView.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    Haptics.tick(view)
                    openUrl(context, url)
                }.padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = label, color = Design.textPrimary, fontSize = Design.textSmall)
            Text(
                text = url.removePrefix("https://"),
                color = Design.textSecondary.copy(alpha = 0.45f),
                fontSize = Design.textMicro,
            )
        }
        Text(text = "↗", color = Design.textSecondary.copy(alpha = 0.7f), fontSize = Design.textSmall)
    }
}

/** Строка лицензии: что за компонент, под какой лицензией, ссылка на исходники. */
@Composable
private fun LicenseRow(name: String, license: String, url: String) {
    val context = LocalContext.current
    val view = LocalView.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    Haptics.tick(view)
                    openUrl(context, url)
                }.padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = name, color = Design.textPrimary, fontSize = Design.textSmall)
            Text(
                text = url.removePrefix("https://"),
                color = Design.textSecondary.copy(alpha = 0.4f),
                fontSize = Design.textMicro,
            )
        }
        Text(
            text = license,
            color = Design.textSecondary.copy(alpha = 0.85f),
            fontSize = Design.textMicro,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Браузер по умолчанию; если его нет — молча ничего (настройки не должны падать). */
private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { Log.w(TAG, "open $url: ${it.message}") }
}

/**
 * Обновление приложения: проверка последнего релиза на GitHub и установка скачанного APK
 * системным установщиком. Ничего не ставится без подтверждения — это обычный диалог Android.
 */
@Composable
private fun UpdateGroup(accent: Color) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<Updater.Release?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(-1) }
    var canInstall by remember { mutableStateOf(Updater.canInstall(context)) }
    val current = Updater.currentVersion()

    fun check() {
        busy = true
        message = null
        release = null
        progress = -1
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Updater.check() } }
            busy = false
            result
                .onSuccess { found ->
                    if (Updater.isNewer(found.version, current)) {
                        release = found
                        message = "Доступна версия %s".format(found.version)
                    } else {
                        message = "Установлена последняя версия"
                    }
                    Log.i(
                        TAG,
                        "обновление: последняя %s, установленная %s, новее=%s".format(
                            found.version, current, Updater.isNewer(found.version, current),
                        ),
                    )
                }.onFailure { error ->
                    message = "Не удалось проверить: %s".format(error.message ?: "нет сети")
                    Log.i(TAG, "обновление: проверка не удалась — %s".format(error.message ?: error.toString()))
                }
        }
    }

    fun downloadAndInstall(found: Updater.Release) {
        canInstall = Updater.canInstall(context)
        if (!canInstall) {
            // Android требует отдельного согласия на установку APK из этого приложения.
            Updater.openInstallPermission(context)
            message = "Разрешите установку из GlasNote и нажмите ещё раз"
            return
        }
        busy = true
        progress = 0
        message = "Скачиваем %s…".format(found.version)
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        Updater.download(context, found) { percent -> progress = percent }
                    }
                }
            busy = false
            result
                .onSuccess { file ->
                    progress = 100
                    message = "Скачано, открываем установщик"
                    Log.i(TAG, "обновление: скачано %d б (%s)".format(file.length(), file.name))
                    runCatching { Updater.install(context, file) }
                        .onFailure { error ->
                            message = "Не удалось открыть установщик: %s".format(error.message)
                            Log.i(TAG, "обновление: установщик не открылся — %s".format(error.toString()))
                        }
                }.onFailure { error ->
                    progress = -1
                    message = "Скачать не вышло: %s".format(error.message ?: "нет сети")
                    Log.i(TAG, "обновление: скачивание не удалось — %s".format(error.message ?: error.toString()))
                }
        }
    }

    Column {
        GroupTitle("🔄 Обновление")
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Design.tint(0.06f))
                    .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = "Установлена версия %s".format(current),
                color = Design.textPrimary.copy(alpha = 0.9f),
                fontSize = Design.textSmall,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = "Проверка идёт по последнему релизу на GitHub. Приложение не обновляется само: " +
                    "сначала оно предлагает версию, установку подтверждаешь ты.",
                color = Design.textSecondary.copy(alpha = 0.75f),
                fontSize = Design.textCaption,
                lineHeight = 17.sp,
            )
            message?.let { text ->
                Spacer(Modifier.size(6.dp))
                Text(
                    text = text,
                    color = if (release != null) accent else Design.textSecondary,
                    fontSize = Design.textCaption,
                    lineHeight = 17.sp,
                )
            }
            if (busy && progress >= 0) {
                Spacer(Modifier.size(8.dp))
                Text(text = "скачано %d%%".format(progress), color = accent, fontSize = Design.textCaption)
                Spacer(Modifier.size(5.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Design.border),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth(progress.coerceIn(0, 100) / 100f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Design.btnFill(accent)),
                    )
                }
            }

            Spacer(Modifier.size(10.dp))
            val found = release
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Design.btnFill(accent).copy(alpha = if (busy) 0.35f else 1f))
                        .clickable(enabled = !busy) {
                            Haptics.tick(view)
                            if (found == null) check() else downloadAndInstall(found)
                        },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text =
                        when {
                            busy && progress >= 0 -> "Скачиваем…"
                            busy -> "Проверяем…"
                            found != null -> "Скачать и установить %s".format(found.version)
                            else -> "Проверить обновление"
                        },
                    color = Design.btnText(accent),
                    fontSize = Design.textBody,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = "Все релизы на GitHub",
                color = Design.textSecondary.copy(alpha = 0.8f),
                fontSize = Design.textCaption,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            Haptics.tick(view)
                            Updater.openReleases(context)
                        }.padding(vertical = 6.dp),
            )
        }
    }
}
