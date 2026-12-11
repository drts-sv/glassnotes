package com.glassnotes.dev

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border

import androidx.compose.foundation.layout.heightIn

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.AnimationEndReason
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Главный экран — по боевому приложению: карточка заголовка с кольцом прогресса и тремя кнопками
 * (поиск, отбор, настройки), чипы отбора, вкладки «Активные/Выполнено» со счётчиками, поиск и список.
 *
 * Вид карточек заметок не меняется: он одобрен владельцем (стекло, радиус 14, поля 14×12,
 * оттенок по категории, свайпы вправо/влево, меню по долгому нажатию).
 */
@OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
)
@Composable
fun NotesScreen(
    store: NotesStore,
    accent: Color,
    onRecord: () -> Unit = {},
    onExport: () -> Unit = {},
    onImport: () -> Unit = {},
    openOnStart: String? = null,
    /** Счётчик тапов по уведомлению ревью: >0 — показать ревью, не глядя на reviewShownFor. */
    reviewSignal: Int = 0,
    /** Сообщить наверх, что сигнал обработан: сигнал после этого гаснет (#153). */
    onReviewHandled: () -> Unit = {},
) {
    var notes by remember { mutableStateOf<List<NoteRow>>(emptyList()) }
    var tab by remember { mutableStateOf("active") }
    var revision by remember { mutableIntStateOf(0) }
    // revision — счётчик обновлений списка: локальные правки и возврат из других окон.
    // При каждом новом открытии приложения — вкладка «Активные», как бы ни закрыли прошлый раз.
    // Ловим ON_START: это и холодный запуск, и возврат из фона.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_START) tab = "active"
                // Возврат из окна быстрой заметки: база могла измениться снаружи — перечитываем.
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) revision++
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var shoppingOpen by remember { mutableStateOf(false) }
    var dateFilter by remember { mutableStateOf<String?>(null) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }

    // Тема: "auto" идёт за системой. Перечитываем при открытии/закрытии настроек,
    // потому что там выбирают «светлая / тёмная / как в системе».
    val systemDark = isSystemInDarkTheme()
    LaunchedEffect(settingsOpen, systemDark) {
        Design.setTheme(AppSettings.themeMode(store), systemDark)
    }

    val context = LocalContext.current
    // Озвучка заметок системным TTS (заметка #82). Один движок на экран, гасим при выходе.
    val speaker = remember { Speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    // Отклик в диалоге: LocalView читаем здесь — внутри clickable его вызывать нельзя.
    val screenView = LocalView.current

    // Лист заметки: открывается нажатием на карточку. Меняются текст, дата/время, категория —
    // как в боевом приложении (там это openNoteSheet + openEdit).
    var editNote by remember { mutableStateOf<NoteRow?>(null) }
    // Просмотр заметки (noteSheet боевого): карточка с текстом и кнопками
    // «Изменить»/«Удалить». Редактор открывается только по «Изменить».
    var sheetNote by remember { mutableStateOf<NoteRow?>(null) }
    var editText by remember { mutableStateOf("") }
    // Дата и время — отдельными значениями, как в боевом editDate/editTime: дата без
    // времени = «весь день», время без даты ставит сегодняшнюю дату.
    var editDate by remember { mutableStateOf<LocalDate?>(null) }
    var editTime by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var editCats by remember { mutableStateOf(emptySet<String>()) }
    // #84/#148: контакт в редакторе. Сняли крестиком — больше не ищем автоматически.
    var editContact by remember { mutableStateOf<NoteContact?>(null) }
    var editContactDropped by remember { mutableStateOf(false) }
    // #189: «нажатии удаляет, но это непонятно» — снятый контакт запоминаем,
    // чтобы под полем появилась строка «Контакт откреплён · вернуть».
    var droppedContact by remember { mutableStateOf<NoteContact?>(null) }

    // #84: в редакторе тап по контакту открывает свой выбор из книги. Системный ACTION_PICK
    // каждый раз спрашивает «чем открыть» — своя книга этого диалога не даёт вообще.
    var contactPickOpen by remember { mutableStateOf(false) }
    // #117/#118: «Улучшить текст» через DeepSeek — запрос уходит из редактора, ответ показываем
    // в отдельной панели, чтобы «Применить» не теряло исходный текст.
    var aiOpen by remember { mutableStateOf(false) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiSource by remember { mutableStateOf("") }
    var aiReply by remember { mutableStateOf<DeepSeek.Reply?>(null) }
    var aiError by remember { mutableStateOf<String?>(null) }
    // Пункты «что изменено» — отдельный платный запрос, поэтому пусто до нажатия.
    var aiChanges by remember { mutableStateOf("") }
    var aiChangesBusy by remember { mutableStateOf(false) }
    // Цена второго запроса («что изменено») — показываем рядом с пунктами.
    var aiChangesCost by remember { mutableStateOf<DeepSeek.Cost?>(null) }

    /** Заполняет редактор значениями заметки и открывает его. Вызывать и из меню, и из листа. */
    fun openEditor(n: NoteRow) {
        editText = n.text
        editCats = n.categoryIds.toSet()
        val at = n.datetime
        if (at != null && at > 0L) {
            val dt = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
            editDate = dt.toLocalDate()
            editTime = if (n.allDay) null else (dt.hour to dt.minute)
        } else {
            editDate = null
            editTime = null
        }
        // Контакт показываем только сохранённый. Автопоиск по тексту убран: заметка «…кнопки
        // сохранения в карточке…» подтягивала «Анастасию Кари» (стем «кар»), и редактор
        // открывался с чужим контактом. Прикрепить вручную можно кнопкой ниже.
        editContactDropped = false
        droppedContact = null
        editContact = n.contact
        editNote = n
    }
    /** «Сегодня»/«Завтра» — дата без часа: показывает так же, как «весь день» в поле. */
    fun dayText(plusDays: Int): String {
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.DAY_OF_MONTH, plusDays)
        cal.set(java.util.Calendar.HOUR_OF_DAY, WhenInput.ALL_DAY_HOUR)
        cal.set(java.util.Calendar.MINUTE, 0)
        return WhenInput.display(cal.timeInMillis, allDay = true)
    }

    LaunchedEffect(revision) {
        notes = store.recent(200).mapNotNull { parseNote(it) }
    }

    // Диагностика: сразу открыть лист просмотра или редактор первой заметки, чтобы снять
    // дамп UI и проверить раскладку числами (телефон часто заперт, тапать нечем).
    LaunchedEffect(notes.size, openOnStart) {
        if (notes.isEmpty() || openOnStart == null || sheetNote != null || editNote != null) return@LaunchedEffect
        if (openOnStart == "sheet") sheetNote = notes.first() else openEditor(notes.first())
        Log.i("GlasNotesDev", "диагностика: открыт %s для заметки #%d".format(openOnStart, notes.first().id))
    }

    val shown = NoteFilters.apply(notes, tab, dateFilter, categoryFilter, query)

    // Снимок состояния списка в лог: снаружи интерфейс не читается, а проверять надо данными.
    LaunchedEffect(tab, dateFilter, categoryFilter, query, notes.size) {
        Log.i(
            "GlasNotesDev",
            "список: вкладка %s, отбор %s, категория %s, поиск «%s» → показано %d из %d".format(
                tab,
                dateFilter ?: "нет",
                categoryFilter ?: "нет",
                query,
                shown.size,
                notes.size,
            ),
        )
    }

    if (shoppingOpen) {
        ShoppingScreen(
            store = store,
            accent = accent,
            onClose = { shoppingOpen = false },
        )
        return
    }

    if (settingsOpen) {
        SettingsScreen(
            store = store,
            accent = accent,
            onExport = onExport,
            onImport = onImport,
            onClose = {
                settingsOpen = false
                // Плотность стекла могла поменяться — перечитываем заметки, чтобы шапка и карточки
                // перерисовались с новыми значениями.
                revision++
            },
        )
        return
    }

    // Утреннее ревью: один раз в день, после времени из настроек (reviewShownFor, как в боевом).
    var reviewOpen by remember { mutableStateOf(false) }
    // Решаем один раз за запуск: иначе ревью всплывает повторно, пока список догружается.
    var reviewChecked by remember { mutableStateOf(false) }
    // Последний уже обработанный сигнал: без этого после любого изменения списка
    // (сохранил или удалил заметку) эффект перезапускался и ревью всплывало снова.
    var reviewHandled by remember { mutableStateOf(0) }
    LaunchedEffect(reviewSignal, notes.size) {
        if (reviewSignal > reviewHandled) {
            reviewHandled = reviewSignal
            // Тап по уведомлению: показываем ревью даже если сегодня уже смотрели
            // и даже на пустом списке — иначе нажатие на оповещение «ничего не делает».
            reviewOpen = true
            Log.i("GlasNotesDev", "утреннее ревью: открыто из уведомления (сигнал $reviewSignal)")
        } else if (!reviewChecked && notes.isNotEmpty()) {
            reviewChecked = true
            if (AppSettings.reviewDue(store)) {
                reviewOpen = true
                // Отметку ставим сразу при показе: раньше она писалась только по «Начать день»,
                // и закрытое крестиком ревью всплывало после каждой записи (#97).
                store.setKv(AppSettings.REVIEW_SHOWN_FOR, AppSettings.todayKey())
                Log.i("GlasNotesDev", "утреннее ревью: показываем список дел")
            }
        }
    }
    // #153: сигнал из уведомления одноразовый — сразу гасим наверху, иначе он ждёт в Activity
    // и открывает ревью заново при каждом возврате к списку.
    LaunchedEffect(reviewSignal) {
        if (reviewSignal > 0) onReviewHandled()
    }
    if (reviewOpen) {
        MorningReviewScreen(notes = notes, accent = accent, onClose = {
            reviewOpen = false
            store.setKv(AppSettings.REVIEW_SHOWN_FOR, AppSettings.todayKey())
            Log.i("GlasNotesDev", "утреннее ревью закрыто, до завтра не показываем")
        })
        return
    }

    val editing = editNote
    if (editing != null) {
        val note = editing
        BackHandler(enabled = true) { editNote = null }
        // Окно редактирования — как в боевом приложении (index.html #editOverlay):
        // «📝 Текст», «🏷 Категории», сворачиваемые «📅 Дата» и «⏰ Время» с плитками
        // (неделя Пн…Вс / Сегодня / Завтра / Послезавтра / 🕐 Выбрать / ✕) и системными пикерами.
        // #143: блок даты развёрнут сразу — до него больше не надо докручивать.
        var dateOpen by remember { mutableStateOf(true) }
        var timeOpen by remember { mutableStateOf(false) }
        var datePickerOpen by remember { mutableStateOf(false) }
        var timePickerOpen by remember { mutableStateOf(false) }

        // Раскрытый раздел даты/времени прокручиваем внутрь видимой части: раньше он уходил
        // за нижний край, и до него приходилось скроллить вручную.
        val settingsScroll = rememberScrollState()
        val editScope = rememberCoroutineScope()
        val dateRequester = remember { BringIntoViewRequester() }
        val timeRequester = remember { BringIntoViewRequester() }

        fun timeText(): String = editTime?.let { "%02d:%02d".format(it.first, it.second) } ?: "Не задано"
        fun dateText(): String =
            editDate?.let { d ->
                val today = LocalDate.now()
                when (d) {
                    today -> "Сегодня, " + WhenInput.display(
                        d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), true,
                    )
                    today.plusDays(1) -> "Завтра"
                    today.plusDays(2) -> "Послезавтра"
                    else -> WhenInput.display(
                        d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), true,
                    )
                }
            } ?: "Не задано"

        // #141: сохранение вынесено в лямбду — кнопка стоит в заголовке редактора, где до неё
        // не надо докручивать панель, если текст длинный.
        val saveEdit: () -> Unit = {
            val value = editText.trim()
            if (value.isNotEmpty()) {
                val date = editDate
                val time = editTime
                // Дата без времени = «весь день» (09:00, как при диктовке).
                val at: Long? =
                    date?.let { d ->
                        val h = time?.first ?: WhenInput.ALL_DAY_HOUR
                        val m = time?.second ?: 0
                        d.atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }
                val allDay = time == null
                store.setText(note.id, value)
                store.setCategories(note.id, editCats.toList())
                store.setDatetime(note.id, at, allDay)
                // Контакт пишем вместе с текстом: иначе после правки в редакторе кружок пропадал.
                store.setContact(note.id, editContact)
                Reminders.cancel(context, note.id)
                if (at != null && at > System.currentTimeMillis()) {
                    Reminders.schedule(context, note.id, at, value, editCats.firstOrNull(), allDay)
                }
                revision++
                Ui.toast(context, "Заметка сохранена")
                Log.i(
                    "GlasNotesDev",
                    "заметка #%d изменена: текст %d симв., дата %s, категорий %d".format(
                        note.id,
                        value.length,
                        WhenInput.display(at, allDay).ifEmpty { "нет" },
                        editCats.size,
                    ),
                )
            }
            editNote = null
        }

        // Редактор — та же стеклянная панель, что и просмотр: адаптивная высота, блюр подложки,
        // одинаковый вид у всех трёх окон (просьба владельца 12.11.2026).
        GlassPanel(accent = accent, onDismiss = { editNote = null }, maxHeightFraction = 0.9f) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "✏️ Редактирование",
                        color = Design.textPrimary,
                        fontSize = Design.textBodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (aiBusy) "…" else "✨",
                        color = if (aiBusy) Design.textSecondary else accent,
                        fontSize = Design.textBodyLarge,
                        modifier =
                            Modifier
                                .clickable(enabled = !aiBusy) {
                                    // Ключ живёт в Android Keystore; открытая копия в базе
                                    // могла остаться от версий до 0.106 — стираем после переноса.
                                    val (key, keyMoved) =
                                        ApiKeyStore.takeOver(context, DeepSeek.KEY, store.getKv(DeepSeek.KEY))
                                    if (keyMoved) store.setKv(DeepSeek.KEY, "")
                                    if (key.isEmpty()) {
                                        Ui.toast(context, "Ключ DeepSeek — в настройках")
                                    } else if (editText.isBlank()) {
                                        Ui.toast(context, "Пустая заметка — нечего улучшать")
                                    } else {
                                        Haptics.tick(screenView)
                                        aiSource = editText
                                        aiReply = null
                                        aiError = null
                                        aiChanges = ""
                                        aiChangesCost = null
                                        aiChangesBusy = false
                                        aiOpen = true
                                        aiBusy = true
                                        editScope.launch {
                                            // Сеть — не в главном потоке: иначе «замирает» вся панель.
                                            val outcome =
                                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    runCatching { DeepSeek.clean(key, editText) }
                                                }
                                            aiBusy = false
                                            outcome.onSuccess { aiReply = it }
                                                .onFailure { aiError = it.message ?: "Не получилось" }
                                        }
                                    }
                                }.padding(6.dp),
                    )
                    Text(
                        text = "✕",
                        color = Design.textSecondary,
                        fontSize = Design.textBodyLarge,
                        modifier = Modifier.clickable { editNote = null }.padding(6.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))

                // #163: середина прокручивается, а нижний ряд кнопок закреплён. Раньше при длинной
                // заметке (и особенно при открытой клавиатуре) «Сохранить» уезжала за край экрана.
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                ) {
                Text("📝 Текст", color = Design.textSecondary.copy(alpha = 0.85f), fontSize = Design.textCaption)
                Spacer(Modifier.height(4.dp))
                // Поле тянется на всё свободное место: раньше оно было min 64 dp и текст не влезал.
                var textLines by remember { mutableStateOf(1) }
                // Потолок ниже: длинный текст листается вместе с разделом, а не двумя прокрутками сразу.
                val fieldHeight = (textLines * 26 + 34).dp.coerceIn(150.dp, 300.dp)
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(fieldHeight)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Design.glassRgb.copy(alpha = 0.55f))
                            .border(1.dp, Design.border, RoundedCornerShape(16.dp)),
                ) {
                    BasicTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        onTextLayout = { textLines = it.lineCount.coerceAtLeast(1) },
                        textStyle = TextStyle(color = Design.textPrimary, fontSize = Design.textBodyLarge, lineHeight = 26.sp),
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                    )
                }
                editContact?.let { c ->
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Design.glassRgb.copy(alpha = 0.45f))
                                .border(1.dp, Design.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    Haptics.tick(screenView)
                                    contactPickOpen = true
                                }.padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        ContactAvatar(c, 30.dp, accent)
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = c.name,
                                color = Design.textPrimary,
                                fontSize = Design.textSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            Text(text = c.number, color = Design.textSecondary, fontSize = Design.textMicro, maxLines = 1)
                        }
                        Text(
                            text = "✕",
                            color = Design.textSecondary,
                            fontSize = Design.textSmall,
                            modifier =
                                Modifier.clickable {
                                    Haptics.tick(screenView)
                                    droppedContact = editContact
                                    editContact = null
                                    editContactDropped = true
                                    Ui.toast(context, "Контакт откреплён — можно вернуть")
                                    Log.i(
                                        "GlasNotesDev",
                                        "контакт %s снят в редакторе заметки #%d".format(c.name, note.id),
                                    )
                                }.padding(8.dp),
                        )
                    }
                }
                // #189: снятие контакта видно и отменяется одним тапом.
                droppedContact?.let { gone ->
                    if (editContact == null) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Design.tint(0.08f))
                                    .border(1.dp, Design.border, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = "Контакт откреплён: " + gone.name,
                                color = Design.textSecondary,
                                fontSize = Design.textCaption,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            Text(
                                text = "Вернуть",
                                color = accent,
                                fontSize = Design.textCaption,
                                modifier =
                                    Modifier.clickable {
                                        Haptics.tick(screenView)
                                        editContact = gone
                                        editContactDropped = false
                                        droppedContact = null
                                    }.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (editContact == null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Design.glassRgb.copy(alpha = 0.35f))
                                .border(1.dp, Design.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    Haptics.tick(screenView)
                                    contactPickOpen = true
                                }.padding(horizontal = 10.dp, vertical = 9.dp),
                    ) {
                        Text("👤", fontSize = Design.textSmall)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Прикрепить контакт из книги",
                            color = Design.textSecondary,
                            fontSize = Design.textSmall,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Категории, дата и время — вторая зона с весом: обе делят экран, ничего не вылезает.
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            // Без weight: панель измеряется по содержимому, вес её распирал.
                            // #152: было 320 — при открытой дате блок времени уходил за край,
                            // и его чипы не показывались (владелец: «нет возможности изменить время»).
                            .heightIn(max = 380.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Design.glassRgb.copy(alpha = 0.35f))
                            .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                            .verticalScroll(settingsScroll)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                // #137: у категорий тоже есть очистка — и она тоже в заголовке, а не внизу.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("🏷 Категории", color = Design.textSecondary.copy(alpha = 0.85f), fontSize = Design.textCaption)
                    Spacer(Modifier.weight(1f))
                    if (editCats.isNotEmpty()) {
                        ClearIconTile {
                            Haptics.tick(screenView)
                            editCats = emptySet()
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    // Теги приложений не мешают в общем списке: они появляются, когда выбран
                    // «💻 Разработка» — заметка-баг уже разложена по проекту.
                    val devChosen = "dev" in editCats
                    Categories.names.forEach { pair ->
                        val id = pair.first
                        if (Categories.isProject(id) && !devChosen) return@forEach
                        val on = id in editCats
                        EditTile(
                            text = pair.second,
                            active = on,
                            bg = Categories.colors[id],
                            accent = accent,
                            onClick = {
                                Haptics.tick(screenView)
                                editCats = if (on) editCats - id else editCats + id
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                // 📅 Дата — сворачиваемый блок: заголовок показывает выбранное значение.
                EditSectionHeader(
                    title = "📅 Дата",
                    value = dateText(),
                    open = dateOpen,
                    modifier = Modifier.bringIntoViewRequester(dateRequester),
                    // #137: очистка — в заголовке раздела; сбрасывает и дату, и время.
                    onClear =
                        if (editDate == null && editTime == null) {
                            null
                        } else {
                            {
                                Haptics.tick(screenView)
                                editDate = null
                                editTime = null
                            }
                        },
                    onClick = {
                        Haptics.tick(screenView)
                        dateOpen = !dateOpen
                        // #152: разделы взаимоисключающие — открытая дата занимала всю зону,
                        // и до времени было не доскроллить.
                        if (dateOpen) timeOpen = false
                        if (dateOpen) editScope.launch { dateRequester.bringIntoView() }
                    },
                )
                if (dateOpen) {
                    // Выбранная дата подсвечивается — раньше чипы не показывали выбор.
                    val today = LocalDate.now()
                    // Быстрые даты: сегодня/завтра/послезавтра и вся неделя вперёд.
                    // «Выбрать» подсвечивается, только когда дата пришла из календаря.
                    val quickDates = (0..6).map { today.plusDays(it.toLong()) }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        EditTile("Сегодня", accent = accent, active = editDate == today) {
                            Haptics.tick(screenView)
                            editDate = today
                        }
                        EditTile("Завтра", accent = accent, active = editDate == today.plusDays(1)) {
                            Haptics.tick(screenView)
                            editDate = today.plusDays(1)
                        }
                        EditTile("Послезавтра", accent = accent, active = editDate == today.plusDays(2)) {
                            Haptics.tick(screenView)
                            editDate = today.plusDays(2)
                        }
                        // #139/#143: вся неделя одним сегментным переключателем Пн…Вс —
                        // тап ставит ближайший такой день, число под днём считает приложение.
                        WeekdayStrip(
                            accent = accent,
                            today = today,
                            selected = editDate,
                            onPick = {
                                Haptics.tick(screenView)
                                editDate = it
                            },
                        )
                        // «Выбрать» подсвечен, когда дата пришла из календаря, а не из быстрых чипов.
                        EditTile(
                            "📅 Выбрать",
                            accent = accent,
                            active = editDate != null && editDate !in quickDates,
                        ) {
                            Haptics.tick(screenView)
                            datePickerOpen = true
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                // ⏰ Время — как в боевом: шесть готовых времён из настроек + выбор + очистка.
                EditSectionHeader(
                    title = "⏰ Время",
                    value = timeText(),
                    open = timeOpen,
                    modifier = Modifier.bringIntoViewRequester(timeRequester),
                    onClear =
                        if (editTime == null) {
                            null
                        } else {
                            {
                                Haptics.tick(screenView)
                                editTime = null
                            }
                        },
                    onClick = {
                        Haptics.tick(screenView)
                        timeOpen = !timeOpen
                        if (timeOpen) dateOpen = false
                        if (timeOpen) editScope.launch { timeRequester.bringIntoView() }
                    },
                )
                if (timeOpen) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        DEFAULT_TIMES.forEach { (emoji, hour, minute) ->
                            EditTile(
                                "$emoji %02d:%02d".format(hour, minute),
                                accent = accent,
                                active = editTime == (hour to minute),
                            ) {
                                Haptics.tick(screenView)
                                editTime = hour to minute
                                if (editDate == null) editDate = LocalDate.now()
                            }
                        }
                        EditTile(
                            "🕐 Выбрать",
                            accent = accent,
                            active = editTime != null &&
                                DEFAULT_TIMES.none { it.second == editTime?.first && it.third == editTime?.second },
                        ) {
                            Haptics.tick(screenView)
                            timePickerOpen = true
                        }
                    }
                }
                }
                }

                Spacer(Modifier.height(10.dp))

                // #163: «Сохранить» вернулась вниз — крупная, с подписью, закреплена вне прокрутки.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // «Сохранить» — главное действие: акцентная, шире и с подписью, чтобы не искать.
                    Box(
                        modifier =
                            Modifier
                                .weight(2f)
                                .height(50.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Design.btnFill(accent))
                                .border(1.dp, Design.btnBorder(accent), RoundedCornerShape(16.dp))
                                .clickable {
                                    Haptics.tick(screenView)
                                    saveEdit()
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Сохранить",
                            color = Design.btnText(accent),
                            fontSize = Design.textBody,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(50.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Design.glassRgb.copy(alpha = 0.55f))
                                .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                                .clickable {
                                    Haptics.tick(screenView)
                                    editNote = null
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "Отмена", color = Design.textPrimary, fontSize = Design.textBody)
                    }
                }
        }

        // #117/#118: результат DeepSeek — рядом с редактором, с «Применить» и списком правок.
        if (aiOpen) {
            Dialog(onDismissRequest = { if (!aiBusy) aiOpen = false }) {
                GlassPanel(accent = accent, onDismiss = { if (!aiBusy) aiOpen = false }, maxHeightFraction = 0.85f) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "✨ Улучшенный текст",
                            color = Design.textPrimary,
                            fontSize = Design.textBodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "✕",
                            color = Design.textSecondary,
                            fontSize = Design.textBodyLarge,
                            modifier = Modifier.clickable(enabled = !aiBusy) { aiOpen = false }.padding(6.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 400.dp)
                                .verticalScroll(rememberScrollState()),
                    ) {
                        if (aiBusy) {
                            Text(
                                text = "Отправляю в DeepSeek…",
                                color = Design.textSecondary,
                                fontSize = Design.textBody,
                            )
                        } else if (aiError != null) {
                            Text(
                                text = aiError.orEmpty(),
                                color = Color(0xFFFF6B6B),
                                fontSize = Design.textBody,
                            )
                        } else {
                            val reply = aiReply
                            if (reply != null) {
                                Text("Было", color = Design.textSecondary.copy(alpha = 0.85f), fontSize = Design.textCaption)
                                Spacer(Modifier.height(4.dp))
                                Text(text = aiSource, color = Design.textPrimary.copy(alpha = 0.55f), fontSize = Design.textBody)
                                Spacer(Modifier.height(12.dp))
                                Text("Станет", color = Design.textSecondary.copy(alpha = 0.85f), fontSize = Design.textCaption)
                                Spacer(Modifier.height(4.dp))
                                Text(text = reply.text, color = Design.textPrimary, fontSize = Design.textBodyLarge, lineHeight = 24.sp)
                                // Стоимость показанного запроса: по usage из ответа, тариф flash.
                                reply.cost?.let { cost ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Запрос: $cost",
                                        color = Design.textSecondary.copy(alpha = 0.7f),
                                        fontSize = Design.textMicro,
                                    )
                                }
                                if (aiChanges.isNotBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = "Что изменено" + (aiChangesCost?.let { " · " + it.money } ?: ""),
                                        color = Design.textSecondary.copy(alpha = 0.85f),
                                        fontSize = Design.textCaption,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(text = aiChanges, color = Design.textSecondary, fontSize = Design.textSmall, lineHeight = 20.sp)
                                } else if (!aiBusy) {
                                    // Отдельный платный запрос: показываем только по просьбе.
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = if (aiChangesBusy) "Спрашиваю…" else "Что изменено?",
                                        color = if (aiChangesBusy) Design.textSecondary.copy(alpha = 0.6f) else accent,
                                        fontSize = Design.textSmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier =
                                            Modifier
                                                .clickable(enabled = !aiChangesBusy) {
                                                    Haptics.tick(screenView)
                                                    val askKey = ApiKeyStore.load(context, DeepSeek.KEY).orEmpty()
                                                    val after = reply.text
                                                    aiChangesBusy = true
                                                    editScope.launch {
                                                        val res =
                                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                                runCatching { DeepSeek.explain(askKey, aiSource, after) }
                                                            }
                                                        aiChangesBusy = false
                                                        val explained = res.getOrNull()
                                                        if (explained == null) {
                                                            aiChanges = res.exceptionOrNull()?.message ?: "Не получилось"
                                                        } else {
                                                            aiChanges = explained.text
                                                            aiChangesCost = explained.cost
                                                        }
                                                    }
                                                }.padding(vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Design.glassRgb.copy(alpha = 0.55f))
                                    .border(1.dp, Design.border, RoundedCornerShape(16.dp))
                                    .clickable { aiOpen = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = "Закрыть", color = Design.textPrimary, fontSize = Design.textBody)
                        }
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Design.btnFill(accent))
                                    .clickable {
                                        val reply = aiReply ?: return@clickable
                                        Haptics.confirm(screenView)
                                        editText = reply.text
                                        aiOpen = false
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = "Применить", color = Design.btnText(accent), fontSize = Design.textBody, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Системный календарь. DatePicker живёт в UTC, поэтому туда и обратно переводим явно.
        if (datePickerOpen) {
            val picker =
                rememberDatePickerState(
                    initialSelectedDateMillis =
                        (editDate ?: LocalDate.now())
                            .atStartOfDay(ZoneOffset.UTC)
                            .toInstant()
                            .toEpochMilli(),
                )
            DatePickerDialog(
                onDismissRequest = { datePickerOpen = false },
                confirmButton = {
                    Text(
                        text = "Готово",
                        color = accent,
                        fontSize = Design.textBody,
                        modifier =
                            Modifier.clickable {
                                picker.selectedDateMillis?.let { ms ->
                                    editDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                                }
                                datePickerOpen = false
                            }.padding(8.dp),
                    )
                },
                dismissButton = {
                    Text(
                        text = "Отмена",
                        color = Design.textSecondary,
                        fontSize = Design.textBody,
                        modifier = Modifier.clickable { datePickerOpen = false }.padding(8.dp),
                    )
                },
            ) {
                DatePicker(state = picker)
            }
        }

        // Системные часы.
        if (timePickerOpen) {
            val now = editTime
            val picker =
                rememberTimePickerState(
                    initialHour = now?.first ?: WhenInput.ALL_DAY_HOUR,
                    initialMinute = now?.second ?: 0,
                    is24Hour = true,
                )
            Dialog(onDismissRequest = { timePickerOpen = false }) {
                Column(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Design.glassRgb)
                            .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TimePicker(state = picker)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Отмена",
                            color = Design.textSecondary,
                            fontSize = Design.textBody,
                            modifier = Modifier.clickable { timePickerOpen = false }.padding(10.dp),
                        )
                        Text(
                            text = "Готово",
                            color = accent,
                            fontSize = Design.textBody,
                            fontWeight = FontWeight.SemiBold,
                            modifier =
                                Modifier.clickable {
                                    editTime = picker.hour to picker.minute
                                    if (editDate == null) editDate = LocalDate.now()
                                    timePickerOpen = false
                                }.padding(10.dp),
                        )
                    }
                }
            }
        }
    }


    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    // Карточки-строки идут во всю ширину экрана (как список записей в CallScribe),
                    // поэтому боковые поля живут внутри шапки и заголовков, а не у колонки.
                    .padding(top = Design.padTop),
        ) {
        HeaderCard(
            notes = notes,
            accent = accent,
            filtersOpen = filtersOpen,
            searchOpen = searchOpen,
            dateFilter = dateFilter,
            categoryFilter = categoryFilter,
            tab = tab,
            onToggleFilters = { filtersOpen = !filtersOpen },
            onToggleSearch = { searchOpen = !searchOpen },
            onOpenShopping = { shoppingOpen = true },
            onOpenSettings = { settingsOpen = true },
            onDateFilter = {
                dateFilter = if (dateFilter == it) null else it
                filtersOpen = false
            },
            onCategoryFilter = {
                categoryFilter = if (categoryFilter == it) null else it
                filtersOpen = false
            },
            onClearFilter = {
                dateFilter = null
                categoryFilter = null
            },
            onTab = { tab = it },
        )

        // M3: шапка не отделена линией — воздух держит отступ (как на Pixel в «Задачах»).
        if (Design.style == "material") {
            Spacer(Modifier.height(6.dp))
        }

        if (searchOpen) {
            SearchField(query = query, onQuery = { query = it })
        }

        Spacer(Modifier.height(if (Design.style == "material") 4.dp else 8.dp))

        if (shown.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 32.dp)) {
                Text(
                    text =
                        if (notes.isEmpty()) {
                            "Заметок пока нет — надиктуйте что-нибудь на экране записи."
                        } else {
                            "По этому отбору ничего нет."
                        },
                    color = Design.textSecondary.copy(alpha = 0.8f),
                    fontSize = Design.textBody,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                // Нижний отступ больше: под списком стоит кнопка микрофона.
                contentPadding = PaddingValues(bottom = 96.dp),
                // Вариант 3: строки во всю ширину с зазором 4 dp цветом фона — граница читается
                // на любом экране, без зебры и без линий.
                verticalArrangement =
                    Arrangement.spacedBy(if (Design.style == "material") 4.dp else 8.dp),
            ) {
                // Раздел «Разработка» — не отдельная вкладка, а последний блок списка «Активные»
                // (просьба владельца 12.11.2026): все заметки категории dev собраны в нём,
                // из обычных разделов по датам они исключены, чтобы не дублироваться.
                val bySection =
                    if (tab == "active") {
                        val dev = shown.filter { NoteFilters.DEVELOPMENT in it.categoryIds }
                        val rest = shown.filter { NoteFilters.DEVELOPMENT !in it.categoryIds }
                        rest.groupBy { NoteFilters.bucket(it) } +
                            (if (dev.isEmpty()) emptyMap() else mapOf(NoteFilters.DEVELOPMENT to dev))
                    } else {
                        shown.groupBy { NoteFilters.bucket(it) }
                    }
                val sectionOrder =
                    if (tab == "active") NoteFilters.sectionOrder + NoteFilters.DEVELOPMENT else NoteFilters.sectionOrder
                sectionOrder.forEach { section ->
                    val group = bySection[section] ?: return@forEach
                    if (group.isEmpty()) return@forEach
                    item(key = "section-" + section) {
                        Text(
                            text =
                                if (section == NoteFilters.DEVELOPMENT) {
                                    "Разработка · " + group.size
                                } else {
                                    NoteFilters.sectionName(section)
                                },
                            color = Design.textSecondary.copy(alpha = 0.85f),
                            fontSize = Design.textSmall,
                            modifier =
                                Modifier.padding(
                                    start = Design.padSide,
                                    end = Design.padSide,
                                    top = 10.dp,
                                    bottom = 2.dp,
                                ),
                        )
                    }
                    items(group, key = { it.id }) { note ->
                    NoteCard(
                        note = note,
                        accent = accent,
                        onToggle = {
                            store.setStatus(note.id, if (note.done) "active" else "done")
                            if (!note.done) Reminders.cancel(context, note.id)
                            revision++
                            Ui.toast(context, if (note.done) "Снова активна" else "Отмечено выполненной")
                        },
                        onCategory = { category ->
                            store.setCategory(note.id, category)
                            revision++
                        },
                        onOpen = { sheetNote = note },
                        onEdit = { openEditor(note) },
                        // Зона свайпа настраивается в настройках: край ловится по доле ширины карточки.
                        swipeEdgePct =
                            AppSettings.num(
                                store,
                                AppSettings.SWIPE_EDGE_PCT,
                                AppSettings.DEFAULT_SWIPE_EDGE_PCT.toFloat(),
                                5f..60f,
                            ),
                        holdDoneSec =
                            AppSettings.num(store, AppSettings.HOLD_DONE_SEC, AppSettings.DEFAULT_HOLD_DONE_SEC.toFloat(), 0f..10f),
                        holdDeleteSec =
                            AppSettings.num(store, AppSettings.HOLD_DELETE_SEC, AppSettings.DEFAULT_HOLD_DELETE_SEC.toFloat(), 0f..10f),
                        onDelete = {
                            // Предохранитель — удержание пальца на карточке (holdDeleteSec),
                            // отдельного таймера отмены после удаления нет.
                            store.remove(note.id)
                            Reminders.cancel(context, note.id)
                            revision++
                            Ui.toast(context, "Заметка удалена")
                            Log.i("GlasNotesDev", "удаление #%d".format(note.id))
                        },
                    )
                    }
                }
            }
        }
        }

        // Кнопка записи: по ней открывается окно записи. Положение — из настроек.
        val fabPos = store.getKv("fabPos") ?: "right"
        val fabSize = store.getKv("fabSize")?.toFloatOrNull() ?: 83f
        RecordButton(
            accent = accent,
            onClick = onRecord,
            sizeDp = fabSize,
            modifier =
                Modifier
                    .align(
                        when (fabPos) {
                            "left" -> Alignment.BottomStart
                            "center" -> Alignment.BottomCenter
                            else -> Alignment.BottomEnd
                        },
                    ).padding(start = Design.padSide, end = Design.padSide, bottom = 20.dp),
        )

        // Страховка: лист закрылся любым путём — голос замолкает.
        LaunchedEffect(sheetNote, speaker.speaking) {
            if (sheetNote == null && speaker.speaking) speaker.stop()
        }

        // Лист просмотра — карточка поверх списка, как noteSheet боевого приложения.
        sheetNote?.let { note ->
            NoteSheet(
                note = note,
                accent = accent,
                speaking = speaker.speaking,
                onSpeak = {
                    if (speaker.speaking) {
                        speaker.stop()
                    } else {
                        speaker.speak(speakableText(note.text, WhenInput.display(note.datetime, note.allDay)))
                    }
                },
                holdDeleteSec =
                    AppSettings.num(store, AppSettings.HOLD_DELETE_SEC, AppSettings.DEFAULT_HOLD_DELETE_SEC.toFloat(), 0f..10f),
                // Закрытие листа гасит озвучку: раньше TTS продолжал читать после закрытия,
                // и остановить его было нечем (жалоба владельца, #82).
                onClose = {
                    speaker.stop()
                    sheetNote = null
                },
                onEdit = {
                    speaker.stop()
                    sheetNote = null
                    openEditor(note)
                },
                onDelete = {
                    speaker.stop()
                    Haptics.triple(screenView)
                    Reminders.cancel(context, note.id)
                    store.remove(note.id)
                    revision++
                    sheetNote = null
                    Ui.toast(context, "Заметка удалена")
                    Log.i("GlasNotesDev", "заметка #%d удалена из листа просмотра".format(note.id))
                },
            )
        }


        if (contactPickOpen) {
            ContactPickOverlay(
                accent = accent,
                onPick = { picked ->
                    editContact = picked
                    editContactDropped = false
                    contactPickOpen = false
                    Log.i("GlasNotesDev", "контакт выбран из книги: %s · %s".format(picked.name, picked.number))
                },
                onClose = { contactPickOpen = false },
            )
        }
    }
}

