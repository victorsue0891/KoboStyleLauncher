package org.kobostyle.launcher.librarian

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.kobostyle.launcher.data.books.BookFilename
import org.kobostyle.launcher.data.db.LibraryDao
import org.kobostyle.launcher.topics.*
import java.time.LocalDate
import java.util.Locale

data class ShelfCorrection(val query: String, val bookId: String, val included: Boolean)
data class DiscoveryBook(val id: String, val title: String, val author: String, val category: String,
    val opened: Long, val tags: List<String>, val subject: String = "", val alternateNames: String = "") {
    val work = (title + "\n" + author).lowercase(Locale.ROOT)
}
data class ShelfGroup(val title: String, val books: List<DiscoveryBook>, val weekly: Boolean = false)
data class Suggestion(val item: DiscoveryBook, val label: String, val reason: String)
data class Taste(val liked: Set<String> = emptySet(), val hidden: Set<String> = emptySet(),
    val later: Map<String, Long> = emptyMap(), val seen: List<String> = emptyList()) {
    fun allows(id: String, day: Long) = id !in hidden && (later[id] ?: Long.MIN_VALUE) <= day
}

/** Extract small, reusable facets in one pass. Full descriptions never live in the retained index. */
object Discovery {
    val vocabulary = linkedMapOf(
        "價值投資" to "價值投資|价值投资|巴菲特|葛拉漢|格雷厄姆|安全邊際|安全边际|企業估值|value investing|buffett",
        "理財與退休" to "理財|理财|財務自由|財富自由|退休|資產配置|被動收入|指數投資|存股|ETF",
        "市場與金融史" to "金融危機|金融危机|經濟危機|金融史|經濟史|股災|金融泡沫|金融風暴|華爾街",
        "人性與決策" to "行為經濟|行为经济|認知偏誤|认知偏差|決策|决策|思考快與慢|快思慢想|心理學|心理学",
        "習慣與專注" to "專注力|專注|習慣|习惯|時間管理|拖延|深度工作|自律",
        "關係與溝通" to "親密關係|依附關係|人際關係|溝通|沟通|同理心|婚姻|伴侶",
        "內心與療癒" to "療癒|疗愈|正念|焦慮|焦虑|獨處|冥想|情緒管理|自我接納",
        "科幻小說" to "科幻|科學幻想|科学幻想|三體|三体|沙丘系列|劉慈欣|刘慈欣|艾西莫夫|阿西莫夫|science fiction|sci-fi",
        "太空與文明" to "星際|星际|太空旅行|太空殖民|外星文明|外星生命|宇宙文明|太空歌劇|宇宙探索|三體|三体",
        "時間與記憶" to "時間旅行|时间旅行|時光旅行|時間機器|時間迴圈|平行宇宙|穿越時空|記憶移植|time travel",
        "末日與反烏托邦" to "末日|反烏托邦|反乌托邦|末世|極權社會|饑餓遊戲|飢餓遊戲|dystopia",
        "推理與懸疑" to "推理|偵探|侦探|懸疑|悬疑|密室殺人|福爾摩斯|東野圭吾|宮部美幸|阿嘉莎",
        "奇幻世界" to "奇幻|魔法|精靈|巫師|魔戒|托爾金|幻想文學|fantasy",
        "人工智慧" to "人工智慧|人工智能|機器學習|机器学习|深度學習|大型語言模型|生成式AI|機器人|人工意識|ChatGPT",
        "自然與生命" to "演化論|生物學|生態學|動物行為|自然史|野生動物|基因|物種起源",
        "歷史現場" to "世界史|中國史|台灣史|臺灣史|歷史小說|二戰|第二次世界大戰|古羅馬|大航海時代",
        "哲學與人生" to "哲學|哲学|存在主義|斯多葛|人生意義|尼采|柏拉圖|蘇格拉底",
        "旅行與遠方" to "旅行|旅遊|旅游|自助遊|環遊世界|遊記|背包客|鐵道之旅",
        "創業與經營" to "創業|创业|企業管理|經營策略|商業模式|商業策略|領導力|管理學",
        "書寫與閱讀" to "寫作|寫小說|文學評論|閱讀方法|閱讀筆記|如何閱讀|寫作技巧"
    ).mapValues { (_, words) -> words.split('|').map { it.lowercase(Locale.ROOT) } }
    private val lookup = vocabulary.flatMap { (name, words) -> words.map { it to name } }.groupBy({ it.first }, { it.second })
    private val byInitial = lookup.keys.sortedByDescending { it.length }.groupBy { it.first() }
    private fun Char?.asciiWord() = this != null && (this in 'a'..'z' || this in '0'..'9')
    private val separators = Regex("[,，、;；|/\\n>]+")
    private val safeSubject = Regex("[\\p{IsHan}A-Za-z0-9][\\p{IsHan}A-Za-z0-9 ·-]{1,15}")
    private val generic = setOf("小說","小说","文學","文学","電子書","圖書","一般","其他","未分類","unknown","fiction","general","epub","books")
    // Scan long EPUB descriptions without trying every expression at every character.
    private fun aliases(text: String): List<String> {
        val tags = linkedSetOf<String>()
        var offset = 0
        while (offset < text.length) {
            val word = byInitial[text[offset]]?.firstOrNull {
                text.startsWith(it,offset) && (!it.first().asciiWord() ||
                    (!text.getOrNull(offset - 1).asciiWord() && !text.getOrNull(offset + it.length).asciiWord()))
            }
            if (word != null) tags.addAll(lookup.getValue(word))
            offset += word?.length ?: 1
        }
        return tags.toList()
    }
    fun extract(row: TopicRow, corrections: List<ShelfCorrection> = emptyList()): DiscoveryBook? {
        if (!TopicRules.eligible(row)) return null
        val parts = BookFilename.parse(row.displayName)
        val title = (parts.title ?: row.title).trim().ifBlank { row.displayName.substringBeforeLast('.') }
        if (title.isBlank()) return null
        val author = (parts.author ?: row.author).trim().take(100)
        val subject = row.subjects.take(400)
        val text = "$title $author $subject " + row.description.take(700)
        val tags = aliases(text.lowercase(Locale.ROOT)).toMutableSet()
        if (("太空與文明" in tags || "時間與記憶" in tags || "末日與反烏托邦" in tags) &&
            (parts.category == "小說" || "小說" in text || "故事" in text)) tags += "科幻小說"
        if ("科幻小說" in tags && listOf("不是科幻","並非科幻","不是一部科幻","科幻研究","科幻評論").any(text::contains)) tags -= "科幻小說"
        val category = parts.category.orEmpty()
        val subjects = separators.split(subject).asSequence().map { it.trim() }
            .filter { it.matches(safeSubject) && it.lowercase(Locale.ROOT) !in generic && it !in BookFilename.categories && !it.all(Char::isDigit) }
            .filter { aliases(it.lowercase(Locale.ROOT)).isEmpty() }.take(3).toList()
        tags.addAll(subjects)
        if (category.isNotBlank()) tags.add(category)
        corrections.forEach { if (it.included) tags.add(it.query) else tags.remove(it.query) }
        val alternate = listOf(row.title.take(240), row.author.take(100), row.displayName.take(500))
            .filter { it.isNotBlank() && it != title && it != author }.joinToString("\n")
        return DiscoveryBook(row.identity, title.take(240), author, category, row.lastOpenedAt, tags.toList(), subject.take(120),
            TopicRules.normalize(alternate))
    }
    suspend fun load(dao: LibraryDao): List<DiscoveryBook> {
        val corrections = dao.discoveryDecisions().groupBy { it.bookId }
        val books = ArrayList<DiscoveryBook>()
        var after = ""
        while (true) {
            val rows = dao.topicRows(after)
            if (rows.isEmpty()) break
            for (row in rows) {
                currentCoroutineContext().ensureActive()
                extract(row, corrections[row.identity].orEmpty())?.let(books::add)
            }
            after = rows.last().identity
        }
        return books
    }
    fun week(day: LocalDate): Long = Math.floorDiv(day.toEpochDay() + 3, 7)
    fun groups(books: List<DiscoveryBook>): List<ShelfGroup> {
        val map = mutableMapOf<String, MutableList<DiscoveryBook>>()
        books.forEach { b -> b.tags.forEach { map.getOrPut(it) { mutableListOf() }.add(b) } }
        val groups = map.entries.filter { it.value.size >= 2 }.map { ShelfGroup(it.key, it.value) }
            .sortedWith(compareBy<ShelfGroup> { when (it.title) { in vocabulary -> 0; in BookFilename.categories -> 2; else -> 1 } }
                .thenByDescending { it.books.size }.thenBy { it.title })
        val authors = books.filter { it.author.length in 2..30 && it.author.lowercase(Locale.ROOT) !in setOf("unknown","佚名","作者不詳","未知") }
            .groupBy { it.author }.filterValues { it.size >= 3 }.entries.sortedByDescending { it.value.size }
            .take(6).map { ShelfGroup("讀讀" + it.key, it.value) }
        return (groups.take(24) + groups.filter { it.title in BookFilename.categories } + authors).distinctBy { it.title }
    }
    fun weekly(books: List<DiscoveryBook>, groups: List<ShelfGroup>, week: Long, plan: Exhibition? = null): ShelfGroup? {
        if (books.isEmpty()) return null
        val selected = plan?.themes?.mapNotNull { title -> groups.find { it.title == title } }.orEmpty()
        if (plan != null && selected.size == plan.themes.size && selected.isNotEmpty()) {
            val blended = selected.flatMap { shelf ->
                shelf.books.sortedBy { shuffle(it.id, week) }.take(18).withIndex()
            }.sortedBy { it.index }.map { it.value }.distinctBy { it.id }.take(18)
            return ShelfGroup(plan.title, blended, true)
        }
        val pool = if (groups.isEmpty()) books else groups[Math.floorMod(week, groups.size.toLong()).toInt()].books
        val title = if (groups.isEmpty()) "從架上再發現" else "本週讀讀 · " + groups[Math.floorMod(week, groups.size.toLong()).toInt()].title.removePrefix("讀讀")
        return ShelfGroup(title, pool.sortedBy { shuffle(it.id, week) }.take(18), true)
    }
    private fun shuffle(id: String, seed: Long): Int {
        var x = id.hashCode() xor seed.toInt() * -1640531527
        x = (x xor (x ushr 16)) * -2048144789
        return x xor (x ushr 13)
    }
    val labels = listOf("懂你的書","遺忘的寶藏","意外相遇","盲盒選書")
    fun pick(books: List<DiscoveryBook>, taste: Taste, day: Long, round: Int, blind: Boolean = false,
        filled: List<Suggestion> = emptyList(), unreadable: Set<String> = emptySet()): List<Suggestion> {
        val recent = books.filter { it.opened > 0 }.sortedByDescending { it.opened }.take(24)
        val interests = mutableMapOf<String, Int>()
        fun learn(b: DiscoveryBook, weight: Int) {
            for (tag in b.tags) interests[tag] = (interests[tag] ?: 0) + weight
            if (b.author.isNotBlank()) interests["@"+b.author] = (interests["@"+b.author] ?: 0) + weight * 2
        }
        recent.forEachIndexed { i, b -> learn(b, if (i < 6) 3 else 1) }
        books.forEach { if (it.id in taste.liked) learn(it, 6) else if (it.id in taste.hidden) learn(it, -3) }
        val seen = taste.seen.withIndex().associate { it.value to it.index + 1 }
        val pool = books.filter { it.id !in unreadable && taste.allows(it.id, day) }
        val chosen = filled.toMutableList()
        for (slot in if (blind) 3..3 else 0..2) {
            if (chosen.any { it.label == labels[slot] }) continue
            var best: DiscoveryBook? = null
            var high = Long.MIN_VALUE
            for (b in pool) {
                if (chosen.any { it.item.work == b.work }) continue
                val affinity = ((interests["@"+b.author] ?: 0) + b.tags.sumOf { interests[it] ?: 0 }).coerceIn(-50, 80)
                val distinct = chosen.none { it.item.category == b.category && b.category.isNotBlank() }
                val newAuthor = chosen.none { it.item.author == b.author && b.author.isNotBlank() }
                val score = (if (newAuthor) 30 else 0) + -(seen[b.id] ?: 0) * 500 + (if (b.opened == 0L) 90 else 0) +
                    (if (b.id in taste.liked) 20 else 0) + when (slot) {
                        0 -> affinity
                        1 -> (if (b.opened == 0L) 150 else 0) + affinity / 3
                        2 -> (if (distinct) 90 else 0) - affinity.coerceAtLeast(0) + affinity.coerceAtMost(0)
                        else -> 0
                    }
                val value = score.toLong() * 4294967296L + shuffle(b.id, day + round * 7919L + slot)
                if (value > high) { high = value; best = b }
            }
            val book = best ?: break
            val tag = book.tags.maxByOrNull { interests[it] ?: 0 }?.takeIf { (interests[it] ?: 0) > 0 }
            val why = when {
                slot == 3 -> book.tags.firstOrNull()?.let { "線索來自「$it」" } ?: "從你的藏書隨機抽出"
                slot == 2 && book.category.isNotBlank() && chosen.none { it.item.category == book.category } -> "換個方向，讀讀" + book.category
                slot == 2 -> "從書架上偶遇的一本"
                slot == 1 && book.opened == 0L -> "書房還沒有開啟紀錄"
                (interests["@"+book.author] ?: 0) > 0 -> "來自你留意過的作者"
                tag != null -> "延伸你留意的「$tag」"
                else -> book.tags.firstOrNull()?.let { "來自「$it」" } ?: "從你的書架挑出"
            }
            chosen += Suggestion(book, labels[slot], why)
        }
        return chosen.drop(filled.size)
    }
    private val filler = Regex("我想要?看|我想要?讀|想找|推薦|有沒有|類似|像是|適合|一本|幾本|關於|那樣|一樣|不要太|一點|的書|但是|[《》「」\\s，。？！、,?!]+")
    fun search(books: List<DiscoveryBook>, query: String, expanded: List<String> = emptyList()): List<DiscoveryBook> {
        val q = TopicRules.normalize(query)
        val terms = (filler.split(q).map { it.trim('的','但','也','和') }.filter { it.length >= 2 } +
            expanded.map(TopicRules::normalize).filter { it.length >= 2 && it !in generic }).distinct()
        val themes = (aliases(q) + vocabulary.keys.filter(q::contains)).ifEmpty {
            BookFilename.categories.filter(q::contains)
        }.toSet()
        val anchors = books.filter { it.title.length >= 2 && q.contains(it.title.lowercase(Locale.ROOT)) }.take(4)
        val simple = listOf("入門","輕鬆","不要太艱深","好懂").any(q::contains)
        return books.mapNotNull { b ->
            val text = b.work + " " + b.subject.lowercase(Locale.ROOT) + " " + b.alternateNames
            val direct = terms.count { text.contains(it) || b.tags.contains(it) }
            val related = b.tags.count { it in themes }
            val similar = anchors.any { it.id != b.id && (it.author.isNotBlank() && b.author == it.author || it.tags.any { tag -> tag in b.tags && tag !in BookFilename.categories }) }
            if (direct + related == 0 && !similar && !text.contains(q)) return@mapNotNull null
            val score = direct * 4 + related * 3 + (if (similar) 5 else 0) + (if (text.contains(q)) 10 else 0) +
                (if (simple && listOf("入門","圖解","輕鬆","初學").any(text::contains)) 3 else 0)
            b to score
        }.sortedByDescending { it.second }.map { it.first }
    }
}
