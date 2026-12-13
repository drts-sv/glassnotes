package com.glassnotes.dev

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val SHOPPING_TAG = "GlasNotesDev"
private const val SHOPPING_DONE_KV = "shopping_done"

/** Собранный ИИ список покупок: переживает перезапуск, чтобы не платить за сборку каждый раз. */
private const val SHOPPING_AI_KV = "shopping_ai"

/** Один пункт объединённого списка покупок. */
internal data class ShoppingItem(
    val key: String,
    val text: String,
)

/** Заметки категории «Покупки»: id и текст. id нужен, чтобы убрать заметку после переноса. */
internal fun shoppingNotes(store: NotesStore): List<Pair<Long, String>> {
    val out = ArrayList<Pair<Long, String>>()
    for (line in store.recent(1000)) {
        val json = runCatching { JSONObject(line) }.getOrNull() ?: continue
        val cats = json.optJSONArray("categoryIds") ?: continue
        var isShopping = false
        for (i in 0 until cats.length()) {
            if (cats.optString(i) == "shopping") isShopping = true
        }
        if (!isShopping) continue
        val text = json.optString("text").trim()
        if (text.length >= 2) out.add(json.optLong("id") to text)
    }
    return out
}

/** Тексты заметок категории «Покупки» — сырьё для ИИ. */
internal fun shoppingTexts(store: NotesStore): List<String> = shoppingNotes(store).map { it.second }

/** Исходные заметки, из которых собран текущий ИИ-список, — страховка на случай отката. */
internal const val SHOPPING_RAW_KV = "shopping_raw"

/**
 * Зафиксировать собранный список: сохранить группы, убрать исходные заметки категории «Покупки».
 * Тексты заметок остаются в kv, чтобы перенос можно было отменить. Возвращает число убранных заметок.
 * Вызывается только после успешного ответа ИИ — иначе список потерялся бы вместе с заметками.
 */
internal fun commitShopping(
    store: NotesStore,
    reply: DeepSeek.ShoppingReply,
    notes: List<Pair<Long, String>>,
): Int {
    writeAiGroups(store, reply.groups)
    store.setKv(SHOPPING_RAW_KV, JSONArray(notes.map { it.second }).toString())
    for ((id, _) in notes) store.remove(id)
    // Старые отметки относились к прежним названиям групп — оставляем только те,
    // что ещё существуют в новом списке, иначе счётчик «собрано» живёт своей жизнью.
    val alive = reply.groups.flatMap { g -> g.items.map { g.name + "|" + it.lowercase() } }.toSet()
    val done = readDone(store)
    val kept = done.filter { it in alive }.toSet()
    if (kept.size != done.size) writeDone(store, kept)
    return notes.size
}

/**
 * Пункты покупок из всех активных заметок категории «Покупки».
 *
 * Заметки #126 и #132: несколько покупок записываются в одну заметку через разделители, а разные
 * заметки объединяются в один список. Порядок — как в базе: свежие заметки сверху, внутри заметки
 * порядок слов сохраняется. Дубли (одно и то же название в разных заметках) показываем один раз.
 */
internal fun readShoppingItems(store: NotesStore): List<ShoppingItem> {
    val separators = charArrayOf(',', ';', '·', '•', '\n', '\r')
    val result = ArrayList<ShoppingItem>()
    val seen = HashSet<String>()
    for (text in shoppingTexts(store)) {
        for (part in text.split(*separators)) {
            val piece = part.trim().trim('.', '!', '-', '—')
            if (piece.length < 2) continue
            val key = piece.lowercase()
            if (!seen.add(key)) continue
            result.add(ShoppingItem(key, piece))
        }
    }
    return result
}

internal fun readDone(store: NotesStore): Set<String> {
    val raw = store.getKv(SHOPPING_DONE_KV)
    if (raw.isNullOrBlank()) return emptySet()
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
    val set = HashSet<String>()
    for (i in 0 until array.length()) {
        val key = array.optString(i)
        if (key.isNotBlank()) set.add(key)
    }
    return set
}

private fun writeDone(store: NotesStore, keys: Set<String>) {
    store.setKv(SHOPPING_DONE_KV, JSONArray(keys.toList()).toString())
}