/**
 * #84: своя книга контактов — список с поиском по имени, фамилии и номеру.
 * Системный ACTION_PICK показывал диалог «чем открыть» при каждом выборе, поэтому выбор свой.
 */
@Composable
private fun ContactPickOverlay(
    accent: Color,
    onPick: (NoteContact) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    var query by remember { mutableStateOf("") }
    // Книгу читаем один раз при открытии: 390 контактов, перечитывать на каждый символ незачем.
    val people = remember { Contacts.people(context) }
    val shown =
        remember(people, query) {
            val q = Contacts.normalizeText(query.trim())
            val list =
                if (q.isEmpty()) {
                    people
                } else {
                    people.filter {
                        Contacts.normalizeText(it.name).contains(q) || it.number.replace(" ", "").contains(q)
                    }
                }
            list.sortedBy { it.name }.take(80)
        }
    // #142: пикер рисуется отдельным окном. Раньше это был обычный Box в главном окне, а редактор —
    // Dialog (GlassPanel), поэтому из редактора список контактов оказывался ПОД панелью заметки.
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable { onClose() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Design.glassRgb.copy(alpha = 0.98f))
                    .border(1.dp, Design.border, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .clickable { }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Контакты", color = Design.textPrimary, fontSize = Design.textBodyLarge, modifier = Modifier.weight(1f))
                Text(
                    text = "Х",
                    color = Design.textSecondary,
                    fontSize = Design.textBody,
                    modifier =
                        Modifier.clickable {
                            Haptics.tick(view)
                            onClose()
                        }.padding(6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = Design.textPrimary, fontSize = Design.textBody),
                decorationBox = { inner ->
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Design.glassRgb.copy(alpha = 0.5f))
                                .border(1.dp, Design.border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Поиск по имени или номеру",
                                color = Design.textSecondary.copy(alpha = 0.7f),
                                fontSize = Design.textSmall,
                            )
                        }
                        inner()
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            if (people.isEmpty()) {
                Text(
                    text = "Нет доступа к контактам — разрешите его в настройках",
                    color = Design.textSecondary,
                    fontSize = Design.textSmall,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown) { person ->
                        val contact = NoteContact(person.id, person.name, person.number)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        Haptics.tick(view)
                                        onPick(contact)
                                    }.padding(horizontal = 6.dp, vertical = 6.dp),
                        ) {
                            ContactAvatar(contact, 34.dp, accent)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(person.name, color = Design.textPrimary, fontSize = Design.textBody, maxLines = 1)
                                Text(person.number, color = Design.textSecondary, fontSize = Design.textMicro, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Кнопка записи — как в боевом приложении (`.fab-btn`): стеклянный круг 54 px, иконка 24 px,
 * граница rgba(255,255,255,0.10) и тень 0 8px 32px rgba(0,0,0,0.3) + кольцо 4 px.
 * Положение задаётся настройкой «Кнопка записи»: слева, по центру или справа.
 */
@Composable
private fun RecordButton(
    accent: Color,
    onClick: () -> Unit,
    sizeDp: Float = 83f,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val material = Design.style == "material"
    val scheme = Design.m3()
    Box(
        modifier =
            modifier
                // Размер — из настроек (40…130 dp), по умолчанию 83.
                .size(sizeDp.dp)
                .then(
                    Modifier
                        .androidxShadow()
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(
                            if (material) {
                                // M3: FAB на primaryContainer, плоский, без обводки.
                                scheme?.primaryContainer ?: Design.accentDefault
                            } else {
                                Design.glassRgb.copy(alpha = 0.55f)
                            },
                        ).then(
                            if (material) Modifier else Modifier.border(1.dp, Design.border, CircleShape),
                        ).clickable {
                            Haptics.longPress(view)
                            onClick()
                        },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_mic),
            contentDescription = "Записать",
            colorFilter =
                androidx.compose.ui.graphics.ColorFilter.tint(
                    if (material) scheme?.onPrimaryContainer ?: Design.textPrimary else Design.textPrimary,
                ),
            modifier = Modifier.size((sizeDp * 0.48f).dp),
        )
    }
}

/** Тень кнопки: отдельная функция, чтобы не возиться с импортами в этом файле. */
private fun Modifier.androidxShadow(): Modifier =
    shadow(
        elevation = 10.dp,
        shape = androidx.compose.foundation.shape.CircleShape,
        ambientColor = Color.Black,
        spotColor = Color.Black,
    )

/**
 * Карточка заголовка — числа сняты с боевого `.header` (index.html), а не на глаз:
 * стекло 0.75 плотности, рамка 1px surface-border, радиус 22, поля 0.15rem/0.6rem,
 * логотип 28 с эмодзи 15 и кольцом 2.5, название 1.6rem/700/-0.3, кнопки 28 с иконками 16,
 * вкладки — нижняя полоса карточки заподлицо с её краями.
 * FlowRow (облако чипов) в Compose пока экспериментальный — отсюда OptIn.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderCard(
    notes: List<NoteRow>,
    accent: Color,
    filtersOpen: Boolean,
    searchOpen: Boolean,
    dateFilter: String?,
    categoryFilter: String?,
    tab: String,
    onToggleFilters: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenShopping: () -> Unit,
    onOpenSettings: () -> Unit,
    onDateFilter: (String) -> Unit,
    onCategoryFilter: (String) -> Unit,
    onClearFilter: () -> Unit,
    onTab: (String) -> Unit,
) {
    val active = notes.count { !it.done }
    val done = notes.count { it.done }
    val context = LocalContext.current
    // Material: отбор живёт внутри поиска, «Выполнено» — иконка в ряду кнопок.
    val m3head = Design.style == "material"
    // Надпись применённого отбора: бейджем в строке заголовка, ✕ сбрасывает.
    val filterLabel: String? =
        when {
            dateFilter != null && categoryFilter != null ->
                NoteFilters.sectionName(dateFilter) + " · " + Categories.title(categoryFilter)
            dateFilter != null -> NoteFilters.sectionName(dateFilter)
            categoryFilter != null -> "🏷 " + Categories.title(categoryFilter)
            else -> null
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Design.padSide)
                .then(
                    // Material: шапка не карточка, а плоская панель на фоне — крупный заголовок
                    // и линия во всю ширину под ней (стеклянная плашка тут читалась как чужая).
                    if (Design.style == "material") {
                        Modifier
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Design.groupSurface)
                            .border(1.dp, Design.border, RoundedCornerShape(22.dp))
                    },
                ),
    ) {
        // .header-main: поля 0.6rem по бокам, 8px сверху, зазор 7px между элементами.
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 9.6.dp, end = 9.6.dp, top = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (Design.style == "material") {
                // .header-main в Material: заголовок строчными 26 sp + счётчик подписью.
                // Строка шапки: «Заметки (6)» — счётчик текущей вкладки в скобках, справа кнопки.
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Заметки (" + (if (tab == "done") done else active) + ")",
                        color = Design.textPrimary,
                        fontSize = Design.textDisplay,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (filterLabel != null) {
                        FilterBadge(filterLabel, accent, onClearFilter)
                    }
                }
            } else {
                LogoBadge(done = done, total = notes.size, accent = accent)
                // .title: 1.6rem, 700, межбуквенный -0.3; внутри — счётчик .badge (зазор 10).
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Design.selectedFill(accent))
                                .padding(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = active.toString(),
                            color = Design.selectedText(accent).copy(alpha = 0.82f),
                            fontSize = Design.textMicro,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (filterLabel != null) {
                        FilterBadge(filterLabel, accent, onClearFilter)
                    }
                }
            }
            // Порядок кнопок боевого: фильтр → поиск → настройки. В Material отбор живёт внутри
            // поиска (одна лупа вместо двух кнопок), а «Выполнено» — иконка в этом же ряду.
            val m3head = Design.style == "material"
            if (!m3head) HeaderButton(R.drawable.ic_filter, filtersOpen || filterLabel != null, onToggleFilters)
            if (m3head) {
                DoneToggle(done = done, selected = tab == "done") {
                    val next = if (tab == "done") "active" else "done"
                    onTab(next)
                    Ui.toast(
                        context,
                        if (next == "done") "Показаны выполненные · $done" else "Показаны активные · $active",
                    )
                }
            }
            HeaderButton(R.drawable.ic_search, searchOpen, onToggleSearch)
            HeaderButton(R.drawable.ic_basket, false, onOpenShopping)
            HeaderButton(R.drawable.ic_settings, false, onOpenSettings)
        }

        // Чипы отбора появляются только при открытом отборе — как вторая строка шапки.
        // В Material они раскрываются вместе с поиском: «искать» и «отобрать» — одна панель.
        if (filtersOpen || (m3head && searchOpen)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(start = 9.6.dp, end = 9.6.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((id, name) in NoteFilters.dateOptions) {
                    FilterChip(name, id == dateFilter, accent) { onDateFilter(id) }
                }
                for ((id, name) in Categories.names) {
                    // «Важное» — это отдельный отбор «🔥 Важные»; второй чип с тем же смыслом
                    // сбивал с толку (владелец: «зачем в важных два чипа Важные?»).
                    if (id == "important") continue
                    FilterChip("🏷 $name", id == categoryFilter, accent) { onCategoryFilter(id) }
                }
            }
        }

        // M3: сегментированная кнопка в капсуле — контейнер surfaceContainer, выбранный сегмент
        // secondaryContainer. Стеклянный вид оставлен как был.
        val m3tabs = Design.style == "material"
        if (!m3tabs) {
            Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = if (m3tabs) 6.dp else 6.dp)
                    .then(
                        if (m3tabs) {
                            Modifier
                                .padding(horizontal = 2.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Design.groupSurface)
                                .padding(3.dp)
                        } else {
                            Modifier.background(Design.glassRgb.copy(alpha = 0.55f))
                        },
                    ),
            horizontalArrangement = Arrangement.spacedBy(if (m3tabs) 3.dp else 1.dp),
        ) {
            TabButton("Активные", active, tab == "active", accent, Modifier.weight(1f)) { onTab("active") }
            TabButton("Выполнено", done, tab == "done", accent, Modifier.weight(1f), doneTab = true) {
                onTab("done")
            }
            }
        }
    }
}

/**
 * .app-logo: круг 28, стекло 0.06, рамка 1px, эмодзи 🎙️ 15 и кольцо прогресса (stroke 2.5).
 * Кольцо показывает долю выполненных дел — как в боевом приложении (updateLogoRing).
 */
@Composable
private fun LogoBadge(
    done: Int,
    total: Int,
    accent: Color,
) {
    val fraction = if (total == 0) 0f else done.toFloat() / total
    Box(
        modifier =
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(50))
                .background(Design.tint(0.06f))
                .border(1.dp, Design.border, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "🎙️", fontSize = Design.textBody)
        Canvas(modifier = Modifier.size(28.dp)) {
            val stroke = 2.5.dp.toPx()
            val radius = (size.minDimension - stroke) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = Design.textSecondary.copy(alpha = 0.25f),
                radius = radius,
                center = center,
                style = Stroke(width = stroke),
            )
            if (fraction > 0f) {
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * fraction,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** .header-btn: круг 28, стекло 0.06 (выбранный — 0.16), рамка 1px, иконка SVG 16. */
@Composable
private fun HeaderButton(
    icon: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val material = Design.style == "material"
    Box(
        modifier =
            Modifier
                .size(if (material) 44.dp else 28.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    if (material) {
                        // M3: иконка-действие без плашки; выбранная — тональный контейнер.
                        if (selected) Design.selectedFill(Design.accentDefault) else Color.Transparent
                    } else {
                        Design.tint(if (selected) 0.16f else 0.06f)
                    },
                ).then(
                    if (material) Modifier else Modifier.border(1.dp, Design.border, RoundedCornerShape(50)),
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.textPrimary.copy(alpha = 0.9f)),
            modifier = Modifier.size(if (material) 20.dp else 16.dp),
        )
    }
}

/** Переключатель «выполненные» в ряду иконок: галочка + счётчик, чтобы смысл был понятен без подписи. */
@Composable
private fun DoneToggle(
    done: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val material = Design.style == "material"
    val m3 = Design.m3()
    Box(
        modifier =
            Modifier
                .size(if (material) 44.dp else 28.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    if (material) {
                        if (selected) m3?.secondaryContainer ?: Design.selectedFill(Design.accentDefault) else Color.Transparent
                    } else {
                        Design.tint(if (selected) 0.16f else 0.06f)
                    },
                ).then(
                    if (material) Modifier else Modifier.border(1.dp, Design.border, RoundedCornerShape(50)),
                ).clickable {
                    Haptics.tick(view)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_check),
            contentDescription = "Выполненные",
            colorFilter =
                androidx.compose.ui.graphics.ColorFilter.tint(
                    if (selected) m3?.onSecondaryContainer ?: Design.textPrimary else Design.textPrimary.copy(alpha = 0.9f),
                ),
            modifier = Modifier.size(if (material) 20.dp else 16.dp),
        )
        if (done > 0) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-2).dp, y = 2.dp)
                        .size(16.dp)
                        .clip(RoundedCornerShape(50))
                        .background(m3?.primary ?: Design.accentDefault),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (done > 99) "99" else done.toString(),
                    color = m3?.onPrimary ?: Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Бейдж применённого отбора: показывает, что именно отфильтровано; тап — сброс. */
@Composable
private fun FilterBadge(
    label: String,
    accent: Color,
    onClear: () -> Unit,
) {
    val view = LocalView.current
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Design.selectedFill(accent))
                .clickable {
                    Haptics.tick(view)
                    onClear()
                }.padding(start = 7.dp, end = 6.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f, fill = false),
            color = Design.selectedText(accent),
            fontSize = Design.textMicro,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "✕",
            color = Design.chipText.copy(alpha = 0.85f),
            fontSize = Design.textMicro,
        )
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    Text(
        text = label,
        color = if (selected) Design.selectedText(accent) else Design.textSecondary.copy(alpha = 0.8f),
        fontSize = Design.textCaption,
        modifier =
            Modifier
                .clip(RoundedCornerShape(Design.chipRadius))
                .background(if (selected) Design.selectedFill(accent) else Design.glassRgb.copy(alpha = 0.5f))
                .clickable {
                    Haptics.tick(view)
                    onClick()
                }.padding(horizontal = 9.dp, vertical = 5.dp),
    )
}

@Composable
private fun TabButton(
    title: String,
    count: Int,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    doneTab: Boolean = false,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    // Стекло: .tab — padding 11x4, активная сплошным акцентом, «Выполнено» — зелёным.
    // M3: сегмент капсулы, активный — secondaryContainer, остальные прозрачные.
    val material = Design.style == "material"
    val scheme = Design.m3()
    Row(
        modifier =
            modifier
                .clip(if (material) RoundedCornerShape(50) else RoundedCornerShape(0.dp))
                .background(
                    when {
                        !selected -> Color.Transparent
                        material -> scheme?.secondaryContainer ?: Color(0xFF2E7CF6)
                        doneTab -> Color(0xFF1F8F4D)
                        else -> Color(0xFF2E7CF6)
                    },
                )
                .clickable {
                    Haptics.tick(view)
                    onClick()
                }.padding(horizontal = 4.dp, vertical = if (material) 11.dp else 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color =
                if (material) {
                    if (selected) scheme?.onSecondaryContainer ?: Design.textPrimary else Design.textSecondary
                } else {
                    Design.textPrimary
                },
            fontSize = if (material) 14.sp else 12.16.sp,
            fontWeight = if (material) FontWeight.Medium else FontWeight.SemiBold,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = count.toString(),
            color =
                if (material) {
                    if (selected) {
                        (scheme?.onSecondaryContainer ?: Design.textPrimary).copy(alpha = 0.75f)
                    } else {
                        Design.textSecondary.copy(alpha = 0.8f)
                    }
                } else {
                    Design.textPrimary.copy(alpha = if (selected) 0.85f else 0.6f)
                },
            fontSize = Design.textMicro,
            fontWeight = FontWeight.Normal,
        )
    }
}

/** Поиск — надпись-подсказка как в боевом приложении. */
@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = Design.padSide, end = Design.padSide, top = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Design.groupSurface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = null,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.textSecondary.copy(alpha = 0.9f)),
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = "Поиск по напоминаниям...",
                    color = Design.textSecondary.copy(alpha = 0.6f),
                    fontSize = Design.textBody,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = Design.textPrimary, fontSize = Design.textBody),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Image(
                painter = painterResource(R.drawable.ic_close),
                contentDescription = "Очистить",
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.textSecondary.copy(alpha = 0.8f)),
                modifier =
                    Modifier
                        .size(15.dp)
                        .clickable { onQuery("") }
                        .padding(start = 6.dp),
            )
        }
    }
}

