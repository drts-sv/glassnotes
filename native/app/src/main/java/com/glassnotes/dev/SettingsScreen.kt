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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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

    // График записи: числа по умолчанию — из боевого (шкала 65 дБ, порог 0.11, кривая 0.54).
    var dbWindow by remember { mutableFloatStateOf(store.getKv("dbWindow")?.toFloatOrNull() ?: 65f) }
    var noiseGate by remember { mutableFloatStateOf(store.getKv("noiseGate")?.toFloatOrNull() ?: 0.11f) }
    var curve by remember { mutableFloatStateOf(store.getKv("curve")?.toFloatOrNull() ?: 0.54f) }
    var threads by remember { mutableFloatStateOf(store.getKv("threads")?.toFloatOrNull() ?: 1f) }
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
    var openCats by remember { mutableStateOf(false) }
    var openTimes by remember { mutableStateOf(false) }
    var openReview by remember { mutableStateOf(false) }
    var openModel by remember { mutableStateOf(false) }
    var openData by remember { mutableStateOf(false) }
    var openAbout by remember { mutableStateOf(false) }
    var openLicenses by remember { mutableStateOf(false) }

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

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier =
                    Modifier
                        .padding(16.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .heightIn(max = 700.dp)
                        .clip(RoundedCornerShape(40.dp))
                        .background(Design.glassRgb.copy(alpha = 0.94f))
                        .border(1.dp, Design.border, RoundedCornerShape(40.dp))
                        .padding(start = 24.dp, end = 24.dp, top = 28.8.dp, bottom = 28.8.dp),
            ) {
                // .modal-header: заголовок слева, крестик 36 справа.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 9.6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "⚙️ Настройки", color = Design.textPrimary, fontSize = 17.6.sp, fontWeight = FontWeight.SemiBold)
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
                        Text(text = "✕", color = Design.textSecondary, fontSize = 15.sp)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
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
                        SliderRow("Потоки распознавания", threads, 1f..7f, 5, "%d".format(threads.roundToInt()), accent, { threads = it }) {
                            store.setKv("threads", threads.roundToInt().toString())
                            GigaAmOnnxRecognizer.intraOpThreads = threads.roundToInt()
                        }
                    }

                    // ---------- 🧠 Модель распознавания ----------
                    SettingsGroup("🧠 Модель распознавания", if (model.first) "на месте" else "нет", openModel, { openModel = !openModel }) {
                        val installed = model.first
                        val sizeMb = model.second
                        val fullMb = (ru.gigapisar.model.ModelConfig.EXPECTED_MODEL_SIZE / (1024 * 1024)).toInt()
                        val location = runCatching { ModelManager(context).locationText() }.getOrDefault("своя папка")
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Design.tint(0.06f))
                                    .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(text = "GigaAM v4 e2e · int8 · 146 классов", color = Design.textPrimary, fontSize = 13.6.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.size(4.dp))
                            Text(
                                text = when {
                                    sharing -> "кладу в общую папку · %d %%".format(sharePercent)
                                    !installed -> "не установлена · нужно %d МБ".format(fullMb)
                                    manualDir != null -> "из выбранной папки · качать не нужно"
                                    sharedReady -> "лежит в общей папке · качать не нужно"
                                    else -> "установлена · %d МБ".format(sizeMb)
                                },
                                color = Design.textSecondary.copy(alpha = 0.8f),
                                fontSize = 12.5.sp,
                            )
                            Spacer(Modifier.size(4.dp))
                            Text(
                                text = "лежит: %s".format(location),
                                color = Design.textSecondary.copy(alpha = 0.6f),
                                fontSize = 12.sp,
                            )
                            if (!downloading && !installed && partial > 0) {
                                Spacer(Modifier.size(4.dp))
                                Text(
                                    text = "есть %d МБ из %d — докачаем с этого места".format(partial / (1024 * 1024), fullMb),
                                    color = accent.copy(alpha = 0.9f),
                                    fontSize = 12.5.sp,
                                )
                            }
                            if (downloading && progress >= 0) {
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = "%d%% · %d из %d МБ".format(progress, fullMb.toLong() * progress / 100, fullMb),
                                    color = accent,
                                    fontSize = 12.5.sp,
                                )
                                Spacer(Modifier.size(6.dp))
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
                                                .background(accent),
                                    )
                                }
                            }
                        }
                        downloadError?.let { err ->
                            Text(text = err, color = Color(0xFFFF6B6B), fontSize = 12.5.sp, lineHeight = 16.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (downloading) {
                                Tile("Отменить загрузку", false, accent, Modifier.weight(1f)) {
                                    ModelDownloadService.stop(context)
                                    progress = -1
                                    partial = runCatching { ModelManager(context).partialBytes() }.getOrDefault(0L)
                                    downloadError = "Остановлено. Продолжим с %d МБ.".format(partial / (1024 * 1024))
                                }
                            } else {
                                Tile(
                                    when {
                                        installed -> "Перекачать модель"
                                        partial > 0 -> "⬇ Продолжить (%d МБ)".format(partial / (1024 * 1024))
                                        else -> "⬇ Скачать %d МБ".format(fullMb)
                                    },
                                    false,
                                    accent,
                                    Modifier.weight(1f),
                                ) {
                                    val wifi = SettingsScreenHelpers.isWifi(context)
                                    if (wifiOnly && !wifi) {
                                        downloadError = "Нет Wi-Fi. Подключите сеть или выключите «только по Wi-Fi»."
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
                            }
                            Tile(if (wifiOnly) "📶 Только Wi-Fi" else "📶 Любая сеть", wifiOnly, accent, Modifier.weight(1f)) {
                                wifiOnly = !wifiOnly
                                AppSettings.setFlag(store, "model_wifi_only", wifiOnly)
                            }
                        }
                        if (sharing) {
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = "копирую модель в Загрузки/GigaAM · ${sharePercent} %",
                                color = accent,
                                fontSize = 12.5.sp,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Tile(
                                when {
                                    sharing -> "Копирую…"
                                    sharedReady -> "🗂 Общая папка"
                                    else -> "🗂 Сделать общей"
                                },
                                sharedReady,
                                accent,
                                Modifier.weight(1f),
                            ) {
                                if (sharing) return@Tile
                                Haptics.tick(view)
                                val manager0 = ModelManager(context)
                                if (manager0.needsStorageAccess()) {
                                    // Без «Все файлы» CallScribe нашу копию в Загрузках не увидит.
                                    runCatching { context.startActivity(manager0.storageAccessIntent()) }
                                    Ui.toast(context, "Включите «Все файлы» и нажмите ещё раз")
                                    return@Tile
                                }
                                sharing = true
                                sharePercent = 0
                                shareScope.launch {
                                    val manager = ModelManager(context)
                                    val ok =
                                        runCatching {
                                            manager.makeShared { percent -> sharePercent = percent }
                                        }.getOrDefault(false)
                                    sharedReady = manager.sharedReady()
                                    model = manager.isInstalled() to runCatching { manager.modelFile.length() / (1024 * 1024) }.getOrDefault(0L)
                                    manualDir = manager.manualDirName()
                                    sharing = false
                                    downloadError =
                                        if (sharedReady) {
                                            null
                                        } else if (ok) {
                                            null
                                        } else {
                                            "Сначала нужна модель в приложении и хотя бы один раз — интернет."
                                        }
                                    Ui.toast(context, if (sharedReady) "Модель в общей папке Загрузки/GigaAM" else "Не получилось")
                                }
                            }
                            Tile(
                                if (manualDir != null) "📂 Другая папка" else "📂 Из папки",
                                manualDir != null,
                                accent,
                                Modifier.weight(1f),
                            ) { modelFolderLauncher.launch(null) }
                        }
                        Tile(
                            "🧹 Убрать лишние копии",
                            false,
                            accent,
                            Modifier.fillMaxWidth(),
                        ) {
                            Haptics.tick(view)
                            shareScope.launch {
                                val manager = ModelManager(context)
                                val result = runCatching { manager.pruneCopies() }.getOrNull()
                                sharedReady = manager.sharedReady()
                                model = manager.isInstalled() to runCatching { manager.modelFile.length() / (1024 * 1024) }.getOrDefault(0L)
                                manualDir = manager.manualDirName()
                                Ui.toast(context, result?.message ?: "Не получилось")
                            }
                        }
                        Text(
                            text = "«Сделать общей» кладёт файлы в Загрузки/GigaAM без диалогов: CallScribe найдёт их там сам и не станет качать второй раз. Своя копия при этом убирается — на телефоне остаётся одна модель.",
                            color = Design.textSecondary.copy(alpha = 0.6f),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                        )
                        if (!batteryExempt) {
                            Tile("⏻ Не выключать при сне", false, accent, Modifier.fillMaxWidth()) {
                                SettingsScreenHelpers.requestIgnoreBattery(context) { batteryExempt = it }
                            }
                        }
                        Text(
                            text = "Источники: GitHub-релиз giga-pisar-android, затем Hugging Face. " +
                                "Качается во временный файл, проверяется по SHA-256 и только потом подменяет рабочую модель. " +
                                "При обрыве скачанное сохраняется — экран можно гасить, загрузка не прервётся.",
                            color = Design.textSecondary.copy(alpha = 0.6f),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                        )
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
                            fontSize = 12.5.sp,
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
                                textStyle = TextStyle(color = Design.textPrimary, fontSize = 14.sp),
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
                            fontSize = 11.5.sp,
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
                        ToggleRow("Чистить слова-паразиты", filler) {
                            filler = it
                            AppSettings.setFlag(store, AppSettings.FILLER, it)
                            NluOptions.fillerCleanup = it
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
                                    Text(text = label, color = Design.textPrimary.copy(alpha = 0.85f), fontSize = 13.6.sp)
                                    Text(text = times[key] ?: "", color = accent, fontSize = 13.6.sp, fontWeight = FontWeight.Medium)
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
                            Text("⏰ Во сколько", color = Design.textPrimary.copy(alpha = 0.85f), fontSize = 13.6.sp)
                            Text(text = reviewTime, color = accent, fontSize = 13.6.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            text = "Утром приходит напоминание, а при первом открытии после этого времени " +
                                "показывается список дел: просроченные, на сегодня и без срока.",
                            color = Design.textSecondary.copy(alpha = 0.7f),
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                        )
                    }

                    // ---------- ⏱ Таймеры ----------
                    SettingsGroup(
                        "⏱ Таймеры",
                        "держ. %.1f с вправо · %.1f с влево".format(holdDoneSec, holdDeleteSec),
                        openTimers,
                        { openTimers = !openTimers },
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
                        if (contactsGranted) "доступ есть" else "доступа нет",
                        contactsOpen,
                        { contactsOpen = !contactsOpen },
                    ) {
                        Text(
                            text = "С доступом к телефонной книге приложение ищет фамилию из текста заметки " +
                                "и прикрепляет контакт: в заметке кружок, тап — набор номера. " +
                                "Если в тексте есть «позвонить», контакт крепится сразу; в остальных случаях " +
                                "спрашиваем кнопкой. Список контактов никуда не отправляется.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                        )
                        if (!contactsGranted) {
                            Tile("👤 Разрешить доступ", false, accent, Modifier.fillMaxWidth()) {
                                contactsLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                            }
                        }
                    }

                    // ---------- 🎨 Тема и стекло ----------
                    SettingsGroup("🎨 Тема и стекло", null, openTheme, { openTheme = !openTheme }) {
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
                        // Светлая/тёмная тема — как в боевом приложении: выбор из трёх плиток,
                        // «как в системе» идёт за настройкой Android.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "dark" to "🌙 Тёмная",
                                "light" to "☀️ Светлая",
                                "auto" to "🔄 Системная",
                            ).forEach { (mode, label) ->
                                Tile(label, themeMode == mode, accent, Modifier.weight(1f)) {
                                    themeMode = mode
                                    store.setKv(AppSettings.THEME, mode)
                                    Design.setTheme(mode, systemDark)
                                }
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
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(40.dp))
                                        .background(accent.copy(alpha = 0.9f))
                                        .clickable {
                                            Haptics.tick(view)
                                            onExport()
                                        }.padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⬇ Экспорт", color = Color.White, fontSize = 14.4.sp, fontWeight = FontWeight.SemiBold)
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
                                Text("⬆ Импорт", color = Design.textPrimary, fontSize = 14.4.sp)
                            }
                        }
                    }

                    // ---------- ℹ️ О приложении ----------
                    SettingsGroup(
                        "ℹ️ О приложении",
                        "GlasNote %s".format(BuildConfig.VERSION_NAME),
                        openAbout,
                        { openAbout = !openAbout },
                    ) {
                        Text(
                            text = "GlasNote — голосовые заметки",
                            color = Design.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Запись превращается в текст прямо на телефоне — модель GigaAM v4 e2e " +
                                "(ONNX int8) работает без интернета. Дата, время и категория разбираются " +
                                "из самой фразы. Интернет нужен только для загрузки модели и для " +
                                "DeepSeek, если он включён.",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = 12.sp,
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
                    }

                    // ---------- 🔄 Обновление ----------
                    UpdateGroup(accent = accent)

                    // ---------- 📄 Лицензии ----------
                    SettingsGroup(
                        "📄 Лицензии",
                        "открытый код",
                        openLicenses,
                        { openLicenses = !openLicenses },
                    ) {
                        Text(
                            text = "Приложение открытое, внутри — чужие библиотеки и модель. " +
                                "Всё под свободными лицензиями:",
                            color = Design.textSecondary.copy(alpha = 0.75f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        LicenseRow("GlasNote", "MIT", "https://github.com/drts-sv/glassnotes/blob/main/LICENSE")
                        LicenseRow("GigaAM v4 — модель и словарь", "MIT", "https://github.com/salute-developers/GigaAM")
                        LicenseRow("ONNX-веса v4 int8 (ai-babai)", "MIT", "https://huggingface.co/ai-babai/gigaam-v4-onnx")
                        LicenseRow("Silero VAD", "MIT", "https://github.com/snakers4/silero-vad")
                        LicenseRow("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime")
                        LicenseRow("Jetpack Compose, AndroidX", "Apache 2.0", "https://developer.android.com/jetpack/androidx")
                        LicenseRow("Kotlin, kotlinx.coroutines", "Apache 2.0", "https://kotlinlang.org")
                        LicenseRow("DeepSeek API — по желанию", "сервис", "https://platform.deepseek.com")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Текст лицензий MIT и Apache 2.0 — по ссылкам выше. " +
                                "Сторонние товарные знаки принадлежат их владельцам.",
                            color = Design.textSecondary.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }

                    // ---------- ↺ Сброс ----------
                    Column {
                        GroupTitle("↺ Сброс")
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x0DFF4646))
                                    .border(1.dp, Color(0x33FF4646), RoundedCornerShape(14.dp))
                                    .clickable {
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
                                        threads = 1f
                                        silenceSec = 3f
                                        askCategory = true
                                        voiceCategory = true
                                        filler = true
                                        fabPos = "right"
                                        fabSize = 83f
                                        reviewOn = true
                                        reviewTime = Reminders.DEFAULT_REVIEW_TIME
                                        NluOptions.voiceCategory = true
                                        NluOptions.fillerCleanup = true
                                        for (row in AppSettings.timeRows) times[row.second] = row.third
                                        Reminders.scheduleReview(context)
                                        Log.i(TAG, "настройки сброшены на значения по умолчанию")
                                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = "Сбросить все настройки", color = Color(0xFFFF6B6B), fontSize = 14.4.sp)
                        }
                    }


                    // .apply-btn: 14 по вертикали, радиус 60, стекло.
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(60.dp))
                                .background(Design.tint(0.06f))
                                .border(1.dp, Design.border, RoundedCornerShape(60.dp))
                                .clickable {
                                    Haptics.confirm(view)
                                    onClose()
                                }.padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "✓ Применить", color = Design.textPrimary, fontSize = 17.6.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Text(
                        text = "Сборка %s".format(BuildConfig.VERSION_NAME),
                        color = Design.textSecondary.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                    )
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
            AppSettings.ASK_CATEGORY, AppSettings.VOICE_CATEGORY, AppSettings.FILLER,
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
        fontSize = 11.2.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

