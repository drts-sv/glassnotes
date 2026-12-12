package com.glassnotes.dev

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import com.glassnotes.app.SileroVad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.gigapisar.audio.AudioRecorder
import ru.gigapisar.model.ModelManager
import ru.gigapisar.speech.GigaAmOnnxRecognizer
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "GlasNotesDev"

/** Ограничение 60 кадров в секунду (просьба владельца). */
/** Нормализованный уровень (0…1), выше которого считаем, что человек говорит. */
private const val VOICE_LEVEL = 0.45f

private const val FRAME_NS = 16_666_667L

/** Длина развёртки: 44 отсчёта ≈ 0,73 с — «график побыстрее». */
private const val TRACE = 44

private val WAVE_HEIGHT = 170.dp

private data class TraceLayer(
    val shiftSamples: Int,
    val scale: Float,
    val alpha: Float,
    val widthDp: Float,
)

/** Главная огибающая и вторичные следы со сдвигом по фазе. */
private val LAYERS =
    listOf(
        TraceLayer(0, 1.00f, 0.72f, 2.0f),
        TraceLayer(4, 0.96f, 0.20f, 1.5f),
        TraceLayer(8, 0.90f, 0.13f, 1.3f),
        TraceLayer(12, 0.84f, 0.08f, 1.1f),
    )

/** Категория в облаке выбора на экране записи. */
private data class Category(val id: String, val name: String, val color: Color)

/**
 * #193: список берём из общего `Categories`, а не из своей пятёрки — иначе теги приложений
 * (`p_*`) на экране записи не появлялись вовсе. Проектные показываются после «Разработки»
 * (или когда уже выбран проект — чтобы выбранный чип не исчезал из облака).
 */
private fun recordingCategories(selected: String?): List<Category> {
    val devChosen = selected == "dev" || Categories.isProject(selected)
    return Categories.names.mapNotNull { (id, name) ->
        if (Categories.isProject(id) && !devChosen) return@mapNotNull null
        Category(id, name, Categories.colors[id] ?: Color(0xFF888EA8))
    }
}

/** Развёртка в зелёно-синих тонах (просьба владельца). */
private val TraceGreen = Color(0xFF34C759)
private val TraceBlue = Color(0xFF54A0FF)