/**
 * Карточка заметки — «парящее стекло»: градиент плотности (верхняя грань светлее),
 * светлая кромка в рамке, тень под карточкой и оттенок категории ПОВЕРХ стекла.
 * Раньше цветная карточка была просто заливкой 0.22 без стекла — текст терялся.
 *
 * Свайп: вправо — галочка «выполнено», влево — урна «удалить». Значки лежат под карточкой
 * и проявляются по мере сдвига; отпустили — пружина возвращает карточку.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(
    note: NoteRow,
    accent: Color,
    onToggle: () -> Unit,
    onCategory: (String) -> Unit,
    onEdit: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    holdDoneSec: Float = 2f,
    holdDeleteSec: Float = 3f,
    swipeEdgePct: Float = AppSettings.DEFAULT_SWIPE_EDGE_PCT.toFloat(),
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var menuOpen by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    // Свайп с УДЕРЖАНИЕМ. Держим палец за порогом: кольцо вокруг значка заполняется.
    // Отпустили раньше времени — карточка возвращается, ничего не происходит.
    // Додержали — тройная вибрация и действие: вправо «выполнено», влево «удалить».
    // Время удержания у выполнения и удаления своё (настройки), иначе удалить можно случайно.
    var holdDir by remember { mutableIntStateOf(0) } // 1 — вправо, -1 — влево, 0 — нет
    var holdTick by remember { mutableIntStateOf(0) } // перезапуск отсчёта
    val holdRing = remember { Animatable(0f) }
    val density = LocalDensity.current
    // Порог срабатывания и предел хода. Порог 60 dp владелец назвал слишком близким к краю:
    // действие начиналось от лёгкого движения. 96 dp — примерно ширина подушечки пальца.
    val swipeThreshold = with(density) { 96.dp.toPx() }
    val swipeMax = with(density) { 120.dp.toPx() }
    val view = LocalView.current
    var wasAtEdge by remember { mutableStateOf(false) }
    // #208: свайп ловим только у краёв карточки — центр отдан прокрутке и тапу.
    var edgeSwipe by remember { mutableStateOf(false) }

    // Пальцем тянем мгновенно (snap), после отпускания — пружина назад.
    val offsetX by animateFloatAsState(
        targetValue = dragX,
        animationSpec = if (dragging) snap() else spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "cardOffset",
    )

    // Отсчёт удержания: пока палец за порогом, кольцо заполняется за holdDoneSec / holdDeleteSec.
    LaunchedEffect(holdDir, holdTick) {
        val dir = holdDir
        if (dir == 0) {
            holdRing.snapTo(0f)
            return@LaunchedEffect
        }
        val need = if (dir > 0) holdDoneSec else holdDeleteSec
        if (need <= 0f) {
            holdRing.snapTo(1f)
        } else {
            holdRing.snapTo(0f)
            holdRing.animateTo(1f, tween(durationMillis = (need * 1000).toInt(), easing = LinearEasing))
        }
        if (holdDir == dir) {
            holdDir = 0
            holdTick++
            Haptics.triple(view)
            if (dir > 0) onToggle() else onDelete()
        }
    }

    val categoryColor = note.categoryIds.firstOrNull()?.let { Categories.colors[it] }
    // M3 Expressive: карточка с отступами 12 dp и скруглением 24 dp, как карточки Pixel.
    val material = Design.style == "material"
    val shape = RoundedCornerShape(if (material) Design.cardRadius() else Design.cardRadius())

    // Фон карточки: в стекле — градиент «парящего» стекла, в Material — поверхность M3.

    val progressRight = (offsetX / swipeThreshold).coerceIn(0f, 1f)
    val progressLeft = (-offsetX / swipeThreshold).coerceIn(0f, 1f)

    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = if (material) 12.dp else 0.dp)) {
        // Подсказка «выполнено» под карточкой — слева.
        Box(
            modifier = Modifier.matchParentSize().padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (progressRight > 0.02f) {
                // Значок растёт вместе со сдвигом: 26 dp в начале → 40 dp на пороге.
                Box(
                    modifier =
                        Modifier
                            .size((20f + 44f * progressRight).dp)
                            .offset(x = (-6f * progressRight).dp)
                            .clip(CircleShape)
                            .background(Design.done.copy(alpha = 0.18f + 0.22f * progressRight)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = "Выполнено",
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.done.copy(alpha = 0.45f + 0.55f * progressRight)),
                        modifier = Modifier.size((10f + 26f * progressRight).dp),
                    )
                    // Кольцо удержания: заполнится — заметка отметится выполненной.
                    if (holdRing.value > 0f) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stroke = 3.dp.toPx()
                            drawArc(
                                color = Design.done,
                                startAngle = -90f,
                                sweepAngle = 360f * holdRing.value,
                                useCenter = false,
                                topLeft = Offset(stroke / 2f, stroke / 2f),
                                size = Size(size.width - stroke, size.height - stroke),
                                style =
                                    androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = stroke,
                                        cap = StrokeCap.Round,
                                    ),
                            )
                        }
                    }
                }
            }
        }
        // Подсказка «удалить» под карточкой — справа.
        Box(
            modifier = Modifier.matchParentSize().padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (progressLeft > 0.02f) {
                val ringSize = (20f + 44f * progressLeft).dp
                Box(
                    modifier =
                        Modifier
                            .size(ringSize)
                            .offset(x = (6f * progressLeft).dp)
                            .clip(CircleShape)
                            .background(Design.stopRed.copy(alpha = 0.18f + 0.22f * progressLeft)),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_trash),
                        contentDescription = "Удалить",
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Design.stopRed.copy(alpha = 0.5f + 0.5f * progressLeft)),
                        modifier = Modifier.size((10f + 26f * progressLeft).dp),
                    )
                    // Кольцо удержания вокруг урны: заполнится — тройная вибрация и удаление.
                    if (holdRing.value > 0f) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stroke = 3.dp.toPx()
                            drawArc(
                                color = Design.stopRed,
                                startAngle = -90f,
                                sweepAngle = 360f * holdRing.value,
                                useCenter = false,
                                topLeft = Offset(stroke / 2f, stroke / 2f),
                                size = Size(size.width - stroke, size.height - stroke),
                                style =
                                    androidx.compose.ui.graphics.drawscope.Stroke(
                                        width = stroke,
                                        cap = StrokeCap.Round,
                                    ),
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(offsetX.roundToInt(), 0) }
                    .shadow(
                        // В Material карточки Pixel лежат почти без тени: тень даёт сама поверхность.
                        elevation = if (Design.style == "material") 0.dp else if (Design.light) 6.dp else 12.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.40f),
                        spotColor = Color.Black.copy(alpha = 0.50f),
                    ).clip(shape)
                    .background(Design.cardBrush()).then(
                        if (categoryColor != null && !material) {
                            // «Разработка» — синий #4D6BFE: при 0.14/0.18 на стекле он почти не
                            // читается (в отличие от красного «Важного»), поэтому у dev плотнее.
                            val catAlpha =
                                if (note.categoryIds.firstOrNull() == "dev") {
                                    if (Design.light) 0.26f else 0.30f
                                } else {
                                    if (Design.light) 0.14f else 0.18f
                                }
                            Modifier.background(categoryColor.copy(alpha = catAlpha))
                        } else if (categoryColor != null) {
                            // M3: карточка остаётся поверхностью схемы, категорию держит
                            // цветная полоска у левого края — как метки дня в Pixel Calendar.
                            Modifier.drawBehind {
                                val w = 4.dp.toPx()
                                val inset = 12.dp.toPx()
                                drawRoundRect(
                                    color = categoryColor,
                                    topLeft = Offset(0f, inset),
                                    size = Size(w, size.height - inset * 2f),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
                                )
                            }
                        } else {
                            Modifier
                        },
                    ).then(
                        if (Design.style == "material") {
                            Modifier
                        } else {
                            Modifier.border(
                                1.dp,
                                Brush.verticalGradient(listOf(Design.highlight, Design.border)),
                                shape,
                            )
                        },
                    ).pointerInput(note.id, swipeEdgePct) {
                        detectHorizontalDragGestures(
                            onDragStart = { start ->
                                // Свайп: доля ширины карточки от каждого края (по умолчанию 30 %, не
                                // меньше 96 dp). Владелец подбирает долю ползунком в настройках:
                                // 28 dp ловилось только у самой рамки, 30 % — тоже «узко».
                                val edge = maxOf(size.width * (swipeEdgePct / 100f), 96.dp.toPx())
                                edgeSwipe = start.x <= edge || start.x >= size.width - edge
                                if (!edgeSwipe) return@detectHorizontalDragGestures
                                dragging = true
                                Haptics.tick(view)
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (!edgeSwipe) return@detectHorizontalDragGestures
                                change.consume()
                                // За порогом карточка почти не идёт: палец «упирается», идёт отсчёт.
                                // Дальше предела карточка не уезжает: значок и так открыт целиком.
                                dragX = (dragX + dragAmount).coerceIn(-swipeMax, swipeMax)
                                val atEdge = abs(dragX) > swipeThreshold
                                if (atEdge != wasAtEdge) {
                                    wasAtEdge = atEdge
                                    Haptics.threshold(view, atEdge)
                                }
                                val dirNow =
                                    when {
                                        dragX > swipeThreshold -> 1
                                        dragX < -swipeThreshold -> -1
                                        else -> 0
                                    }
                                if (dirNow != holdDir) {
                                    holdDir = dirNow
                                    holdTick++
                                }
                            },
                            onDragEnd = {
                                // Отпустили раньше конца отсчёта — просто возвращаем карточку.
                                if (!edgeSwipe) return@detectHorizontalDragGestures
                                dragging = false
                                dragX = 0f
                                wasAtEdge = false
                                if (holdDir != 0) {
                                    holdDir = 0
                                    holdTick++
                                }
                            },
                            onDragCancel = {
                                dragging = false
                                dragX = 0f
                                wasAtEdge = false
                                if (holdDir != 0) {
                                    holdDir = 0
                                    holdTick++
                                }
                            },
                        )
                    }.combinedClickable(
                        onClick = {
                            Haptics.tick(view)
                            // Как в боевом приложении: нажатие открывает лист заметки.
                            // Тап — просмотр (как noteSheet боевого); редактор — из меню.
                            onOpen()
                        },
                        onLongClick = {
                            Haptics.longPress(view)
                            menuOpen = true
                        },
                    ).padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Копировать текст", fontSize = Design.textBody) },
                    onClick = {
                        Haptics.longPress(view)
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(note.text))
                        Ui.toast(context, "Текст скопирован")
                        menuOpen = false
                    },
                )
                MenuDivider()
                Text(
                    text = "Категория",
                    color = Design.textSecondary.copy(alpha = 0.7f),
                    fontSize = Design.textCaption,
                    modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp),
                )
                val devHere = "dev" in note.categoryIds
                Categories.names.forEach { (id, name) ->
                    // Теги приложений — только там, где уже выбрана «Разработка».
                    if (Categories.isProject(id) && !devHere) return@forEach
                    DropdownMenuItem(
                        text = { Text(name, fontSize = Design.textBody) },
                        onClick = {
                            Haptics.tick(view)
                            onCategory(id)
                            menuOpen = false
                        },
                    )
                }
                MenuDivider()
                DropdownMenuItem(
                    text = { Text(if (note.status == "done") "Вернуть в активные" else "Отметить выполненным", fontSize = Design.textBody) },
                    onClick = {
                        Haptics.tick(view)
                        onToggle()
                        menuOpen = false
                    },
                )
                DropdownMenuItem(
                    text = { Text("Изменить текст", fontSize = Design.textBody) },
                    onClick = {
                        Haptics.tick(view)
                        onEdit()
                        menuOpen = false
                    },
                )
                MenuDivider()
                DropdownMenuItem(
                    text = { Text("Удалить заметку", fontSize = Design.textBody) },
                    onClick = {
                        Haptics.longPress(view)
                        onDelete()
                        menuOpen = false
                    },
                )
            }

            Text(
                text = note.text,
                color = Design.textPrimary.copy(alpha = if (note.done) 0.5f else 1f),
                fontSize = Design.textBody,
            )
            Spacer(Modifier.height(6.dp))
            // Бейджи карточки — как в боевом index.html (.result-datetime, .category-label,
            // .status-label, .important-chip): плашки, а не мелкий серый текст.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val whenLabel = whenText(note).ifBlank { note.time }
                if (whenLabel.isNotBlank()) {
                    Badge(
                        text = whenLabel,
                        fg = if (note.done) Design.done else Design.textSecondary,
                        bg = if (note.done) Design.done.copy(alpha = 0.14f) else Design.tint(0.10f),
                        bold = true,
                    )
                }
                note.categoryIds.forEach { id ->
                    // «🔥 важное» рисуется отдельной плотной плашкой ниже — иначе на карточке
                    // висели две плашки про важное («Важное» + «🔥 важное»).
                    if (id == "important" && !note.done) return@forEach
                    Badge(
                        text = Categories.title(id) ?: id,
                        fg = Design.chipText.copy(alpha = if (note.done) 0.75f else 0.95f),
                        bg = (Categories.colors[id] ?: Design.textSecondary).copy(alpha = 0.38f),
                        bold = true,
                    )
                }
                if (note.categoryIds.contains("important") && !note.done) {
                    // Вместо плашки «🔥 важное» — звезда: важность видно с первого взгляда,
                    // а широкая оранжевая плашка спорила с метками категорий.
                    Box(
                        modifier = Modifier.height(18.dp).padding(start = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        StarMark(color = Color(0xFFFFB020), side = 14.dp)
                    }
                }
                val status = statusLabel(note)
                Badge(
                    text = status,
                    fg = if (note.done) Design.done else Design.textSecondary.copy(alpha = 0.9f),
                    bg = Design.tint(0.07f),
                    // #138: тап по «просрочено» — сразу редактор, там дата и время для переноса.
                    onClick =
                        if (!note.done && status.contains("просрочено")) {
                            {
                                Haptics.tick(view)
                                onEdit()
                            }
                        } else {
                            null
                        },
                )
            }
            note.contact?.let { person ->
                // #84: прикреплённый контакт — кружок в правом нижнем углу карточки.
                // Тап открывает набор номера (звонок подтверждает сам человек).
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ContactAvatar(
                        contact = person,
                        size = 32.dp,
                        accent = categoryColor ?: accent,
                        onClick = {
                            Haptics.tick(view)
                            Contacts.dial(context, person.number)
                        },
                    )
                }
            }
        }
    }
}


/**
 * Подпись даты в карточке — как formatDateTimeDisplay в боевом приложении: «Сегодня», «Завтра»,
 * «Послезавтра», иначе «9 нояб.» (с годом, если год другой). У дела на весь день часа нет,
 * поэтому показываем только день; у дела с часом — день и время.
 */
