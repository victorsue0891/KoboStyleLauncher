package org.kobostyle.launcher.topics

/** Auditable bibliographic heuristics, not a claim that we have read or understood the entire book. */
class TopicUnderstanding(query: String) {
    data class Assessment(val section: String, val reason: String, val facets: List<String> = emptyList())
    private val scienceFiction = TopicRules.query(query) == "科幻小說"
    private val valueInvesting = TopicRules.query(query) == "價值投資"
    companion object {
        val sections = linkedMapOf("all" to "全部線索", "works" to "主題作品", "context" to "延伸閱讀", "uncertain" to "待確認")
        private val narrative = Regex("小說|小说|故事|主角|敘事|叙事|虛構|虚构|(?<![a-z])(?:novel|fiction|protagonist|story)(?![a-z])")
        private val consequences = Regex("社會|社会|文明|倫理|伦理|命運|命运|記憶|记忆|自由|人類|人类|身份|身分|生存|意識|意识|(?:society|humanity|identity|civilization)")
        private val nonfiction = Regex("評論|评论|文學史|文学史|創作指南|创作指南|文學研究|文学研究|科幻研究|研究報告|研究报告|論文|论文|大會|大会|獎項介紹|奖项介绍|揭曉|揭晓|科普|教科書|教科书|入門教材|入门教材|(?<![a-z])(?:criticism|textbook|conference|nonfiction|non-fiction)(?![a-z])")
        private val negative = Regex("(?:不是|並非|并非|非)(?:一部|一本)?科幻|不屬於科幻|不属于科幻|(?<![a-z])not (?:science fiction|sci-fi)(?![a-z])")
        private val facets = linkedMapOf(
            "人工智慧與社會" to listOf("人工智慧", "人工智能", "機器人", "机器人", "artificial intelligence", "robot"),
            "時間與記憶" to listOf("時間旅行", "时间旅行", "時間機器", "时间机器", "時間迴圈", "时间循环", "time travel"),
            "太空與文明" to listOf("星際", "星际", "太空殖民", "太空探索", "外星文明", "外星生命", "interstellar", "space exploration"),
            "生命與科技" to listOf("基因改造", "基因編輯", "基因编辑", "意識上傳", "意识上传", "複製人", "克隆人", "genetic engineering"),
            "未來社會" to listOf("反烏托邦", "反乌托邦", "賽博龐克", "赛博朋克", "cyberpunk", "dystopia"))
        private val facetPatterns = facets.mapValues { (_, terms) -> terms.map { term ->
            if (term.all { it.code < 128 }) Regex("(?<![a-z0-9])${Regex.escape(term)}(?![a-z0-9])") else Regex(Regex.escape(term))
        } }
    }
    fun assess(title: String, category: String, subjects: String, description: String, clue: String?,
        explicitSubject: Boolean, descriptionTopic: Boolean): Assessment? {
        if (clue == null && subjects.isEmpty() && description.isEmpty()) return null
        val descriptive = "$subjects $description"
        val themes = if (scienceFiction && (subjects.isNotEmpty() || description.isNotEmpty())) facetPatterns.filterValues { patterns -> patterns.any { it.containsMatchIn(descriptive) } }.keys.take(3) else emptyList()
        val story = narrative.containsMatchIn(description)
        val premise = themes.isNotEmpty() && story && consequences.containsMatchIn(description)
        val investing = valueInvesting && (description.contains("安全邊際") || description.contains("安全边际")) &&
            listOf("估值", "內在價值", "内在价值").any(description::contains)
        val contextual = nonfiction.containsMatchIn("$title $subjects") || category in listOf("科普", "教育") ||
            (nonfiction.containsMatchIn(description) && !story)
        if (clue == null && !premise && !investing && !(scienceFiction && themes.isNotEmpty() && contextual)) return null
        if (scienceFiction && negative.containsMatchIn("$subjects $description"))
            return Assessment("uncertain", "書目有否定或矛盾描述，請先核對；${clue ?: "簡介有科技設定"}")
        if (scienceFiction && listOf("奇幻", "魔法", "修仙", "fantasy").any { subjects.contains(it) })
            return Assessment("uncertain", "書目另有奇幻等類型標示，科技線索不足以定類；請核對故事設定", themes)
        if (contextual)
            return Assessment("context", "延伸閱讀線索：書目偏向評論、研究、活動或知識介紹；${clue ?: "簡介涉及主題"}", themes)
        if (explicitSubject)
            return Assessment("works", "依書目暫列主題作品：$clue；分類仍可修正", themes)
        if (scienceFiction && (premise || (descriptionTopic && story)))
            return Assessment("works", "依 EPUB 簡介暫列：${if (themes.isEmpty()) "科幻敘事" else themes.joinToString("、")}，含故事設定${if (premise) "及對人物／社會的影響" else "線索"}；未讀取全文", themes)
        if (investing)
            return Assessment("works", "依 EPUB 簡介暫列：同時討論估值與安全邊際；未讀取全文", listOf("估值與安全邊際"))
        return Assessment("uncertain", "待確認：${clue ?: "簡介線索不足"}；需書介或來源支持，不能僅憑書名／作者定類", themes)
    }
}
