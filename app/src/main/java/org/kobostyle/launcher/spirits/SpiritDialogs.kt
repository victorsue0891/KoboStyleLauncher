package org.kobostyle.launcher.spirits

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import kotlin.coroutines.resume

object SpiritDialogs {
    fun usage(activity: ComponentActivity, runtime: SpiritRuntime) {
        activity.lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    val day = LocalDate.now().toString(); val dao = runtime.database.dao()
                    "今日已記錄／保留：${usd(dao.dayCost(day))}\n本月已記錄／保留：${usd(dao.monthCost(day.take(7)))}\n\n" +
                        dao.latestUsage().joinToString("\n\n") { "${it.day} · ${it.action} · ${it.model}\n${it.status} · ${usd(it.chargedMicros)}\n輸入 ${it.inputTokens}／輸出 ${it.outputTokens} tokens" }
                } catch (_: Exception) { "暫時無法讀取用量紀錄。" }
            }
            val label = TextView(activity).apply { this.text = "$text\n\nUNKNOWN_BILLING 表示結果不明，保守保留估計額度。ESTIMATED_WEB 包含保守估計的搜尋工具費及搜尋內容 tokens，可能高於帳單。這是本機紀錄，不是供應商帳單，也不包含其他裝置或舊版請求。"; textSize = 17f; setPadding(24, 16, 24, 16) }
            AlertDialog.Builder(activity).setTitle("AI 用量紀錄").setView(ScrollView(activity).apply { addView(label) }).setPositiveButton("關閉", null).show()
        }
    }
    fun usd(micros: Long) = String.format(Locale.US, "USD %.6f", micros / 1_000_000.0)
    suspend fun confirm(activity: ComponentActivity, preview: CostPreview): Boolean = withContext(Dispatchers.Main) {
        if (activity.isFinishing || activity.isDestroyed) return@withContext false
        suspendCancellableCoroutine { continuation ->
            fun done(value: Boolean) { if (continuation.isActive) continuation.resume(value) }
            val dialog = AlertDialog.Builder(activity).setTitle("確認這次 AI 請求")
                .setMessage("${preview.model}\n本機估計：${usd(preview.estimatedMicros)}\n輸入採保守估算 ${preview.estimatedInput} tokens；輸出最多 ${preview.maxOutput} tokens。\n單價確認日：${preview.priceDate}\n" +
                    (if (preview.toolMicros > 0) "含一次搜尋工具費 ${usd(preview.toolMicros)}，以及 8,000 個搜尋內容輸入 tokens 的估算。\n" else "") +
                    "\n${preview.disclosure}\n\n費用是估計，不是帳單或供應商硬上限；逾時也可能已扣款。")
                .setNegativeButton("取消") { _, _ -> done(false) }
                .setPositiveButton("同意，送出一次") { _, _ -> done(true) }
                .setOnCancelListener { done(false) }.create()
            dialog.setOnDismissListener { done(false) }
            continuation.invokeOnCancellation { activity.runOnUiThread { dialog.dismiss() } }
            dialog.show()
        }
    }
    fun settings(activity: ComponentActivity, runtime: SpiritRuntime, model: String, changed: () -> Unit) {
        val prefs = runtime.settings
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 16, 28, 16) }
        fun label(text: String) { body.addView(TextView(activity).apply { this.text = text; textSize = 17f }) }
        fun check(text: String, value: Boolean) = CheckBox(activity).apply { this.text = text; textSize = 17f; minHeight = (48 * resources.displayMetrics.density).toInt(); isChecked = value; body.addView(this) }
        fun input(text: String, value: String): EditText {
            label(text)
            return EditText(activity).apply { setSingleLine(true); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(value); body.addView(this) }
        }
        val enabled = check("啟用 V4 書靈與分頁書庫", prefs.enabled)
        val paid = check("允許書靈付費問答／人格精修（每次另行確認）", prefs.paidSpirits)
        val topics = check("允許主題書架 AI 延伸詞（只傳主題，每次另行確認）", prefs.paidTopics)
        val topicWeb = check("允許單本書目聯網查證（傳送主題、書名與作者，每次另行確認）", prefs.paidTopicWeb)
        val autoTopicWeb = check("同意自動研究：進入主題書架且有網路時，每輪最多 8 本，不逐次詢問", prefs.autoTopicWeb)
        label("自動研究會把待確認書籍的主題、書名與作者傳給 OpenAI 及搜尋服務，不傳全文或路徑。每輪最多 8 次付費搜尋，受單次／每日／每月預算與每日 20 次總請求限制；實際帳單可能不同。已有快取不重查，失敗不自動重試，離開書架即停止。需同時開啟單本查證；取消此勾選可恢復逐本確認。")
        val autoFind = check("同意「想看什麼」連網時自動用 AI 找書", prefs.autoFind)
        label("只傳你送出的找書需求，每次新需求最多一次付費請求。離線時先用本機搜尋，停留在結果頁時連線恢復會自動補充。重複需求優先使用本機快取，受共用預算與緊急停止限制。")
        val weekly = check("同意每週 AI 策展（預設關閉）", prefs.weeklyCuration)
        label("進入喵館員時若已連網，每週最多自動請求一次。只傳預設主題名稱及本數給 OpenAI，讓它搭配主題、命名本週書展。需啟用 V4、OpenAI 與單價設定，受共用預算和緊急停止限制。離線時仍有本機書展。")
        val stopped = check("緊急停止所有 AI（包含原有推薦）", prefs.stopped)
        stopped.setOnCheckedChangeListener { _, value -> if (value) runtime.gateway.stop() }
        label("免費 Lite 與匯入不呼叫 AI。付費功能還需要在喵館員 AI 設定啟用 OpenAI 並保存 Key。啟動、翻頁、掃描不會孵化或轉換任何書籍。停用 V4 會保留資料並回到原功能。")
        val budget = prefs.budget(); val price = prefs.price(model)
        fun money(v: Long) = BigDecimal.valueOf(v, 6).toPlainString()
        val day = input("每日預算 USD", money(budget.daily)); val month = input("每月預算 USD", money(budget.monthly)); val single = input("單次估計上限 USD", money(budget.single))
        label("模型：$model。請自行核對供應商單價；留空時費用未知，V4 付費請求將被拒絕。沒有背景價格更新。")
        val incoming = input("每百萬輸入 tokens 的 USD 單價", price?.let { money(it.input) }.orEmpty())
        val outgoing = input("每百萬輸出 tokens 的 USD 單價", price?.let { money(it.output) }.orEmpty())
        label("聯網查證目前使用 gpt-4.1-mini，每次最多一次搜尋。官方 2026-11-27 價格：工具每次 USD 0.01，另計 8,000 個搜尋內容輸入 tokens；請核對價格後啟用。")
        val webFee = input("網路搜尋工具每次 USD 單價", money(prefs.webToolMicros))
        label("本機預算不是供應商帳務硬限制。可於 OpenAI Project Limits 設定平台提供的限制；清除 App 資料會清除本機帳本。已送出而結果不明的請求保留估計額度，不自動重試。")
        val dialog = AlertDialog.Builder(activity).setTitle("書靈與費用設定").setView(ScrollView(activity).apply { addView(body) })
            .setNegativeButton("關閉", null).setPositiveButton("儲存", null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            try {
                fun amount(text: EditText) = BigDecimal(text.text.toString()).movePointRight(6).longValueExact()
                val value = Budget(amount(day), amount(month), amount(single))
                require(value.daily in 1..100_000_000 && value.monthly in 1..1_000_000_000 && value.single in 1..value.daily)
                val p = if (incoming.text.isNotBlank() || outgoing.text.isNotBlank()) Price(amount(incoming), amount(outgoing), LocalDate.now().toString()) else null
                if (p != null) require(p.input in 0..100_000_000 && p.output in 0..100_000_000)
                val toolPrice = amount(webFee); require(toolPrice in 1..1_000_000)
                prefs.saveBudget(value); if (p != null) prefs.savePrice(model, p) else prefs.clearPrice()
                prefs.webToolMicros = toolPrice
                prefs.enabled = enabled.isChecked; prefs.paidSpirits = paid.isChecked; prefs.paidTopics = topics.isChecked; prefs.paidTopicWeb = topicWeb.isChecked; prefs.stopped = stopped.isChecked
                prefs.autoTopicWeb = autoTopicWeb.isChecked
                prefs.weeklyCuration = weekly.isChecked
                prefs.autoFind = autoFind.isChecked
                changed(); dialog.dismiss()
            } catch (_: Exception) { Toast.makeText(activity, "請輸入有效且在範圍內的 USD 金額（最多六位小數）。", Toast.LENGTH_LONG).show() }
        } }
        dialog.show()
    }
    fun failure(reason: String): String = when (reason) {
        "web_model" -> "書目聯網查證目前支援 gpt-4.1-mini，請先在喵館員 AI 設定選擇此模型並確認單價。"
        "web_evidence" -> "沒有取得完整搜尋與來源證據，未保存為研究結果。可能有同名書或資料不足；不會自動重試。已送出的請求可能計費。"
        "web_incomplete" -> "服務未完成回應，未保存研究（web_incomplete）。不會自動重試；已送出的請求可能計費。"
        "web_search" -> "搜尋執行紀錄不完整或超出一次限制（web_search）。不會自動重試；已送出的請求可能計費。"
        "web_format" -> "回應格式無法辨識（web_format）。未保存研究，不會自動重試；已送出的請求可能計費。"
        "web_assessment" -> "書目分類格式不符合規則（web_assessment）。未保存研究，不會自動重試；已送出的請求可能計費。"
        "web_refusal" -> "服務拒絕此查詢（web_refusal）。未保存研究，不會自動重試；已送出的請求可能計費。"
        "stopped" -> "所有 AI 已緊急停止；仍可離線閱讀。"
        "unknown_price" -> "費用未知，未送出。請先在書靈與費用設定確認此模型單價。"
        "budget" -> "已達本機次數或估計費用上限，未送出。"
        "busy", "duplicate" -> "已有相同或其他 AI 請求處理中，未重複送出。"
        "clock_changed" -> "裝置日期早於既有用量紀錄，暫停付費請求。"
        "cancelled", "settings_changed" -> "已取消，或設定已變更。"
        "disabled" -> "此項 AI 功能未啟用。請檢查喵館員 AI 與書靈／費用設定；仍可使用離線資料。"
        "no_key" -> "尚未設定 API Key。"
        "offline" -> "目前沒有網際網路連線；未送出 AI 請求。"
        "input_limit" -> "內容超過本次限制，請縮短問題或片段。"
        else -> "暫時無法完成，請稍後手動重試；已送出的請求可能已計費。"
    }
}