/** Раздел настроек: заголовок-аккордеон с текущим значением справа и шевроном. */
@Composable
private fun SettingsGroup(
    title: String,
    value: String?,
    open: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    Column {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Design.tint(0.06f))
                    .border(1.dp, Design.border, RoundedCornerShape(14.dp))
                    .clickable {
                        Haptics.tick(view)
                        onToggle()
                    }.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = Design.labelSoft,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) {
                    Text(text = value, color = Design.textSecondary, fontSize = 12.5.sp)
                    Spacer(Modifier.size(6.dp))
                }
                Text(text = if (open) "▾" else "▸", color = Design.textSecondary.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        if (open) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
            text = label,
            color = Design.textPrimary.copy(alpha = 0.85f),
            fontSize = 13.6.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = value,
                onValueChange = onChange,
                onValueChangeFinished = onFinished,
                valueRange = range,
                steps = steps,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = text,
                color = accent,
                fontSize = 12.5.sp,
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
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Design.tint(0.06f))
                .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Design.textPrimary.copy(alpha = 0.85f),
            fontSize = 13.2.sp,
            modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        Switch(checked = checked, onCheckedChange = onChange)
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
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (active) accent.copy(alpha = 0.12f) else Design.surfaceSoft)
                .border(
                    1.dp,
                    if (active) accent.copy(alpha = 0.25f) else Design.border,
                    RoundedCornerShape(16.dp),
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                }.padding(horizontal = 8.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) Design.textPrimary else Design.textSecondary.copy(alpha = 0.6f),
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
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
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, color = Design.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
            Text(text = label, color = Design.textPrimary, fontSize = 12.8.sp)
            Text(
                text = url.removePrefix("https://"),
                color = Design.textSecondary.copy(alpha = 0.45f),
                fontSize = 10.5.sp,
            )
        }
        Text(text = "↗", color = Design.textSecondary.copy(alpha = 0.7f), fontSize = 14.sp)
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
            Text(text = name, color = Design.textPrimary, fontSize = 12.8.sp)
            Text(
                text = url.removePrefix("https://"),
                color = Design.textSecondary.copy(alpha = 0.4f),
                fontSize = 10.5.sp,
            )
        }
        Text(
            text = license,
            color = Design.textSecondary.copy(alpha = 0.85f),
            fontSize = 11.sp,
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
                fontSize = 13.6.sp,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = "Проверка идёт по последнему релизу на GitHub. Приложение не обновляется само: " +
                    "сначала оно предлагает версию, установку подтверждаешь ты.",
                color = Design.textSecondary.copy(alpha = 0.75f),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            )
            message?.let { text ->
                Spacer(Modifier.size(6.dp))
                Text(
                    text = text,
                    color = if (release != null) accent else Design.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
            }
            if (busy && progress >= 0) {
                Spacer(Modifier.size(8.dp))
                Text(text = "скачано %d%%".format(progress), color = accent, fontSize = 12.5.sp)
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
                                .background(accent),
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
                        .background(accent.copy(alpha = if (busy) 0.35f else 0.9f))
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
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = "Все релизы на GitHub",
                color = Design.textSecondary.copy(alpha = 0.8f),
                fontSize = 12.5.sp,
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
