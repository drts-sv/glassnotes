package com.glassnotes.dev

/**
 * Первичный разбор списка покупок силами приложения — без сети и без денег.
 *
 * Владелец: «первичный разбор по возможности силами приложения, ИИ — на крайний случай».
 * Поэтому текст заметок сначала режется на товары здесь: по строкам и разделителям, со снятием
 * «купить», магазинов («в Магните», «в аптеке») и мусора. Категорию даёт словарь
 * [DeepSeek.categorize], а чего он не узнал — уходит в «Прочее». Количество остаётся в тексте
 * товара как сказано: «молоко 1 л», «творог 2 пачки 5%».
 *
 * Модель зовём только если здесь не нашлось ни одного товара (см. ShoppingScreen).
 */
internal object ShoppingLocal {
    /** Магазины и подобное — не товар и не категория: вырезаем вместе с предлогом. */
    private val storeNoise =
        Regex(
            "(?iu)(?<![\\p{L}])(?:в|во|из)\\s+«?(?:магнит\\p{L}*|фикс\\s*прайс\\p{L}*|" +
                "пятёрочк\\p{L}*|пятерочк\\p{L}*|лент\\p{L}*|ашан\\p{L}*|перекрёст\\p{L}*|" +
                "перекрест\\p{L}*|дикси|верн\\p{L}*|метро|окей|аптек\\p{L}*|лавк\\p{L}*|" +
                "магазин\\p{L}*|супермаркет\\p{L}*)»?",
        )

    /** Слова-обёртки в начале товара: «купить молоко» → «молоко». */
    private val leadNoise =
        Regex("(?i)^(?:купить|куплю|надо|нужно|ещё|еще|также|заодно|плюс|и|а)\\s+")

    /** Служебные обрубки, которые остаются после разбиения. */
    private val junk = setOf("и", "а", "ещё", "еще", "тоже", "также", "пожалуйста", "всё", "все")

    /**
     * Тексты заметок → группы по категориям (в порядке [DeepSeek.shopCategories]).
     * Пустой список означает «локально не разобрали» — тогда экран зовёт ИИ.
     */
    fun groups(texts: List<String>): List<DeepSeek.ShoppingGroup> {
        val byCategory = LinkedHashMap<String, MutableList<String>>()
        for (text in texts) {
            for (piece in split(text)) {
                val item = clean(piece) ?: continue
                val name = DeepSeek.categorize(item) ?: "Прочее"
                byCategory.getOrPut(name) { ArrayList() }.add(item)
            }
        }
        val ru = java.text.Collator.getInstance(java.util.Locale("ru", "RU"))
        val seen = HashSet<String>()
        return DeepSeek.shopCategories.mapNotNull { name ->
            val items = byCategory[name] ?: return@mapNotNull null
            val sorted = items.filter { seen.add(it.lowercase()) }.sortedWith(ru)
            if (sorted.isEmpty()) null else DeepSeek.ShoppingGroup(name, sorted)
        }
    }

    /** Заметка → куски: строки, внутри строки — запятые, точки с запятой, «·», «•», «и». */
    private fun split(text: String): List<String> {
        val out = ArrayList<String>()
        for (line in text.replace("\r\n", "\n").split('\n')) {
            // «1,5 л» — часть товара: на время разбиения запятая в числе защищена.
            val guarded = line.replace(Regex("(\\d),(\\d)")) { it.groupValues[1] + "\u0001" + it.groupValues[2] }
            for (part in guarded.split(',', ';', '·', '•')) {
                // «хлеб и яйца десяток» — это два товара; «и» внутри названия встречается редко.
                for (piece in part.split(Regex("[ \\t]+[иИ][ \\t]+"))) {
                    out.add(piece.replace('\u0001', ','))
                }
            }
        }
        return out
    }

    /** Куски текста → товар без мусора; null, если после чистки ничего не осталось. */
    private fun clean(raw: String): String? {
        var item =
            raw.replace(storeNoise, " ")
                .trim()
                .trim('-', '*', '•', '·', '"', '«', '»', '.', '!', '?', ':', ';', ' ')
                .replace(Regex("\\s+"), " ")
        // Обёртки могут идти подряд: «нужно ещё купить молоко».
        repeat(3) { item = leadNoise.replace(item, "") }
        item = item.trim().trim('.', '!', '—', '-', ' ')
        if (item.length !in 2..80) return null
        if (item.lowercase() in junk) return null
        return item
    }
}