private fun whenText(note: NoteRow): String {
    val at = note.datetime ?: return ""
    fun midnight(ms: Long): Long =
        java.util.Calendar.getInstance().apply {
            timeInMillis = ms
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    val days = ((midnight(at) - midnight(System.currentTimeMillis())) / 86400000L).toInt()
    val label =
        when (days) {
            0 -> "Сегодня"
            1 -> "Завтра"
            2 -> "Послезавтра"
            else -> {
                val sameYear =
                    java.util.Calendar.getInstance().apply { timeInMillis = at }.get(java.util.Calendar.YEAR) ==
                        java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
                val fmt = if (sameYear) "d MMM" else "d MMM yyyy"
                java.text.SimpleDateFormat(fmt, java.util.Locale("ru")).format(java.util.Date(at)).replace(".", "")
            }
        }
    if (note.allDay) return label
    return label + " " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(at))
}


/** Плашка бейджа карточки: скругление 8 dp, поля 8×3 dp — размеры из index.html. */
@Composable
private fun Badge(
    text: String,
    fg: Color,
    bg: Color,
    bold: Boolean = false,
    /** #138: чип может быть кнопкой — «просрочено» открывает перенос на новую дату. */
    onClick: (() -> Unit)? = null,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(bg)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 7.dp, vertical = 1.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = Design.textMicro,
            lineHeight = 12.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** Статус словами — как `sl` в renderCard боевого. */
private fun statusLabel(note: NoteRow): String {
    if (note.done) return "✓ выполнено"
    val at = note.datetime
    if (at == null || at <= 0L) return "📝 без даты"
    return if (at < System.currentTimeMillis()) "⏰ просрочено" else "🟢 активное"
}


/** Готовые времена — как DEFAULT_TIME_SETTINGS боевого: эмодзи, часы, минуты. */
private val DEFAULT_TIMES =
    listOf(
        Triple("🌅", 9, 0),
        Triple("☀️", 11, 0),
        Triple("🍽", 13, 0),
        Triple("🌇", 15, 0),
        Triple("🌆", 18, 0),
        Triple("🌙", 21, 0),
    )

/** Заголовок сворачиваемого блока: название, текущее значение, стрелка. */
@Composable
private fun EditSectionHeader(
    title: String,
    value: String,
    open: Boolean,
    modifier: Modifier = Modifier,
    /** #137: очистка живёт в заголовке раздела, а не среди чипов внизу. null — чистить нечего. */
    onClear: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onClick() }
                .padding(vertical = 8.dp),
    ) {
        Text(title, color = Design.textSecondary.copy(alpha = 0.85f), fontSize = Design.textCaption)
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            color = Design.textPrimary.copy(alpha = 0.9f),
            fontSize = Design.textSmall,
            modifier = Modifier.weight(1f),
        )
        if (onClear != null) {
            ClearIconTile(onClear)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = if (open) "▾" else "▸", color = Design.textSecondary, fontSize = Design.textSmall)
    }
}


