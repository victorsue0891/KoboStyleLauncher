package org.kobostyle.launcher.topics

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlinx.coroutines.*
import org.kobostyle.launcher.R

class TopicPanel(context: Context, private val scope: CoroutineScope, private val action: (String, String) -> Unit) : ScrollView(context) {
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(12)) }
    private val images = mutableListOf<Job>()
    private var last: TopicState? = null
    private var status: TextView? = null
    init { isFillViewport = true; overScrollMode = OVER_SCROLL_NEVER; addView(body) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float = 16f) = TextView(context).apply {
        text = value; textSize = size; setTextColor(Color.BLACK); setPadding(0, dp(5), 0, dp(5))
    }
    private fun button(value: String, key: String, arg: String = "", enabled: Boolean = true) = Button(context).apply {
        text = value; textSize = 16f; isAllCaps = false; minHeight = dp(48); minimumWidth = dp(48)
        setTextColor(Color.BLACK); stateListAnimator = null; isEnabled = enabled
        setPadding(dp(6), dp(5), dp(6), dp(5))
        background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(dp(1).coerceAtLeast(1), Color.DKGRAY) }
        setOnClickListener { action(key, arg) }
    }
    private fun row(vararg buttons: Button) {
        val row = LinearLayout(context)
        buttons.forEachIndexed { i, button -> row.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(6) }) }
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }
    fun render(state: TopicState) {
        if (state == last) return
        if (last?.copy(message = "") == state.copy(message = "")) {
            status?.text = state.message; status?.visibility = if (state.message.isBlank()) View.GONE else View.VISIBLE
            last = state; return
        }
        val changedPage = last?.offset != state.offset || last?.section != state.section || last?.shelf?.id != state.shelf?.id || last?.addQuery != state.addQuery || last?.excluded != state.excluded || last?.research?.checkedAt != state.research?.checkedAt
        last = state
        images.forEach { it.cancel() }; images.clear(); body.removeAllViews()
        row(button(if (state.shelf == null) "返回喵館員" else "返回", "back"), button("找主題", "query", enabled = !state.loading))
        body.addView(text(state.shelf?.query?.plus("書架") ?: "墨喵的主題書架", 24f).apply { typeface = Typeface.DEFAULT_BOLD })
        status = text(if (state.loading && state.message.isEmpty()) "正在整理本機書架……" else state.message).also {
            it.visibility = if (it.text.isBlank()) View.GONE else View.VISIBLE; body.addView(it)
        }
        if (state.autoStatus.isNotBlank()) body.addView(text(state.autoStatus, 14f))
        if (state.loading || state.autoRunning) row(button("停止／取消", "cancel"))
        if (state.shelf == null) {
            body.addView(ImageView(context).apply { setImageResource(R.drawable.cat_curious); contentDescription = "墨喵陪你找主題" }, LinearLayout.LayoutParams(dp(110), dp(110)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            body.addView(text("從你的館藏找線索，先逛一整個書架。離線也能找書與收藏。"))
            TopicRules.presets.forEach { row(button(it, "select", it, !state.loading)) }
            body.addView(text("收藏書架", 20f))
            if (state.favorites.isEmpty()) body.addView(text("找到喜歡的主題後，按「收藏書架」。"))
            state.favorites.forEach { row(button(it.query, "select", it.query, !state.loading)) }
            return
        }
        val ready = !state.loading && !state.autoRunning
        state.research?.let { report ->
            body.addView(text("書目研究：${report.title}", 20f))
            val sources = TopicWeb.sources(report.sources)
            val label = if (sources.isEmpty()) "來源不足 · 保留待確認" else "網路資料推測 · 尚待你核對"
            body.addView(text(label + "\n查詢日期：" + java.text.DateFormat.getDateInstance().format(java.util.Date(report.checkedAt)), 14f))
            body.addView(text(TopicWeb.displayText(report.answer, sources)))
            sources.forEachIndexed { index, source -> row(button("來源 ${index + 1}：${source.title}", "source", source.url, ready)) }
            row(button("確認加入主題", "include_research", enabled = ready), button("排除此書", "exclude_research", enabled = ready))
            row(button("改放延伸閱讀", "context_research", enabled = ready), button("保留待確認", "uncertain_research", enabled = ready))
            row(button("重新聯網查證", "research_again", enabled = ready), button("收起研究結果", "close_research", enabled = ready))
        }
        row(button(if (state.shelf.favorite) "取消收藏" else "收藏書架", "favorite", enabled = ready), button("整理書架", "manage", enabled = ready))
        if (state.addQuery == null && !state.excluded) {
            for (group in TopicUnderstanding.sections.entries.chunked(2)) row(*group.map { (key, label) ->
                button("${if (state.section == key) "✓ " else ""}$label ${state.counts[key] ?: 0}", "section", key, ready)
            }.toTypedArray())
            body.addView(text("主題作品依書目或來源暫列；延伸閱讀收錄評論與知識介紹。書名／作者單一線索保留待確認。", 14f))
            row(button("排序：" + when (state.sort) { "title" -> "書名"; "opened" -> "上次開啟"; else -> "相關程度" }, "sort", enabled = ready),
                button("補入漏掉的書", "add", enabled = ready))
            body.addView(text(if (state.confirmed) "篩選：只看我確認的" else if (state.related) "線索：含可能相關" else "線索：只看直接線索", 14f))
            if (state.shelf.aiTerms.isNotBlank()) {
                body.addView(text("AI 延伸詞：${state.shelf.aiTerms.replace('\n', '、')}。僅作搜尋線索，未確認分類。", 14f))
            }
        } else body.addView(text(if (state.excluded) "已排除的書籍" else "補入書籍：${state.addQuery}"))
        body.addView(text("${state.total} 本 · 第 ${if (state.total == 0) 0 else state.offset / 6 + 1} / ${(state.total + 5) / 6} 頁", 18f))
        body.addView(text("依書目與你的分類整理；不表示已讀過全文。點書查看依據、閱讀或修正。", 14f))
        row(button("上一頁", "previous", enabled = ready && state.offset > 0), button("下一頁", "next", enabled = ready && state.offset + 6 < state.total))
        if (state.cards.isEmpty() && ready) body.addView(text("暫時找不到符合的書。可補充 EPUB 書目、改用更明確的主題，或從「補入漏掉的書」搜尋書名／作者。"))
        val columns = if (resources.configuration.screenWidthDp / resources.configuration.fontScale >= 560) 3 else 2
        for (group in state.cards.chunked(columns)) {
            val tiles = LinearLayout(context)
            for (card in group) {
                val tile = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(5), dp(8), dp(5), dp(10)) }
                val cover = FrameLayout(context).apply { background = GradientDrawable().apply { setColor(Color.WHITE); setStroke(dp(1), Color.DKGRAY) } }
                val fallback = text(card.hit.title).apply { gravity = Gravity.CENTER; maxLines = 5; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(6), dp(6), dp(6), dp(6)) }
                cover.addView(fallback, FrameLayout.LayoutParams(-1, -1))
                val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
                cover.addView(image, FrameLayout.LayoutParams(-1, -1))
                cover.contentDescription = card.hit.title + " · 查看書籍與分類依據"; cover.isFocusable = true
                cover.setOnClickListener { if (ready) action("book", card.book.identity) }
                tile.addView(cover, LinearLayout.LayoutParams(-1, dp(135)))
                card.book.coverPath?.let { path -> images += scope.launch {
                    val bitmap = withContext(Dispatchers.IO) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, bounds)
                        var sample = 1; while (bounds.outWidth / sample > 480 || bounds.outHeight / sample > 640) sample *= 2
                        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                    if (bitmap != null) { fallback.visibility = View.GONE; image.setImageBitmap(bitmap) }
                } }
                tile.addView(button(card.hit.title, "book", card.book.identity, ready).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; contentDescription = card.hit.title })
                tile.addView(text(card.book.author.ifBlank { "作者未提供" }, 14f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                tile.addView(text((TopicUnderstanding.sections[card.hit.section] ?: "待確認") +
                    if (card.hit.facets.isEmpty()) "" else " · " + card.hit.facets.joinToString("／"), 14f).apply { typeface = Typeface.DEFAULT_BOLD })
                tile.addView(text(card.hit.reason, 14f))
                tiles.addView(tile, LinearLayout.LayoutParams(0, -2, 1f))
            }
            repeat(columns - group.size) { tiles.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            body.addView(tiles)
        }
        row(button("上一頁", "previous", enabled = ready && state.offset > 0), button("下一頁", "next", enabled = ready && state.offset + 6 < state.total))
        if (changedPage) post { scrollTo(0, 0) }
    }
    fun turn(direction: Int) {
        if (canScrollVertically(direction)) scrollBy(0, direction * (height * .85f).toInt())
        else action(if (direction > 0) "next" else "previous", "")
    }
    override fun onDetachedFromWindow() { images.forEach { it.cancel() }; images.clear(); super.onDetachedFromWindow() }
}