/** День последней автоочистки купленного — чистим один раз за сутки, а не при каждом открытии. */
internal const val SHOPPING_CLEAN_KV = "shopping_clean_day"

/**
 * Автоочистка выполненного на следующий день: при первом открытии «Покупок» после смены даты
 * купленные пункты убираются из собранного списка и из заметок, отметки сбрасываются.
 * Возвращает, сколько пунктов убрано.
 */
internal fun purgeBoughtNextDay(store: NotesStore): Int {
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    if (store.getKv(SHOPPING_CLEAN_KV) == today) return 0
    val done = readDone(store)
    var removed = 0
    if (done.isNotEmpty()) {
        // 1) Собранный ИИ-список: ключ пункта — «категория|товар».
        val groups = readAiGroups(store)
        if (groups.isNotEmpty()) {
            val kept =
                groups.mapNotNull { g ->
                    val items = g.items.filterNot { (g.name + "|" + it.lowercase()) in done }
                    removed += g.items.size - items.size
                    if (items.isEmpty()) null else DeepSeek.ShoppingGroup(g.name, items)
                }
            writeAiGroups(store, kept)
        }
        // 2) Сырые пункты из заметок: ключ — сам товар в нижнем регистре.
        val separators = charArrayOf(',', ';', '·', '•', '\n', '\r')
        for ((id, text) in shoppingNotes(store)) {
            val parts = text.split(*separators)
            val kept =
                parts.filterNot { part ->
                    val piece = part.trim().trim('.', '!', '-', '—')
                    piece.length >= 2 && piece.lowercase() in done
                }
            if (kept.size != parts.size) {
                removed += parts.size - kept.size
                val newText = kept.joinToString(", ").trim().trim(',', ' ')
                if (newText.isBlank()) store.remove(id) else store.setText(id, newText)
            }
        }
        writeDone(store, emptySet())
    }
    store.setKv(SHOPPING_CLEAN_KV, today)
    return removed
}

/**
 * Ранее собранный ИИ-список: переживает закрытие окна и перезапуск приложения.
 * Хранится как `[{"c":"Молочное","i":["кефир","молоко"]}]`; старый плоский массив строк
 * читается как категория «Прочее», чтобы не потерять уже собранные списки.
 */
internal fun readAiGroups(store: NotesStore): List<DeepSeek.ShoppingGroup> {
    val raw = store.getKv(SHOPPING_AI_KV)
    if (raw.isNullOrBlank()) return emptyList()
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val groups = ArrayList<DeepSeek.ShoppingGroup>()
    val plain = ArrayList<String>()
    for (i in 0 until array.length()) {
        val value = array.opt(i)
        if (value is JSONObject) {
            val name = value.optString("c").ifBlank { "Прочее" }
            val items = value.optJSONArray("i") ?: continue
            val list = ArrayList<String>()
            for (j in 0 until items.length()) {
                val text = items.optString(j).trim()
                if (text.isNotEmpty()) list.add(text)
            }
            if (list.isNotEmpty()) groups.add(DeepSeek.ShoppingGroup(name, list))
        } else {
            val text = value?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) plain.add(text)
        }
    }
    if (plain.isNotEmpty()) groups.add(DeepSeek.ShoppingGroup("Прочее", plain))
    return groups
}

internal fun writeAiGroups(
    store: NotesStore,
    groups: List<DeepSeek.ShoppingGroup>,
) {
    val array = JSONArray()
    for (group in groups) {
        array.put(
            JSONObject()
                .put("c", group.name)
                .put("i", JSONArray(group.items)),
        )
    }
    store.setKv(SHOPPING_AI_KV, array.toString())
}

/** Один товар в списке: кружок отметки и подпись, купленное — зачёркнуто. */
@Composable
private fun ShoppingRow(
    item: ShoppingItem,
    isDone: Boolean,
    accent: Color,
    onToggle: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Design.tint(if (isDone) 0.015f else 0.06f))
                .clickable(onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isDone) Design.btnFill(accent) else Design.tint(0.06f))
                    .border(1.dp, if (isDone) Design.btnBorder(accent) else Design.border, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            if (isDone) {
                Text(text = "✓", color = Design.btnText(accent), fontSize = Design.textCaption, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            text = item.text,
            // Купленное зачёркнуто и затенено, но остаётся на месте — снять отметку можно тапом.
            color = if (isDone) Design.textSecondary.copy(alpha = 0.55f) else Design.textPrimary,
            fontSize = Design.textSmall,
            textDecoration = if (isDone) TextDecoration.LineThrough else null,
        )
    }
}