/**
 * #145: «Очистить» — иконка-крестик вместо текста с эмодзи.
 * Крестик, а не корзинка: корзина в интерфейсах означает удаление самого объекта,
 * здесь же сбрасывается только значение поля (дата/время).
 */
/** Звезда маркера «важное» — Canvas, без библиотек иконок: 5 лучей, внешний радиус = половина. */
@Composable
private fun StarMark(color: Color, side: androidx.compose.ui.unit.Dp) {
    Canvas(modifier = Modifier.size(side)) {
        val outer = size.minDimension / 2f
        val inner = outer * 0.45f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val angle = Math.toRadians((-90 + i * 36).toDouble())
            val x = cx + (r * kotlin.math.cos(angle)).toFloat()
            val y = cy + (r * kotlin.math.sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}

@Composable
private fun ClearIconTile(onClick: () -> Unit) {
    val danger = Color(0xFFFF6B6B)
    val idleBg =
        if (Design.light) Color.White.copy(alpha = 0.75f) else Design.glassRgb.copy(alpha = 0.45f)
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(idleBg)
                .border(1.dp, danger.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .clickable { onClick() }
                .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val stroke = (size.width * 0.13f).coerceAtLeast(1.4.dp.toPx())
            drawLine(danger, Offset(0f, 0f), Offset(size.width, size.height), stroke, StrokeCap.Round)
            drawLine(danger, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
        }
    }
}

/**
 * #143: неделя одним сегментным переключателем Пн…Вс — общая рамка, семь ячеек,
 * под днём стоит число. Владелец: «записал во вторник, понял, что надо в среду,
 * а какое это число — считать на ходу не хочу».
 */
@Composable
private fun WeekdayStrip(
    accent: Color,
    today: LocalDate,
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val bg = if (Design.light) Color.White.copy(alpha = 0.75f) else Design.glassRgb.copy(alpha = 0.45f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(shape)
                .background(bg)
                .border(1.dp, Design.border, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { index, label ->
            val dow = index + 1 // DayOfWeek.MONDAY.value == 1
            val target = today.plusDays(((dow - today.dayOfWeek.value + 7) % 7).toLong())
            val on = selected == target
            // Выходные подкрашены тоном: в магазине/на неделе взгляд должен цепляться за субботу
            // и воскресенье без чтения подписей (просьба владельца 16.11.2026).
            val weekend = dow >= 6
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            when {
                                on -> Design.btnFill(accent)
                                weekend -> accent.copy(alpha = 0.14f)
                                else -> Color.Transparent
                            },
                        )
                        .clickable { onPick(target) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = label,
                        color =
                            when {
                                on -> Design.btnText(accent)
                                weekend -> accent.copy(alpha = 0.95f)
                                else -> Design.textPrimary.copy(alpha = 0.9f)
                            },
                        fontSize = Design.textMicro,
                        fontWeight = if (on || weekend) FontWeight.SemiBold else FontWeight.Medium,
                    )
                    Text(
                        text = target.dayOfMonth.toString(),
                        color =
                            when {
                                on -> Design.btnText(accent).copy(alpha = 0.85f)
                                weekend -> accent.copy(alpha = 0.8f)
                                else -> Design.textSecondary.copy(alpha = 0.75f)
                            },
                        fontSize = Design.textMicro,
                    )
                }
            }
            if (index < 6) {
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight(0.55f)
                        .background(Design.border),
                )
            }
        }
    }
}

