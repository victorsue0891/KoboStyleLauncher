package org.kobostyle.launcher.librarian

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlinx.coroutines.*
import org.kobostyle.launcher.R

class DiscoveryPanel(context: Context, private val scope: CoroutineScope,
    private val action: (String, String) -> Unit) : ScrollView(context) {
    private val body = vertical()
    private val images = mutableListOf<Job>()
    private var previous: DeskState? = null
    private val columns get() = when {
        resources.configuration.screenWidthDp / resources.configuration.fontScale >= 435 -> 3
        resources.configuration.screenWidthDp / resources.configuration.fontScale >= 315 -> 2
        else -> 1
    }
    init {
        overScrollMode = OVER_SCROLL_NEVER
        body.setPadding(dp(20),dp(6),dp(20),dp(12))
        addView(body)
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun vertical() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun frame(fill: Int = Color.WHITE) = GradientDrawable().apply {
        setColor(fill); setStroke(dp(1).coerceAtLeast(1),Color.BLACK)
    }
    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
        text = value; setTextColor(Color.BLACK); textSize = size; includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0,dp(3),0,dp(3))
    }
    private fun button(value: String, event: String, arg: String = "", plain: Boolean = false) = Button(context).apply {
        isAllCaps = false; text = value; textSize = 16f; setTextColor(Color.BLACK)
        minHeight = dp(48); minimumWidth = dp(48); stateListAnimator = null
        background = if (plain) null else frame()
        setPadding(dp(6),dp(5),dp(6),dp(5))
        setOnClickListener { action(event,arg) }
    }
    private fun row(vararg views: View, slots: Int = views.size) {
        val layout = LinearLayout(context).apply { gravity = Gravity.TOP }
        repeat(slots) { i ->
            layout.addView(views.getOrNull(i) ?: View(context), LinearLayout.LayoutParams(0,-2,1f).apply {
                if (i != 0) marginStart = dp(10)
            })
        }
        body.addView(layout,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(7) })
    }
    private fun header(title: String, vararg buttons: Button) {
        val h = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        h.addView(label(title,20f,true),LinearLayout.LayoutParams(0,-2,1f))
        buttons.forEach { h.addView(it) }
        body.addView(h)
    }
    private fun tile(card: DeskCard, today: Boolean, liked: Boolean): View {
        val book = card.book
        val s = card.suggestion
        val layout = vertical()
        if (today) layout.addView(label(s.label,16f,true).apply { gravity = Gravity.CENTER })
        val cover = FrameLayout(context).apply {
            background = frame()
            contentDescription = "開始閱讀「" + s.item.title + "」"
            isFocusable = true
            setOnClickListener { action("read",book.identity) }
        }
        val fallback = vertical().apply {
            gravity = Gravity.CENTER
            background = frame()
            setPadding(dp(8),dp(4),dp(8),dp(4))
            addView(label(s.item.title,if (today) 18f else 16f,true).apply {
                gravity = Gravity.CENTER; maxLines = 4; ellipsize = TextUtils.TruncateAt.END
            })
            addView(View(context).apply { setBackgroundColor(Color.BLACK) },LinearLayout.LayoutParams(dp(24),dp(1)).apply {
                topMargin = dp(6); bottomMargin = dp(6)
            })
            addView(label(s.item.author.ifBlank { s.item.category.ifBlank { "藏書" } },14f).apply {
                gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
        }
        cover.addView(fallback,FrameLayout.LayoutParams(-1,-1).apply { setMargins(dp(4),dp(4),dp(4),dp(4)) })
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        cover.addView(image,FrameLayout.LayoutParams(-1,-1))
        book.coverPath?.let { path ->
            images += scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    if (java.io.File(path).isFile) BitmapFactory.decodeFile(path) else null
                }
                if (bitmap != null) { fallback.visibility = GONE; image.setImageBitmap(bitmap) }
            }
        }
        layout.addView(cover,LinearLayout.LayoutParams(-1,dp(if (today) 164 else 138)))
        val reason = if (today) s.reason else s.item.title
        if (today && book.coverPath != null) layout.addView(label(s.item.title,15f,true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
        })
        layout.addView(button((if (liked) "♥ " else "") + reason + "  ⋯","details",book.identity,true).apply {
            textSize = 14f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            contentDescription = s.item.title + "，更多選項"
        })
        return layout
    }
    private fun cards(s: DeskState, today: Boolean) {
        s.cards.chunked(columns).forEach { group ->
            row(*group.map { tile(it,today,it.book.identity in s.liked) }.toTypedArray(), slots = columns)
        }
    }
    private fun shelves(s: DeskState, limit: Int) {
        s.weekly?.let { week ->
            val name = if (s.ai) "本週 AI 書展" else "本週書展"
            row(button(name + "　" + week.title.removePrefix("本週讀讀 · ") + "　›","weekly").apply {
                background = frame(Color.rgb(240,240,240)); typeface = Typeface.DEFAULT_BOLD
            })
        }
        val width = minOf(2,columns)
        s.groups.take(limit).chunked(width).forEach { pair ->
            row(*pair.map { group ->
                button(group.title + "   " + group.books.size + " 本","group",group.title).apply {
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                }
            }.toTypedArray(), slots = width)
        }
    }
    fun render(s: DeskState) {
        if (previous == s) return
        val reset = previous?.page != s.page || previous?.offset != s.offset || previous?.title != s.title
        previous = s
        images.forEach { it.cancel() }; images.clear()
        body.removeAllViews()
        when (s.page) {
            DeskPage.TODAY -> {
                val h = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                h.addView(ImageView(context).apply {
                    setImageResource(if (s.loading) R.drawable.cat_thinking else R.drawable.cat_recommend)
                    contentDescription = "墨喵"
                },LinearLayout.LayoutParams(dp(74),dp(74)))
                val intro = vertical()
                intro.addView(label("今日選書",24f,true))
                val line = if (s.loading) "正在整理藏書……" else
                    (if (s.connected) "已連網" else "離線") + "  ·  " + s.count + " 本館藏"
                intro.addView(label(line,14f))
                h.addView(intro,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart = dp(10) })
                h.addView(button("換一批 ↻","shuffle",plain = true).apply { isEnabled = !s.loading && s.count > 0 })
                body.addView(h)
                if (s.cards.isEmpty() && !s.loading) {
                    body.addView(label(if (s.count == 0) "還沒有可推薦的藏書，先加入一本書吧。" else "暫時找不到可讀的新選擇，請確認記憶卡或調整偏好。",17f))
                    row(button("前往書庫","library"),button("重新整理","reload"))
                } else cards(s,true)
                row(button("盲盒選書","blind").apply { isEnabled = !s.loading && s.count > 0 },
                    button("我今天想看……","query").apply { isEnabled = !s.loading && s.count > 0 })
                header("主題書架",button("全部書架 ›","all",plain = true).apply { isEnabled = !s.loading })
                shelves(s,4)
                row(button("進階選書","guide",plain = true),button("選書偏好","preferences",plain = true))
            }
            DeskPage.ALL -> {
                header("墨喵的書架",button("返回","back"))
                row(button("想看什麼？","query"),button("收藏與研究","topics"))
                body.addView(label("依館藏書目整理，一本書可以同時出現在不同主題。",15f))
                shelves(s,Int.MAX_VALUE)
                if (s.groups.isEmpty()) body.addView(label("相同線索累積到兩本後，這裡會自動出現主題。",16f))
            }
            DeskPage.BLIND -> {
                header("盲盒選書",button("返回","back"))
                body.addView(ImageView(context).apply { setImageResource(R.drawable.cat_curious) },LinearLayout.LayoutParams(-1,dp(145)))
                s.cards.firstOrNull()?.let {
                    body.addView(label(it.suggestion.reason,17f).apply { gravity = Gravity.CENTER })
                    body.addView(tile(it,false,it.book.identity in s.liked),LinearLayout.LayoutParams(dp(210),-2).apply { gravity = Gravity.CENTER_HORIZONTAL })
                    row(button("開始閱讀","read",it.book.identity),button("再抽一本","blind"))
                } ?: body.addView(label("沒有其他可推薦的書，試試調整選書偏好。",17f))
            }
            DeskPage.SEARCH, DeskPage.GROUP -> {
                header(s.title,button("返回","back"))
                val pages = (s.total + 5) / 6
                body.addView(label(s.total.toString() + " 本" + (if (pages>0) "  ·  第 " + (s.offset/6+1) + " / " + pages + " 頁" else "") +
                    "  ·  依書目線索推薦",15f))
                if (s.page == DeskPage.SEARCH && !s.connected) body.addView(label("離線 · 使用本機書目與已保存的線索",14f))
                if (s.total == 0) body.addView(label("找不到相關書籍，試試書名、作者或另一種說法。",17f))
                cards(s,false)
                row(button("上一頁","prev").apply { isEnabled = !s.loading && s.offset > 0 },
                    button("重新找書","query"), button("下一頁","next").apply { isEnabled = !s.loading && s.offset+6 < s.total })
                if (s.title.length <= 80) row(button("進階主題搜尋與查證","research",s.title,true))
            }
        }
        if (s.note.isNotBlank()) body.addView(label(s.note,15f))
        if (reset) post { scrollTo(0,0) }
    }
    fun turn(direction: Int) {
        if (canScrollVertically(direction)) scrollBy(0,direction * height * 9 / 10)
        else action(if (direction>0) "next" else "prev","")
    }
    override fun onDetachedFromWindow() { images.forEach { it.cancel() }; images.clear(); super.onDetachedFromWindow() }
}