/**
 * Экран записи в дизайне боевого приложения (этап 2 нативного пути).
 *
 * Геометрия взята оттуда же, где её видит владелец: `index.html` и `ThemeBridge.java`. Порядок
 * сверху вниз — как в приложении (замеры 2.61: развёртка 374–438, подпись 448–469, кнопка 496–612,
 * облако категорий 677–770): развёртка → подпись «Слушаю…» → кнопка → облако категорий.
 *
 * Фон — обои с размытием и матированием (`--app-veil` 0.35), акцент — из системной палитры
 * (`system_accent1_*`), чипы 9×15 px с радиусом 12 и высотой 42 px, кнопка 130 px с красной рамкой
 * и свечением `0.22 + 0.7·уровень`.
 *
 * Панель подбора уровня спрятана за строкой «⚙ подбор уровня»: в обычном виде экран выглядит как
 * приложение, а не как стенд.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordingScreen(
    autoStart: Boolean = false,
    onClose: () -> Unit = {},
) {
    val context = LocalContext.current
    val recorder = remember { AudioRecorder() }
    val wave = remember { WaveLevel() }
    val accent = remember { systemAccent(context) }

    var recording by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var raw by remember { mutableFloatStateOf(0f) }
    var version by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }

    /**
     * Запись остановлена, но распознавание и сохранение ещё идут. В этом состоянии кнопку с
     * микрофоном показывать нельзя: выглядит так, будто запись не закончилась.
     */
    var stopping by remember { mutableStateOf(false) }
    var fps by remember { mutableIntStateOf(0) }
    var rawRms by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }

    /** Заметка, для которой категорию не выбрали: после записи спрашиваем окном (заметка #74). */
    var askCatId by remember { mutableStateOf<Long?>(null) }
    // #115: что подсказал разбор текста — эта категория показывается в окне первой.
    var askCatHint by remember { mutableStateOf<String?>(null) }

    /** #84: контакты, найденные в тексте. Один — предлагаем прикрепить, несколько — выбор. */
    var askContacts by remember { mutableStateOf<List<NoteContact>>(emptyList()) }

    /** По какому слову совпали тёзки — ключ памяти выбора. */
    var askContactWord by remember { mutableStateOf<String?>(null) }

    /** Заметка, к которой предлагается контакт. */
    var askContactFor by remember { mutableStateOf<Long?>(null) }

    /** Сколько секунд осталось у окна контакта. */
    var askContactLeft by remember { mutableIntStateOf(4) }
    var askCatLeft by remember { mutableIntStateOf(0) }

    /** Распознанные фразы: новые снизу, старые бледнее — тикер под развёрткой. */
    val phrases = remember { mutableStateListOf<String>() }

    /**
     * Текст текущего сеанса. Владелец: «формируется несколько заметок в один сеанс, а не одна».
     * Поэтому копим текст и сохраняем РОВНО ОДНУ заметку при остановке записи.
     */
    val session = remember { StringBuilder() }

    /** Заметки: та же база и схема, что в боевом приложении (см. NotesStore). */
    val store = remember { NotesStore(context) }

    /** Для тактильной отдачи: отклик на кнопку, чипы и свайпы. */
    val hapticView = LocalView.current

    // Экран не гаснет, пока идёт запись: раньше телефон засыпал посреди диктовки и запись
    // обрывалась. Сбрасываем сразу, как только экран записи закрывается.
    DisposableEffect(hapticView) {
        hapticView.keepScreenOn = true
        onDispose { hapticView.keepScreenOn = false }
    }

    /** Формат времени напоминания для логов. */
    val CLOCK_TEXT = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US)

    val scope = rememberCoroutineScope()

    /** Когда пришла последняя распознанная фраза и когда началась запись — для авто-остановки. */
    var lastPhraseAt by remember { mutableStateOf(0L) }

    /**
     * #146: момент последнего звука голоса (сырой уровень выше порога).
     * Тишину отсчитываем от него, а не от распознанной фразы: ASR отдаёт финальный текст
     * с лагом ~1,5–2 с после конца речи, из-за чего авто-стоп срабатывал через ~5 с
     * вместо настроенных 3 с.
     */
    val lastVoice = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    var startedAt by remember { mutableStateOf(0L) }

    /** Сохранить надиктованное одной заметкой и очистить сеанс. Пустой текст не сохраняем. */
    fun saveSession(): Long? {
        val text = session.toString().trim()
        session.setLength(0)
        phrases.clear()
        if (text.isEmpty()) {
            Log.i(TAG, "сеанс записи пустой — заметка не создаётся")
            return null
        }
        // #148: автоподстановка фамилии из телефонной книги — ASR слышит «шеденко»,
        // в книге «Шиденко». Правим текст ДО разбора даты и поиска контакта.
        // Если работа с контактами выключена в настройках — книгу вообще не читаем.
        val contactsOn = AppSettings.flag(store, AppSettings.CONTACTS, true)
        val fixed = if (contactsOn) Contacts.correct(context, text) else Contacts.Correction(text, emptyList())
        if (fixed.fixes.isNotEmpty()) {
            Log.i(TAG, "автоподстановка фамилий: %s".format(fixed.fixes.joinToString(", ")))
            Ui.toast(context, "Исправлено: " + fixed.fixes.joinToString(", "))
        }
        val parsed = parseDateNlu(fixed.text)
        // #115: категория по голосу — разбор текста подсказывает, что это («баг» → Разработка).
        // Подсказка ставится, только если человек не выбрал категорию руками.
        val hint =
            if (selectedCategory == null && NluOptions.voiceCategory) {
                CategoryHints.detect(parsed.text)
            } else {
                null
            }
        // #84: ищем в тексте фамилию из телефонной книги. Одна фамилия — один контакт,
        // несколько тёзок — список на выбор (суженный по имени/отчеству). Слово «позвонить»
        // крепит контакт молча, но только когда он один: при тёзках надо спросить, кому звонить.
        val found = if (contactsOn) Contacts.findMentions(context, parsed.text) else emptyList()
        val contacts = found.map {
            NoteContact(
                it.person.id,
                it.person.name,
                it.person.number,
                Contacts.fio(context, it.person.id, it.person.name),
            )
        }
        // Если для этой фамилии уже выбирали человека — он идёт первым и при «позвонить»
        // крепится молча: второй раз одно и то же спрашивать незачем.
        val rememberedId = found.firstOrNull()?.let { Contacts.remembered(context, it.word) }
        val remembered =
            found.firstOrNull { it.person.id == rememberedId }?.let {
                NoteContact(
                    it.person.id,
                    it.person.name,
                    it.person.number,
                    Contacts.fio(context, it.person.id, it.person.name),
                )
            }
        // #168/#169: контакт подставляется только при явном «позвонить <кому>». Без этого слова
        // заметка сохраняется молча и без контакта — раньше окно выбора всплывало почти всегда,
        // владелец назвал это «хаотично добавляющиеся контакты».
        val callWord = Contacts.wantsCall(parsed.text)
        val attachNow =
            when {
                contacts.isEmpty() -> false
                contacts.size == 1 -> callWord
                else -> callWord && remembered != null
            }
        val contact = remembered ?: contacts.firstOrNull()
        if (contacts.isNotEmpty()) {
            Log.i(
                TAG,
                "контактов в тексте: %d (%s), прикрепляем %s".format(
                    contacts.size,
                    contacts.joinToString(", ") { it.name },
                    when {
                        attachNow -> "сразу"
                        contacts.size > 1 -> "по выбору"
                        else -> "не предлагаем (#139)"
                    },
                ),
            )
        }
        // Проектный тег не заменяет «Разработку»: заметка-баг должна остаться в общем
        // списке разработки, а проект — уточнение.
        val chosen = selectedCategory ?: hint
        val id =
            store.add(
                text = parsed.text,
                categoryId = if (Categories.isProject(chosen)) "dev" else chosen,
                categoryIdExtra = if (Categories.isProject(chosen)) chosen else null,
                datetime = parsed.datetime,
                allDay = parsed.allDay,
                contact = if (attachNow) contact else null,
            )
        if (contacts.isNotEmpty() && callWord && !attachNow) {
            askContacts = contacts
            askContactWord = found.firstOrNull()?.word
            askContactFor = id
            askContactLeft = if (contacts.size > 1) 8 else 4
        }
        // Счётчик берём напрямую: notesCount объявлен ниже по коду, из локальной функции он не виден.
        val total = store.count()
        Log.i(
            TAG,
            "заметка за сеанс: id=%d, всего %d, дата %s, весь день %s, категория %s, текст: %s".format(
                id,
                total,
                parsed.datetime?.let { CLOCK_TEXT.format(java.util.Date(it)) } ?: "нет",
                if (parsed.allDay) "да" else "нет",
                selectedCategory ?: "нет",
                parsed.text,
            ),
        )
        // Категорию не назвали и не выбрали — спросим окном после записи, как в боевом.
        if (selectedCategory == null) {
            askCatId = id
            askCatHint = hint
            Log.i(TAG, "категория не выбрана — окно выбора для заметки #%d".format(id))
        }
        // БАГ (найден 15.11.2026): планирование стояло ПОСЛЕ `return id` и никогда не выполнялось —
        // голосовые заметки с датой не будили. Теперь напоминание ставится до выхода.
        val due = parsed.datetime
        if (due != null && due > System.currentTimeMillis()) {
            Reminders.schedule(context, id, due, parsed.text, selectedCategory ?: hint, parsed.allDay)
            Log.i(TAG, "напоминание запланировано на %s (заметка #%d)".format(
                CLOCK_TEXT.format(java.util.Date(due)), id))
        }
        return id
    }
    var notesCount by remember { mutableIntStateOf(0) }

    val trace = remember { ArrayDeque<Float>(TRACE + 2) }

    var transcriber by remember { mutableStateOf<LiveTranscriber?>(null) }

    /** Сохранить сеанс и уйти со экрана; если категорию надо спросить — остаёмся на окне. */
    fun finishSession() {
        saveSession()
        if (askCatId == null && askContacts.isEmpty()) onClose()
    }

    /** Остановить запись и сохранить заметку: путь общий для кнопки и авто-остановки. */
    fun stopAndSave() {
        recorder.stop()
        transcriber?.finish()
        recording = false
        // Пока идёт распознавание и сохранение, в кнопке не должно быть микрофона.
        stopping = true
        Log.i(TAG, "запись остановлена на %d с".format(seconds))
        scope.launch {
            val engine = transcriber
            var waited = 0
            while (engine?.busy == true && waited < 15000) {
                delay(200)
                waited += 200
            }
            delay(300)
            Log.i(TAG, "распознавание успокоилось через %d мс".format(waited))
            finishSession()
        }
    }

    /** Отмена сеанса (заметка #81): запись выбрасывается, заметка не создаётся. */
    fun cancelSession(reason: String) {
        recorder.stop()
        transcriber?.finish()
        recording = false
        session.setLength(0)
        phrases.clear()
        Log.i(TAG, "сеанс отменён ($reason) — заметка не создаётся")
        onClose()
    }

    // Системный жест «назад» (свайп от края) раньше закрывал приложение целиком. Теперь это
    // отмена записи: надиктованное не сохраняется, приложение остаётся (заметка #81).
    // Сохраняет только кнопка «Назад» на экране и авто-остановка по тишине.
    BackHandler {
        if (recording || session.isNotEmpty()) {
            cancelSession("жест назад")
        } else {
            onClose()
        }
    }

    // Авто-остановка: владелец «окончание записи автоматом не детектирует». Если после речи
    // тишина дольше настройки (silenceSec, по умолчанию 3 с) — останавливаемся сами.
    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        val silenceMs = ((store.getKv("silenceSec")?.toFloatOrNull() ?: 3f) * 1000L).toLong()
        if (silenceMs <= 0L) return@LaunchedEffect
        while (true) {
            delay(250)
            val since = System.currentTimeMillis() - maxOf(lastPhraseAt, lastVoice.get(), startedAt)
            if (session.isNotEmpty() && since > silenceMs) {
                Log.i(TAG, "тишина %.1f с — авто-остановка".format(since / 1000f))
                stopAndSave()
                break
            }
        }
    }
    var vad by remember { mutableStateOf<SileroVad?>(null) }
    var showDev by remember { mutableStateOf(false) }
    var geometryLogged by remember { mutableStateOf(false) }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val cores = remember { Runtime.getRuntime().availableProcessors() }
    var asrThreads by remember {
        // По умолчанию 1 поток: у onnxruntime 0 значит «сам реши», а на этом телефоне быстрее всего
        // именно один поток (замеры 06.11.2026: 1 поток 322 мс против 61183 мс на 7).
        mutableFloatStateOf(store.getKv("threads")?.toFloatOrNull() ?: 1f)
    }
    var engineVersion by remember { mutableIntStateOf(0) }
    // Настройки берём из базы (таблица kv), а не только из памяти: иначе подобранные
    // значения сбрасывались при каждом перезапуске. Нет записи — берём значение алгоритма.
    var dbWindow by remember { mutableFloatStateOf(store.getKv("dbWindow")?.toFloatOrNull() ?: wave.dbWindow) }
    var noiseGate by remember { mutableFloatStateOf(store.getKv("noiseGate")?.toFloatOrNull() ?: wave.noiseGate) }
    var curve by remember { mutableFloatStateOf(store.getKv("curve")?.toFloatOrNull() ?: wave.curve) }
    var lastParamLog by remember { mutableStateOf(0L) }

    val askPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    LaunchedEffect(Unit) {
        if (!granted) askPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(autoStart, granted) {
        if (autoStart && granted && !recording) {
            recording = recorder.start()
            Log.i(TAG, "запись запущена из интента: %s".format(recording))
        }
    }

    LaunchedEffect(Unit) {
        Log.i(
            TAG,
            "настройки загружены из базы: шкала %.1f дБ, порог %.3f, кривая %.2f, потоков %d".format(
                dbWindow,
                noiseGate,
                curve,
                asrThreads.toInt(),
            ),
        )
    }

    // Сохраняем с задержкой, чтобы не писать в базу на каждое движение ползунка.
    LaunchedEffect(dbWindow, noiseGate, curve, asrThreads) {
        delay(500)
        store.setKv("dbWindow", dbWindow.toString())
        store.setKv("noiseGate", noiseGate.toString())
        store.setKv("curve", curve.toString())
        store.setKv("threads", asrThreads.toString())
        Log.i(
            TAG,
            "настройки сохранены: шкала %.1f дБ, порог %.3f, кривая %.2f, потоков %d".format(
                dbWindow,
                noiseGate,
                curve,
                asrThreads.toInt(),
            ),
        )
    }

    LaunchedEffect(dbWindow, noiseGate, curve) {
        wave.dbWindow = dbWindow
        wave.noiseGate = noiseGate
        wave.curve = curve
        val now = System.currentTimeMillis()
        if (now - lastParamLog > 700) {
            lastParamLog = now
            Log.i(TAG, "НАСТРОЙКИ: " + wave.describe())
        }
    }

    // Прогрев распознавания делаем ОДИН раз при открытии экрана: модель тяжёлая (231 МБ),
    // и в боевом приложении она тоже поднимается заранее. Ключ `recording` тут не годится —
    // эффект успевал запуститься дважды и создавал два движка (в логе это два «готово»).
    // `engineVersion` меняется, когда владелец выбрал другое число потоков: движок пересоздаётся.
    LaunchedEffect(engineVersion) {
        withContext(Dispatchers.IO) {
            try {
                val detector = vad ?: SileroVad(context).also { vad = it }
                recorder.detector = detector
                val live =
                    transcriber ?: LiveTranscriber(context, ModelManager(context)) { text ->
                        phrases.add(text)
                        // Фразу только копим: заметка сохраняется одна, при остановке записи.
                        if (session.isNotEmpty()) session.append(' ')
                        session.append(text)
                        // Отмечаем время речи: по нему работает авто-остановка.
                        lastPhraseAt = System.currentTimeMillis()
                    }.also { transcriber = it }
                recorder.onChunk = { bytes, count -> live.onChunk(bytes, count, recorder.speechProb) }
                Log.i(TAG, "распознавание на ходу готово (VAD доступен: %s)".format(detector.available))
            } catch (t: Throwable) {
                Log.e(TAG, "не удалось поднять распознавание", t)
            }
        }
    }

    // Остановка записи: забрать остаток звука в распознавание.
    LaunchedEffect(recording) {
        if (!recording) transcriber?.finish()
    }

    DisposableEffect(Unit) {
        onDispose {
            store.close()
            transcriber?.close()
            vad?.close()
            recorder.cancel()
        }
    }

    LaunchedEffect(recording) {
        if (!recording) {
            level = 0f
            return@LaunchedEffect
        }

        wave.reset()
        var frame = 0
        var lastDraw = 0L
        var fpsCount = 0
        var fpsStart = 0L
        trace.clear()

        while (recording) {
            val now = withFrameNanos { it }
            if (lastDraw != 0L && now - lastDraw < FRAME_NS) continue // ограничение 60 кадров/с
            lastDraw = now
            frame++
            fpsCount++
            if (fpsStart == 0L) {
                fpsStart = now
            } else if (now - fpsStart >= 1_000_000_000L) {
                fps = fpsCount
                fpsCount = 0
                fpsStart = now
            }

            rawRms = recorder.rms
            raw = wave.rawFromRms(rawRms)
            // Голос слышно прямо сейчас — запоминаем момент: от него считается тишина.
            if (raw >= VOICE_LEVEL) lastVoice.set(System.currentTimeMillis())
            val shown = wave.value(raw, now)
            trace.addLast(shown)
            while (trace.size > TRACE) trace.removeFirst()
            level = shown
            version++

            if (frame % 120 == 0) {
                Log.i(
                    TAG,
                    "кадры: %d/с, распознаёт: %s, фраз: %d".format(fps, if (transcriber?.busy == true) "да" else "нет", phrases.size),
                )
            }
        }
    }

    // #102/#140: сегмент записи — 30 с (было 10), и он продлевается, пока человек говорит.
    // Владелец: «десяти секунд типовой заметке не хватает — давай хотя бы 30 и автопродление».
    val baseMaxSec = remember {
        (store.getKv("recordMaxSec")?.toFloatOrNull() ?: 30f).coerceIn(10f, 120f)
    }
    var recordMaxSec by remember { mutableFloatStateOf(baseMaxSec) }
    var extensions by remember { mutableIntStateOf(0) }

    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        seconds = 0
        extensions = 0
        recordMaxSec = baseMaxSec
        stopping = false
        while (recording) {
            delay(1000)
            seconds++
            if (seconds >= recordMaxSec) {
                // Автопродление: пока в последние 3 с была речь или микрофон слышит голос,
                // сегмент растягивается ещё на baseMaxSec (всего не больше 6 продлений).
                val speaking = System.currentTimeMillis() - lastPhraseAt < 3000L || level > 0.45f
                if (speaking && extensions < 6) {
                    extensions++
                    recordMaxSec += baseMaxSec
                    Log.i(TAG, "речь продолжается — запись продлена до %.0f с".format(recordMaxSec))
                    continue
                }
                Log.i(TAG, "предел записи %.0f с — сохраняем заметку".format(recordMaxSec))
                stopAndSave()
                break
            }
        }
    }

    // Фон окна прозрачный (тема + FLAG_SHOW_WALLPAPER), поэтому за экраном видны обои —
    // как в боевом приложении. Свою подложку здесь НЕ рисуем: она перекрывала обои.
    // Таймер окна: как в боевом, «сплэш категорий» закрывается сам, если его не трогают.
    LaunchedEffect(askCatId) {
        val id = askCatId ?: return@LaunchedEffect
        val sec = AppSettings.num(store, AppSettings.CAT_SHEET_SEC, AppSettings.DEFAULT_CAT_SHEET_SEC.toFloat(), 0f..15f).toInt()
        askCatLeft = sec
        if (sec <= 0) return@LaunchedEffect
        while (askCatLeft > 0) {
            delay(1000)
            askCatLeft -= 1
        }
        if (askCatId == id) {
            Log.i(TAG, "окно категории закрылось по таймеру (%d с)".format(sec))
            askCatId = null
            onClose()
        }
    }

    // Окно «прикрепить контакт?» живёт недолго: не мешаем закрыть запись.
    // На выбор из тёзок даём вдвое больше времени.
    LaunchedEffect(askContacts) {
        val list = askContacts
        if (list.isEmpty()) return@LaunchedEffect
        while (askContactLeft > 0) {
            delay(1000)
            askContactLeft -= 1
        }
        if (askContacts == list) {
            Log.i(TAG, "контакт не прикреплён — окно закрылось (%d вариантов)".format(list.size))
            askContacts = emptyList()
            askContactFor = null
            onClose()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars)
                    .padding(
                        start = Design.padSide,
                        end = Design.padSide,
                        top = Design.padTop,
                        bottom = Design.padBottom,
                    ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Стрелка назад: запись открывается кнопкой микрофона на главном экране.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_back),
                    contentDescription = "Назад",
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.textPrimary.copy(alpha = 0.85f)),
                    modifier =
                        Modifier
                            .size(22.dp)
                            .clickable {
                                Haptics.tick(hapticView)
                                // Уходим назад — надиктованное сохраняем, чтобы не потерять.
                                finishSession()
                            },
                )
            }

            // Развёртка стоит в верхней трети экрана (просьба владельца): сверху только небольшой отступ.
            Spacer(Modifier.height(6.dp))

            // Развёртка (симметричный контур, вторичные следы со сдвигом по фазе).
            Canvas(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(WAVE_HEIGHT),
            ) {
                val seen = version
                if (seen < 0) return@Canvas

                val values = trace.toList()
                if (values.size < 8) return@Canvas

                val n = values.size
                val stepX = size.width / (n - 1).toFloat()
                val centerY = size.height / 2f
                val maxAmp = size.height / 2f - 2f
                val px = density

                val sm = FloatArray(n) { i ->
                    val a = values.getOrElse(i - 1) { values[i] }
                    val b = values[i]
                    val c = values.getOrElse(i + 1) { values[i] }
                    (a + 2f * b + c) / 4f
                }

                fun layerPath(
                    shift: Int,
                    sign: Float,
                    scale: Float,
                ): Path {
                    val path = Path()
                    var started = false
                    for (i in 0 until n) {
                        val j = i - shift
                        if (j < 0) continue
                        val x = i * stepX
                        val y = centerY - sign * sm[j] * scale * maxAmp
                        if (!started) {
                            path.moveTo(x, y)
                            started = true
                        } else {
                            path.lineTo(x, y)
                        }
                    }
                    return path
                }

                val band = Path()
                for (i in 0 until n) {
                    val x = i * stepX
                    val y = centerY - sm[i] * maxAmp
                    if (i == 0) band.moveTo(x, y) else band.lineTo(x, y)
                }
                for (i in n - 1 downTo 0) {
                    band.lineTo(i * stepX, centerY + sm[i] * maxAmp)
                }
                band.close()
                // Заливка контура. На прозрачном фоне (обои) она была почти невидимой — 0.05…0.11.
                // Кладём её на тёмную подложку и делаем плотнее: форма читается на любых обоях,
                // но прозрачности экрана это не отменяет — подложка только под контуром.
                drawPath(path = band, color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.20f))
                drawPath(
                    path = band,
                    brush =
                        Brush.horizontalGradient(
                            colors =
                                listOf(
                                    TraceGreen.copy(alpha = 0.22f),
                                    TraceBlue.copy(alpha = 0.38f),
                                ),
                            startX = 0f,
                            endX = size.width,
                        ),
                )

                /** Градиент зелёный → синий с нужной прозрачностью слоя. */
                fun traceBrush(alpha: Float): Brush =
                    Brush.horizontalGradient(
                        colors = listOf(TraceGreen.copy(alpha = alpha), TraceBlue.copy(alpha = alpha)),
                        startX = 0f,
                        endX = size.width,
                    )

                for (layer in LAYERS.reversed()) {
                    val stroke =
                        Stroke(
                            width = layer.widthDp * px,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                    // Тёмная обводка тем же контуром, но шире: держит след читаемым поверх обоев.
                    // Без неё бледный след на светлых обоях попросту исчезает.
                    val outline =
                        Stroke(
                            width = layer.widthDp * px + 2.6f * px,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )
                    for (sign in listOf(-1f, 1f)) {
                        val path = layerPath(layer.shiftSamples, sign, layer.scale)
                        drawPath(
                            path = path,
                            color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f),
                            style = outline,
                        )
                        drawPath(path = path, brush = traceBrush(layer.alpha), style = stroke)
                    }
                }
            }

            // Распознанный текст во время записи НЕ показываем (заметка #73): владелец назвал это
            // лишним и усложняющим — смотреть на бегущую строку во время речи не нужно.
            // Текст всё равно уходит в заметку при остановке записи.

            Text(
                text =
                    when {
                        recording -> "Слушаю…"
                        stopping -> "Распознаю…"
                        else -> "Готов записывать"
                    },
                color = Design.textPrimary,
                fontSize = Design.textBody,
                modifier = Modifier.padding(top = 10.dp),
            )

            // Остаток записи — крупными цифрами прямо в центре кнопки (просьба владельца:
            // «без таймера и квадратика, цифры секунд по центру»).
            val digitsPaint =
                remember {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        textAlign = android.graphics.Paint.Align.CENTER
                        typeface =
                            android.graphics.Typeface.create(
                                "sans-serif-medium",
                                android.graphics.Typeface.BOLD,
                            )
                    }
                }
            // Кнопка записи: красная полупрозрачная с рамкой и свечением по уровню.
            Box(
                modifier = Modifier.padding(top = 28.dp).size(Design.fab),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Свечение намеренно тихое: в боевом приложении это box-shadow, то есть размытие,
                    // а не сплошное пятно акцента. Прежние 0.22+0.7·уровень владелец назвал слишком яркими.
                    val glowAlpha = Design.glowAlphaMin + Design.glowAlphaRange * level
                    val glowRadius = size.minDimension * 0.62f +
                        (Design.glowRadiusMin + (Design.glowRadiusMax - Design.glowRadiusMin) * level).toPx()
                    drawCircle(
                        brush =
                            Brush.radialGradient(
                                colors =
                                    listOf(
                                        accent.copy(alpha = glowAlpha),
                                        accent.copy(alpha = 0f),
                                    ),
                                center = center,
                                radius = glowRadius,
                            ),
                        radius = glowRadius,
                    )

                    // Кольца-таймера больше нет: остаток показывают цифры в центре кнопки.
                    // В стеклянном виде кольцо остаётся — там оно часть оформления.

                    // Фон круга рисуется ЗДЕСЬ, до глифа. Раньше он был .background() на
                    // кликабельном Box и лежал поверх этого Canvas: в M3 непрозрачный
                    // errorContainer полностью скрывал и квадратик, и цифры.
                    val fillColor =
                        if (Design.style == "material") {
                            Design.m3()?.errorContainer ?: Design.stopRed.copy(alpha = 0.15f)
                        } else {
                            Design.stopRed.copy(alpha = 0.15f)
                        }
                    val r = size.minDimension / 2f
                    // «Воздушность»: мягкий ореол вокруг кнопки, полупрозрачная заливка, которая
                    // тает к краю, и тонкая обводка — кнопка просвечивает фоном, а не выглядит пятном.
                    drawCircle(color = fillColor.copy(alpha = 0.22f), radius = r * 1.18f)
                    drawCircle(
                        brush =
                            Brush.radialGradient(
                                colors = listOf(fillColor.copy(alpha = 0.58f), fillColor.copy(alpha = 0.30f)),
                                center = center,
                                radius = r,
                            ),
                        radius = r,
                    )
                    drawCircle(
                        color = fillColor.copy(alpha = 0.55f),
                        radius = r,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )

                    // Прогресс по окружности: сколько осталось до предела записи (он продлевается,
                    // пока идёт речь). Дуга светится: ореол → полутень → ядро → белый блик.
                    val ringInset = 3.dp.toPx()
                    val ringTopLeft = Offset(ringInset, ringInset)
                    val ringSize = Size(size.width - ringInset * 2f, size.height - ringInset * 2f)
                    val ringColor = Design.stopRed
                    drawArc(
                        color = ringColor.copy(alpha = 0.16f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = ringTopLeft,
                        size = ringSize,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                    if (recording) {
                        val leftFrac = (1f - seconds / recordMaxSec).coerceIn(0f, 1f)
                        val sweep = 360f * leftFrac
                        val layers =
                            listOf(
                                20.dp to 0.10f,
                                12.dp to 0.22f,
                                6.dp to 0.45f,
                                4.dp to 1f,
                            )
                        for ((w, a) in layers) {
                            drawArc(
                                color = ringColor.copy(alpha = a),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = ringTopLeft,
                                size = ringSize,
                                style = Stroke(width = w.toPx(), cap = StrokeCap.Round),
                            )
                        }
                        // Блик по центру дуги: тонкая светлая линия — «неон».
                        drawArc(
                            color = Color.White.copy(alpha = 0.55f),
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = ringTopLeft,
                            size = ringSize,
                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    // M3: глиф кнопки лежит на errorContainer — значит onErrorContainer.
                    val glyphColor =
                        if (Design.style == "material") {
                            Design.m3()?.onErrorContainer ?: Design.stopRed
                        } else {
                            Design.stopRed
                        }
                    if (recording) {
                        // Секунды, оставшиеся до предела записи (он продлевается, пока идёт речь).
                        val leftSec = (recordMaxSec - seconds).coerceAtLeast(0f)
                        digitsPaint.color = glyphColor.toArgb()
                        digitsPaint.textSize = size.minDimension * 0.40f
                        val baseline = size.height / 2f - (digitsPaint.ascent() + digitsPaint.descent()) / 2f
                        drawContext.canvas.nativeCanvas.drawText(
                            "%d".format(leftSec.roundToInt()),
                            size.width / 2f,
                            baseline,
                            digitsPaint,
                        )
                    } else if (stopping) {
                        // Запись уже остановлена, идёт распознавание: микрофон здесь сбивал бы
                        // с толку («почему опять можно говорить?») — рисуем галочку.
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        drawLine(
                            color = glyphColor,
                            start = Offset(cx - 13.dp.toPx(), cy),
                            end = Offset(cx - 4.dp.toPx(), cy + 9.dp.toPx()),
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = glyphColor,
                            start = Offset(cx - 4.dp.toPx(), cy + 9.dp.toPx()),
                            end = Offset(cx + 13.dp.toPx(), cy - 10.dp.toPx()),
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    } else {
                        val capW = 18.dp.toPx()
                        val capH = 32.dp.toPx()
                        val lift = 9.dp.toPx()   // микрофон поднят внутри кнопки (просьба владельца)
                        val capTop = (size.height - capH) / 2f - 4.dp.toPx() - lift
                        drawRoundRect(
                            color = glyphColor,
                            topLeft = Offset((size.width - capW) / 2f, capTop),
                            size = Size(capW, capH),
                            cornerRadius = CornerRadius(capW / 2f, capW / 2f),
                        )
                        drawArc(
                            color = glyphColor,
                            startAngle = 0f,
                            sweepAngle = 180f,
                            useCenter = false,
                            topLeft = Offset((size.width - 34.dp.toPx()) / 2f, capTop + capH - 12.dp.toPx()),
                            size = Size(34.dp.toPx(), 30.dp.toPx()),
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawLine(
                            color = glyphColor,
                            start = Offset(size.width / 2f, capTop + capH + 18.dp.toPx()),
                            end = Offset(size.width / 2f, capTop + capH + 28.dp.toPx()),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .then(
                                if (Design.style == "material") {
                                    Modifier
                                } else {
                                    Modifier.border(2.dp, Design.stopRed.copy(alpha = 0.4f), CircleShape)
                                },
                            )
                            // Фон круга рисует Canvas ниже глифа — см. комментарий там.
                            .clickable {
                                Haptics.tick(hapticView)
                                if (recording) {
                                    stopAndSave()
                                } else if (stopping) {
                                    // Распознавание ещё идёт — новую запись не начинаем.
                                    Log.i(TAG, "нажатие во время распознавания — игнорируем")
                                } else if (granted) {
                                    startedAt = System.currentTimeMillis()
                                    lastPhraseAt = startedAt
                                    lastVoice.set(startedAt)
                                    session.setLength(0)
                                    phrases.clear()
                                    recording = recorder.start()
                                    Log.i(TAG, "запись запущена: %s".format(recording))
                                }
                            },
                )
            }

            // Облако категорий: переносится по строкам, стоит по центру.
            FlowRow(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(Design.chipGap, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(Design.chipGap),
            ) {
                for (category in recordingCategories(selectedCategory)) {
                    val selected = selectedCategory == category.id
                    val m3 = Design.style == "material"
                    Box(
                        modifier =
                            Modifier
                                .clip(if (m3) Design.chipShape() else RoundedCornerShape(Design.chipRadius))
                                .background(
                                    // M3: tonal-капсула без обводки — цвет категории только подложкой.
                                    category.color.copy(
                                        alpha =
                                            if (m3) {
                                                if (selected) 0.32f else 0.14f
                                            } else {
                                                if (selected) 0.45f else 0.24f
                                            },
                                    ),
                                ).then(
                                    if (m3) {
                                        Modifier
                                    } else {
                                        Modifier.border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = category.color.copy(alpha = if (selected) 1f else 0.55f),
                                            shape = RoundedCornerShape(Design.chipRadius),
                                        )
                                    },
                                ).clickable {
                                    Haptics.tick(hapticView)
                                    selectedCategory = if (selected) null else category.id
                                    Log.i(TAG, "категория выбрана: %s".format(selectedCategory ?: "нет"))
                                }.defaultMinSize(minHeight = if (m3) 48.dp else Design.chipMinHeight)
                                .padding(
                                    horizontal = if (m3) 18.dp else Design.chipPadH,
                                    vertical = if (m3) 11.dp else Design.chipPadV,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = category.name,
                            color = if (m3) { if (selected) Design.textPrimary else Design.textPrimary.copy(alpha = 0.9f) } else Design.textPrimary,
                            fontSize = Design.chipFont,
                            fontWeight = if (m3 && selected) FontWeight.Medium else FontWeight.Normal,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Text(
                text =
                if (showDev) {
                    "⚙ подбор уровня — скрыть"
                } else {
                    "⚙ подбор уровня · заметок %d".format(notesCount)
                },
                color = Design.textSecondary.copy(alpha = 0.55f),
                fontSize = Design.textCaption,
                modifier =
                    Modifier.clickable {
                        Haptics.tick(hapticView)
                        showDev = !showDev
                    },
            )

            if (showDev) {
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(
                        text =
                            "rms %d · сырая %.3f · фон %.3f · пик %.3f · полоса %.3f · %d к/с · фраза %d мс · заметок %d"
                                .format(
                                    rawRms,
                                    raw,
                                    wave.floor,
                                    wave.peak,
                                    level,
                                    fps,
                                    transcriber?.lastPhraseMs ?: 0,
                                    notesCount,
                                ),
                        color = Design.textSecondary.copy(alpha = 0.8f),
                        fontSize = Design.textMicro,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (!geometryLogged) {
                        LaunchedEffect(Unit) {
                            geometryLogged = true
                            Log.i(
                                TAG,
                                "ГЕОМЕТРИЯ: плотность %.2f, кнопка %.0f px при 130 dp, боковое поле %.0f px, акцент #%06X, обои %s"
                                    .format(
                                        context.resources.displayMetrics.density,
                                        Design.fab.value * context.resources.displayMetrics.density,
                                        Design.padSide.value * context.resources.displayMetrics.density,
                                        accent.toArgb() and 0xFFFFFF,
                                        if (Build.VERSION.SDK_INT >= 31) "размываются" else "без размытия",
                                    ),
                            )
                        }
                    }
                }
            }
        }

            // Окно выбора категории (заметка #74): появляется после записи, если категорию
            // не назвали и не выбрали. Голосом категорию не определяем — только этим окном.
            if (askCatId == null && askContacts.isNotEmpty()) {
                AskContactOverlay(
                    contacts = askContacts,
                    secondsLeft = askContactLeft,
                    accent = accent,
                    onAttach = { person ->
                        val target = askContactFor
                        if (target != null && person != null) {
                            store.setContact(target, person)
                            // Запоминаем выбор: в следующий раз этот человек будет первым,
                            // а при слове «позвонить» — прикрепится без вопроса.
                            if (askContacts.size > 1) {
                                askContactWord?.let { word ->
                                    Contacts.rememberPick(context, word, person.id, person.name)
                                }
                            }
                            Log.i(TAG, "контакт %s прикреплён к заметке #%d".format(person.name, target))
                        }
                        askContacts = emptyList()
                        askContactFor = null
                        onClose()
                    },
                )
            }

            if (askCatId != null) {
                AskCategoryOverlay(
                    accent = accent,
                    secondsLeft = askCatLeft,
                    hint = askCatHint,
                    onPick = { categoryId ->
                        val id = askCatId
                        if (id != null) {
                            store.setCategory(id, categoryId)
                            Log.i(TAG, "категория из окна: %s (заметка #%d)".format(categoryId ?: "нет", id))
                        }
                        askCatId = null
                        askCatHint = null
                        if (askContacts.isEmpty()) onClose()
                    },
                )
            }
    }
}

@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    accent: Color,
    range: ClosedFloatingPointRange<Float>,
    onFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = label,
                color = Design.textSecondary.copy(alpha = 0.85f),
                fontSize = Design.textCaption,
            )
            Text(
                text = "%.2f".format(value),
                color = accent,
                fontSize = Design.textCaption,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
            valueRange = range,
            colors =
                SliderDefaults.colors(
                    thumbColor = Design.controlTint,
                    activeTrackColor = Design.controlTint,
                    activeTickColor = Design.onControlTint,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Окно выбора категории после записи — как всплывающее окно боевого приложения: стеклянная
 * карточка по центру, плитки категорий и «Без категории». Таймер (если задан) закрывает окно
 * само, тогда заметка остаётся без категории.
 */
@OptIn(ExperimentalLayoutApi::class)
/**
 * #84: «Прикрепить контакт?» — короткое окно после записи, если фамилия из телефонной книги
 * нашлась в тексте, а слова «позвонить» не было (тогда контакт крепится молча).
 * Если тёзок несколько, вместо одного контакта — список: человек выбирает, кому звонить.
 */
@Composable
private fun AskContactOverlay(
    contacts: List<NoteContact>,
    secondsLeft: Int,
    accent: Color,
    onAttach: (NoteContact?) -> Unit,
) {
    val single = contacts.size == 1
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable { onAttach(null) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth(0.86f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Design.glassRgb.copy(alpha = 0.96f))
                    .border(1.dp, Design.border, RoundedCornerShape(24.dp))
                    .clickable { }
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (single) {
                ContactAvatar(contact = contacts.first(), size = 58.dp, accent = accent)
            }
            Text(
                text = if (single) "Прикрепить контакт?" else "Кого прикрепить?",
                color = Design.textPrimary,
                fontSize = Design.textBodyLarge,
                modifier = Modifier.padding(top = 10.dp),
            )
            if (single) {
                Text(
                    text = "%s · %s".format(contacts.first().display, contacts.first().number),
                    color = Design.textSecondary,
                    fontSize = Design.textSmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            } else {
                Text(
                    text = "В книге несколько человек с этой фамилией",
                    color = Design.textSecondary.copy(alpha = 0.8f),
                    fontSize = Design.textCaption,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(10.dp))
                // Строки-варианты: тап по строке сразу крепит этот контакт.
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    contacts.forEach { c ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Design.glassRgb.copy(alpha = 0.45f))
                                    .border(1.dp, Design.border, RoundedCornerShape(14.dp))
                                    .clickable { onAttach(c) }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                        ) {
                            ContactAvatar(contact = c, size = 32.dp, accent = accent)
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = c.display,
                                    color = Design.textPrimary,
                                    fontSize = Design.textSmall,
                                    maxLines = 1,
                                )
                                Text(
                                    text = c.number,
                                    color = Design.textSecondary,
                                    fontSize = Design.textMicro,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            if (secondsLeft > 0) {
                Text(
                    text = "закроется через %d с".format(secondsLeft),
                    color = Design.textSecondary.copy(alpha = 0.7f),
                    fontSize = Design.textMicro,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Design.glassRgb.copy(alpha = 0.55f))
                            .border(1.dp, Design.border, RoundedCornerShape(14.dp))
                            .clickable { onAttach(null) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Не надо", color = Design.textPrimary, fontSize = Design.textSmall)
                }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Design.btnFill(accent))
                            .clickable { onAttach(contacts.firstOrNull()) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (single) "Прикрепить" else "Первый",
                        color = Design.btnText(accent),
                        fontSize = Design.textSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskCategoryOverlay(
    accent: Color,
    secondsLeft: Int,
    hint: String? = null,
    onPick: (String?) -> Unit,
) {
    // #115: подсказанную категорию показываем первой и подписываем — так её видно сразу,
    // а остальные остаются под рукой, если разбор ошибся.
    val ordered = recordingCategories(null).sortedBy { if (it.id == hint) 0 else 1 }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable { onPick(null) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth(0.9f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Design.glassRgb.copy(alpha = 0.96f))
                    .border(1.dp, Design.border, RoundedCornerShape(24.dp))
                    .clickable { }
                    .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text =
                    if (hint != null) {
                        val name = Categories.names.firstOrNull { it.first == hint }?.second ?: ""
                        "Похоже на «%s». Куда отнести?".format(name)
                    } else {
                        "Куда отнести заметку?"
                    },
                color = Design.textPrimary,
                fontSize = Design.textBodyLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (secondsLeft > 0) {
                Text(
                    text = "закроется через %d с".format(secondsLeft),
                    color = Design.textSecondary.copy(alpha = 0.8f),
                    fontSize = Design.textCaption,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(Design.chipGap, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(Design.chipGap),
            ) {
                for (category in ordered) {
                    val suggested = category.id == hint
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(Design.chipRadius))
                                .background(category.color.copy(alpha = if (suggested) 0.55f else 0.30f))
                                .border(
                                    if (suggested) 2.dp else 1.dp,
                                    category.color.copy(alpha = if (suggested) 0.95f else 0.65f),
                                    RoundedCornerShape(Design.chipRadius),
                                )
                                .clickable { onPick(category.id) }
                                .defaultMinSize(minHeight = Design.chipMinHeight)
                                .padding(horizontal = Design.chipPadH, vertical = Design.chipPadV),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (suggested) "🎤 ${category.name}" else category.name,
                            color = Design.textPrimary,
                            fontSize = Design.chipFont,
                            fontWeight = if (suggested) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            Text(
                text = "Без категории",
                color = Design.textSecondary,
                fontSize = Design.textSmall,
                modifier =
                    Modifier
                        .padding(top = 14.dp)
                        .clip(RoundedCornerShape(Design.chipRadius))
                        .clickable { onPick(null) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