/**
 * Чип редактора (категория, дата, время, «Выбрать»).
 * Активный всегда плотный, с белым текстом — в светлой теме прежний полупрозрачный фон
 * и тёмная подпись сливались с панелью (#107).
 */
@Composable
private fun EditTile(
    text: String,
    accent: Color,
    active: Boolean = false,
    danger: Boolean = false,
    bg: Color? = null,
    onClick: () -> Unit,
) {
    val activeBg = Design.btnFill(bg ?: accent)
    val idleBg =
        if (Design.light) Color.White.copy(alpha = 0.75f) else Design.glassRgb.copy(alpha = 0.45f)
    val color: Color =
        when {
            active -> Design.btnText(bg ?: accent)
            danger -> Color(0xFFFF6B6B)
            else -> Design.textPrimary.copy(alpha = 0.85f)
        }
    val edge: Color =
        when {
            active -> Design.btnBorder(bg ?: accent)
            danger -> Color(0xFFFF6B6B).copy(alpha = 0.55f)
            Design.light -> Color(0xFF9AA7BD)
            else -> Design.border
        }
    Text(
        text = text,
        color = color,
        fontSize = Design.textCaption,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
        textAlign = TextAlign.Center,
        // #144: чипы максимально компактные — в окно редактирования должно влезать больше строк.
        modifier =
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) activeBg else idleBg)
                .border(1.dp, edge, RoundedCornerShape(10.dp))
                .clickable { onClick() }
                .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/** Тонкий разделитель внутри меню карточки (#116). */