/**
 * Экран «Покупки» — открывается корзинкой в заголовке.
 *
 * Отметка пункта не меняет заметки: купленное хранится в kv как список ключей, поэтому список
 * можно сбросить одной кнопкой, а сами записи остаются нетронутыми.
 *
 * Кнопка «✨» собирает список заметок категории «Покупки» через DeepSeek — только по нажатию,
 * результат кладётся в kv и показывается первым, сырые пункты заметок остаются ниже.
 */
@Composable
fun ShoppingScreen(
    store: NotesStore,
    accent: Color,
    onClose: () -> Unit,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ShoppingItem>>(emptyList()) }
    var aiGroups by remember { mutableStateOf<List<DeepSeek.ShoppingGroup>>(emptyList()) }
    var done by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reload by remember { mutableIntStateOf(0) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiCost by remember { mutableStateOf("") }
    var aiSource by remember { mutableStateOf("") }

    // Перечитываем заметки при открытии и по кнопке «↻»: пока экран открыт, могли записать новую.
    LaunchedEffect(reload) {
        val loaded = withContext(Dispatchers.IO) {
            // Автоочистка: купленное, отмеченное вчера, на следующий день уходит из списка.
            val purged = purgeBoughtNextDay(store)
            if (purged > 0) Log.i(SHOPPING_TAG, "покупки: автоочистка убрала %d купленных пунктов".format(purged))
            Triple(readShoppingItems(store), readDone(store), readAiGroups(store))
        }
        items = loaded.first
        done = loaded.second
        aiGroups = loaded.third
        Log.i(
            SHOPPING_TAG,
            "покупки: пунктов %d (ИИ категорий %d), отмечено %d".format(
                items.size,
                aiGroups.size,
                done.size,
            ),
        )
    }

    // Категории и магазины ИИ — как отдала модель (магазины первыми), затем сырые остатки заметок.
    val mergedGroups: List<Pair<String, List<ShoppingItem>>> = run {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, List<ShoppingItem>>>()
        for (group in aiGroups) {
            val list = ArrayList<ShoppingItem>()
            for (text in group.items) {
                seen.add(text.lowercase())
                list.add(ShoppingItem(group.name + "|" + text.lowercase(), text))
            }
            if (list.isNotEmpty()) out.add(group.name to list)
        }
        // Сырые пункты показываем только те, которых нет в списке ИИ: иначе список двоится.
        val raw = ArrayList<ShoppingItem>()
        for (item in items) if (seen.add(item.key)) raw.add(item)
        if (raw.isNotEmpty()) out.add("Из заметок" to raw)
        out
    }

    // Купленное не прячем и не удаляем: оно остаётся на месте — зачёркнутое и приглушённое.
    val shownGroups = mergedGroups
    val allItems = mergedGroups.flatMap { it.second }
    val boughtCount = allItems.count { done.contains(it.key) }

    /**
     * Собрать список из заметок. Сначала разбор силами приложения (бесплатно, без сети),
     * и только если он не нашёл ни одного товара — платный DeepSeek.
     */
    fun collectList() {
        if (aiBusy) return
        aiBusy = true
        aiError = null
        scope.launch {
            val notes = withContext(Dispatchers.IO) { shoppingNotes(store) }
            val texts = notes.map { it.second }
            val local = withContext(Dispatchers.Default) { ShoppingLocal.groups(texts) }
            Log.i(SHOPPING_TAG, "покупки: локально категорий %d из %d заметок".format(local.size, texts.size))
            var reply = DeepSeek.ShoppingReply(local)
            var source = "на телефоне"
            var failure: String? = null
            if (local.isEmpty()) {
                // Словарь не узнал ни одного товара — только тогда платим за модель.
                val key = ApiKeyStore.load(context, DeepSeek.KEY).orEmpty()
                runCatching { withContext(Dispatchers.IO) { DeepSeek.shopping(key, texts) } }
                    .onSuccess {
                        reply = it
                        source = "ИИ"
                    }.onFailure { e -> failure = e.message ?: "не получилось собрать список" }
            }
            if (failure != null) {
                aiError = failure
                Log.w(SHOPPING_TAG, "покупки: " + failure)
                aiBusy = false
                return@launch
            }
            val removed = withContext(Dispatchers.IO) { commitShopping(store, reply, notes) }
            aiGroups = reply.groups
            items = withContext(Dispatchers.IO) { readShoppingItems(store) }
            aiCost = reply.cost?.money.orEmpty()
            aiSource = source
            Log.i(
                SHOPPING_TAG,
                "покупки (%s): категорий %d, товаров %d из %d заметок, заметок убрано %d%s".format(
                    source,
                    reply.groups.size,
                    reply.items.size,
                    texts.size,
                    removed,
                    if (aiCost.isBlank()) "" else ", $aiCost",
                ),
            )
            aiBusy = false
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
                        .clip(RoundedCornerShape(if (Design.style == "material") 28.dp else 40.dp))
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
                        ).padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "🛒 Покупки",
                        color = Design.textPrimary,
                        fontSize = Design.textBodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Счётчик собранного — только индикатор: отмеченное видно в списке зачёркнутым.
                        Box(
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Design.tint(0.06f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "$boughtCount из ${allItems.size}",
                                color = Design.textSecondary,
                                fontSize = Design.textCaption,
                            )
                        }
                        // ИИ собирает список только по нажатию — не тратит токены сам по себе.
                        Box(
                            modifier =
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (aiBusy) Design.tint(0.02f) else Design.tint(0.06f))
                                    .clickable {
                                                Haptics.tick(view)
                                                collectList()
                                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (aiBusy) "…" else "✨",
                                color = Design.textSecondary,
                                fontSize = Design.textBody,
                            )
                        }
                        Box(
                            modifier =
                                Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Design.tint(0.06f))
                                    .clickable {
                                        Haptics.tick(view)
                                        reload++
                                    },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("↻", color = Design.textSecondary, fontSize = Design.textBody)
                        }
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
                            Text("✕", color = Design.textSecondary, fontSize = Design.textBody)
                        }
                    }
                }

                if (aiBusy) {
                    Text(
                        text = "Собираю список…",
                        color = Design.textSecondary,
                        fontSize = Design.textCaption,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                aiError?.let { message ->
                    Text(
                        text = message,
                        color = Color(0xFFFF6B6B),
                        fontSize = Design.textCaption,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }

                if (allItems.isEmpty()) {
                    Text(
                        text = "Список пуст. Запиши покупки голосом с тегом «Покупки» — " +
                            "перечисляй через запятую, всё попадёт в один список. " +
                            "Кнопка ✨ разложит их по категориям: сначала на телефоне, " +
                            "ИИ вызывается только если разобрать не удалось.",
                        color = Design.textSecondary,
                        fontSize = Design.textSmall,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // Категории в порядке магазина, товары внутри — по алфавиту (сортирует код ИИ).
                        for ((name, list) in shownGroups) {
                            item(key = "head:" + name) {
                                Text(
                                    // «В Магнит» — как написано, категории — капсом.
                                    text = if (name.startsWith("В ")) name else name.uppercase(),
                                    color = Design.labelDim,
                                    fontSize = Design.textMicro,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
                                )
                            }
                            items(list, key = { it.key }) { item ->
                                ShoppingRow(
                                    item = item,
                                    isDone = done.contains(item.key),
                                    accent = accent,
                                ) {
                                    Haptics.tick(view)
                                    val next = if (done.contains(item.key)) done - item.key else done + item.key
                                    done = next
                                    writeDone(store, next)
                                }
                            }
                        }
                    }
                }

                if (boughtCount > 0) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Design.tint(0.06f))
                                .clickable {
                                    Haptics.tick(view)
                                    done = emptySet()
                                    writeDone(store, emptySet())
                                    Log.i(SHOPPING_TAG, "покупки: отметки сброшены")
                                }.padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "Сбросить отметки",
                            color = Design.textPrimary,
                            fontSize = Design.textSmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                if (aiGroups.isNotEmpty() && aiSource.isNotBlank()) {
                    Text(
                        text = if (aiCost.isBlank()) "Собрано $aiSource" else "Собрано $aiSource · $aiCost",
                        color = Design.textSecondary,
                        fontSize = Design.textMicro,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}