@Composable
private fun MenuDivider() {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .height(1.dp)
                .background(Design.border),
    )
}

/**
 * Кнопка удаления в ряду панели просмотра. Удаление — только удержанием (случайный тап ничего
 * не делает), и пока палец на кнопке, идёт обратный отсчёт «3.0 … 0.0» и полоска прогресса (#104, #114).
 */
@Composable
private fun HoldDeleteButton(
    sec: Float,
    modifier: Modifier = Modifier,
    onFire: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(pressed, sec) {
        if (!pressed) {
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        val result =
            progress.animateTo(
                1f,
                tween((sec.coerceAtLeast(0.5f) * 1000).toInt(), easing = LinearEasing),
            )
        if (result.endReason == AnimationEndReason.Finished) onFire()
    }
    val left = ((1f - progress.value) * sec).coerceAtLeast(0f)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                // Высота фиксированная, а не heightIn(min): пока палец на кнопке, в боксе
                // появляется полоска прогресса, и fillMaxSize/heightIn давали ей право занять
                // всю доступную высоту — кнопка раздувалась на пол-экрана (жалоба владельца).
                .height(52.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Design.stopRed.copy(alpha = 0.12f))
                .border(1.dp, Design.stopRed.copy(alpha = 0.40f), RoundedCornerShape(18.dp))
                .pointerInput(sec) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                    )
                },
    ) {
        Text(
            text = if (pressed) "%.1f".format(left) else "Удалить",
            color = Design.stopRed.copy(alpha = 0.95f),
            fontSize = Design.textBody,
            fontWeight = FontWeight.Medium,
        )
        if (progress.value > 0f) {
            // matchParentSize, а не fillMaxSize: полоска не должна участвовать в измерении кнопки.
            Canvas(modifier = Modifier.matchParentSize()) {
                val stroke = 3.dp.toPx()
                drawLine(
                    color = Design.stopRed.copy(alpha = 0.75f),
                    start = Offset(0f, size.height - stroke / 2f),
                    end = Offset(size.width * progress.value, size.height - stroke / 2f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}


/**
 * Лист просмотра заметки — стеклянная панель **адаптивной высоты** (просьба владельца 12.11.2026):
 * растёт по содержимому, но не на весь экран; подложка размыта системным блюром.
 *
 * В виде Material You 3 — как лист снизу: ручка перетаскивания, крупная дата со статусом,
 * разделитель под шапкой, tonal-чипы категорий и иконки действий внизу.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteSheet(
    note: NoteRow,
    accent: Color,
    speaking: Boolean,
    onSpeak: () -> Unit,
    holdDeleteSec: Float,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val view = LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // Material You 3: лист снизу — ручка, крупный заголовок, тонкие разделители,
    // tonal-чипы категорий и tonal-кнопки. Стеклянный вид остаётся для стиля «glass».
    val m3 = Design.style == "material"
    GlassPanel(accent = accent, onDismiss = onClose, maxHeightFraction = 0.88f) {
        if (m3) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Design.textSecondary.copy(alpha = 0.40f)),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = WhenInput.display(note.datetime, note.allDay).ifEmpty { "Без даты" },
                    color = if (note.datetime == null) Design.textSecondary else Design.textPrimary,
                    fontSize = Design.textBodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                // Статус строкой под датой: точка + слово, как в M3-списках.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (note.done) Design.textSecondary.copy(alpha = 0.60f) else accent),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (note.done) "Выполнено" else "Активна",
                        color = Design.textSecondary,
                        fontSize = Design.textCaption,
                    )
                }
            }
            // #101: озвучка — компактной иконкой в заголовке, без текста и широкой кнопки.
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = if (speaking) 0.28f else 0.12f))
                        .clickable {
                            Haptics.tick(view)
                            onSpeak()
                        },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(if (speaking) R.drawable.ic_stop else R.drawable.ic_volume),
                    contentDescription = if (speaking) "Остановить озвучку" else "Озвучить",
                    colorFilter =
                        androidx.compose.ui.graphics.ColorFilter.tint(
                            if (speaking) accent else Design.textPrimary,
                        ),
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Design.tint(0.07f))
                        .clickable {
                            Haptics.tick(view)
                            onClose()
                        },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "✕", color = Design.textSecondary, fontSize = Design.textBody)
            }
        }
        if (m3) {
            // Разделитель под шапкой — как у M3-листа: текст отделён от служебной строки.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp)
                        .height(1.dp)
                        .background(Design.border),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }

        // Текст прокручивается внутри и имеет потолок: панель растёт по содержимому,
        // но длинная заметка не распирает её на весь экран.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 350.dp)
                    .verticalScroll(rememberScrollState()),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // #116: долгое нажатие на текст — сразу копирует в буфер и даёт вибрацию.
                Text(
                    text = note.text,
                    color = Design.textPrimary.copy(alpha = if (note.done) 0.6f else 1f),
                    fontSize = if (m3) Design.textBodyLarge else Design.textTitle,
                    fontWeight = if (m3) FontWeight.Normal else null,
                    lineHeight = if (m3) 27.sp else 28.sp,
                    modifier =
                        Modifier.pointerInput(note.id, note.text) {
                            detectTapGestures(
                                onLongPress = {
                                    Haptics.longPress(view)
                                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(note.text))
                                    Ui.toast(context, "Текст скопирован")
                                },
                            )
                        },
                )
                // #84: в листе просмотра контакт тоже виден — кружок, имя, номер, тап = набор.
                note.contact?.let { c ->
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(accent.copy(alpha = 0.10f))
                                .clickable {
                                    Haptics.tick(view)
                                    Contacts.dial(context, c.number)
                                }.padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        ContactAvatar(c, 34.dp, accent)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = c.name,
                                color = Design.textPrimary,
                                fontSize = Design.textBody,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            Text(text = c.number, color = Design.textSecondary, fontSize = Design.textCaption, maxLines = 1)
                        }
                        Text(text = "📞", fontSize = Design.textBody)
                    }
                }
                if (note.categoryIds.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        note.categoryIds.forEach { id ->
                            val color = Categories.colors[id] ?: Design.textSecondary
                            if (m3) {
                                // M3-чип: скругление 8, tonal-заливка цветом категории.
                                Box(
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(color.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = Categories.title(id) ?: id,
                                        color = Design.textPrimary.copy(alpha = 0.90f),
                                        fontSize = Design.textCaption,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            } else {
                                Badge(
                                    text = Categories.title(id) ?: id,
                                    fg = Design.chipText.copy(alpha = 0.95f),
                                    bg = color.copy(alpha = 0.38f),
                                    bold = true,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // #104: «Изменить», «Удалить» и «Отмена» — в одном ряду, одной высоты.
        // #114: пока держишь «Удалить», на кнопке идёт обратный отсчёт — видно, когда сработает.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Владелец: подпись «Изменить» не влезала в кнопку — оставляем только иконку.
            PanelButton("✏️", accent, Modifier.weight(0.6f), filled = true) {
                Haptics.tick(view)
                onEdit()
            }
            HoldDeleteButton(sec = holdDeleteSec, modifier = Modifier.weight(1f), onFire = onDelete)
            PanelButton("Отмена", accent, Modifier.weight(1f)) {
                Haptics.tick(view)
                onClose()
            }
        }
    }
}
