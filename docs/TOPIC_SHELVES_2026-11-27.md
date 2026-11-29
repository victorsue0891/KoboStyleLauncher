# 主題書架與單本聯網查證（2026-11-27）

後續更新：2026-11-29 已完成 Leaf2 升級與本輪自動驗收、兩次核准真實 AI；最新結果見 [實機報告](TOPIC_DEVICE_2026-11-29.md)。以下保留 11-27 主機開發時的觀察與操作方式。

本輪依使用者要求先完成電腦端開發；Leaf2 未連接，沒有執行 ADB、安裝 APK、讀取裝置 Key 或呼叫真實付費 API。歷史裝置報告不能當作這版的實機驗收。

## 操作方式

1. 「喵館員 → 主題書架」，選「價值投資」「科幻小說」或「找主題」輸入 1–80 字。
2. 從完整本機索引比對，每頁六本，可捲動、翻頁、依相關程度／書名／上次開啟排序。不是原推薦流程的 20 本候選或三本推薦卡。
3. 「收藏書架」保存主題；新書匯入後可用「整理書架 → 重新整理館藏結果」重查。
4. 點書可開始閱讀、確認屬於主題、排除、恢復自動分類，或聯網研究。分類修正只影響這個主題，保存後重啟仍在。
5. 漏掉的書可從「補入漏掉的書」以書名／作者搜尋，再加入主題；「整理書架 → 已排除的書」可恢復被排除的書。

直接線索、可能相關、AI 延伸線索、使用者確認各有明確標示。書名相符不表示讀過正文；作者姓名本身不作主題證明。沒有結果時不拿無關書籍補滿。沿用既有規則排除已知驗收資料夾與索引已標示不可用的書；實際能否開啟仍在開書時透過 SAF 檢查。

## 本機書目與離線範圍

- 主題、收藏、分類修正與已保存研究報告可離線查看。翻頁／返回不呼叫 AI。
- 候選來源依序為人工決定、EPUB subject、書名、檔名分類、簡介與延伸詞。排除決定優先於任何自動線索。
- 一般新書掃描會保存 OPF subject／description；既有未變更書籍不強制全庫重掃。「整理書架 → 補充 EPUB 書目」每次最多整理 20 本，純本機、可取消、下次繼續。
- 為讀取 ZIP，會將單本已授權 EPUB 暫存到 App cache，完成或一般取消後刪除；只解析 OPF 書目，不解析正文或讀取封面。保留既有 ZIP／XML 大小、深度、DOCTYPE 與路徑限制。主題最多 20 條／合計 1,000 字；簡介去 HTML 後最多 3,000 字。
- 以檔案修改時間與大小比對快取；同一版本解析失敗會記錄 error，避免每次整理卡在同一壞檔。沒有強制重試未變更錯誤檔的入口；檔案版本改變後可再次整理。provider 阻塞時取消可能延遲；程序遭終止的暫存可能留待系統清 cache。
- PDF 尚無內文／線上自動分類；不作 OCR。一般自訂主題離線為字詞比對，不保證理解整句自然語言；可選用 AI 延伸主題。

## 選用 AI 與網路研究

「AI 延伸主題」只送出輸入的主題，取得最多八個同義／延伸詞，再在本機查書。回應只能是經驗證的文字資料；不執行模型產生的 SQL、工具或 Intent。

「網路研究／查看已保存的來源」針對**使用者選取的一本本機書**，使用 Responses API 的 `web_search`。請求只含主題、書名與作者，不含 URI、檔案路徑、其他館藏、正文或知識包。提示優先查出版社、作者、圖書館等來源，核對同名書與作者，說明相關性及不確定性；不保證一定找到可靠書介。

- 網路研究固定使用 `gpt-4.1-mini`，`max_tool_calls=1`、`tool_choice=required`、`max_output_tokens=900`、`store=false`，不自動重試。此參數限制工具呼叫次數，不宣稱一次工具內部只會有一個搜尋查詢。
- 須有一次 completed 的搜尋工具輸出、完整回答及原生 URL 引用，才存成研究結果。沒有來源／未完成／不認識的工具輸出會拒絕保存。來源按鈕只接受基本驗證的公開 HTTPS URL；實際文章內容與書目正確性仍需核對。
- 研究結果標示「網路資料推測」，附來源及日期；**不自動加入書架**。使用者可確認加入或排除。此輪未做背景逐本研究，也不把網路找到、但本機沒有的書加入館藏。
- 本機以主題、書籍 ID 及檔案／書目版本保存報告；再查看相同版本直接使用快取。手動「重新聯網查證」需再次費用確認。書籍版本變更後不沿用舊報告。
- 啟用方式：喵館員 AI 設定先啟用 OpenAI 並在裝置保存 Key；「書靈與費用設定」啟用 V4、個別勾選 AI 延伸／單本聯網查證，核對模型單價。兩個新付費開關預設關閉，沿用 Keystore 加密與共用請求 gateway。
- 共用單次／日／月預算、每日最多 20 次、單一付費請求、緊急停止與逐次確認；取消／結果未知不自動重送。這些為本機限制，不能代替供應商帳務限制。

2026-11-27 查閱的官方價格：非 preview web search 工具 USD 10／1,000 次（每次 0.01），`gpt-4.1-mini` 另按每次固定 8,000 個搜尋內容輸入 tokens 計費，並加模型本身用量。確認框包含工具費、搜尋 tokens、會傳送的三個欄位。工具單價可手動更新，沒有背景查價。

搜尋帳本標示 `ESTIMATED_WEB`：保守保留預覽額度，或使用實際回報 tokens 再加搜尋內容估算與工具費的較高值；可能重複估入部分搜尋 tokens，**不是精確帳單**。HTTP 錯誤、取消或無 usage 為 `UNKNOWN_BILLING`，保留額度。來源驗證失敗不代表供應商沒有計費。

依據：[官方搜尋工具文件](https://developers.openai.com/api/docs/guides/tools-web-search)、[Responses 建立參數](https://developers.openai.com/api/reference/resources/responses/methods/create)、[官方價格](https://developers.openai.com/api/docs/pricing)。模型可用性、配額、真實引用格式及費用仍待明確核准的實際 API 驗收；本輪只使用 fake transport。

## 資料相容性

主書庫 Room schema **3→4** 新增 `topic_shelves`、`topic_decisions`、`topic_metadata`、`topic_research` 四個附加表，不改既有 Book 欄位、來源、掃描 checkpoint 或開啟時間。獨立 `spirits.db` 維持 v1。schema 1→4 亦經完整 migration 鏈測試，沒有 destructive migration。

不能直接降回只認得 schema 3 的舊 APK。停用 AI／V4 不會移除書架資料；可返回原有書庫閱讀，桌面復原路徑見 [RECOVERY](RECOVERY.md)。未改 HOME、NeoReader 或 Android 系統設定。

## 主機驗證

使用目前專案已有的 JDK 17、Android SDK 與 Gradle wrapper：

```powershell
. .\scripts\use_local_tools.ps1
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug --console plain
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose app/build/outputs/apk/debug/app-debug.apk
```

本輪新增覆蓋：兩萬筆館藏命中尾端書籍／六本分頁、分類與收藏持久化、來源失效／舊 metadata、人工排除優先、未知主題空結果、schema 3→4 保留原資料、EPUB 防禦解析與簡介、AI 結構驗證、一次工具限制、離線零呼叫、費用／取消／預算、研究快取與版本失效、取消不存半成品、實際 Activity 導覽／自訂主題／作者補入／旋轉／排除復原。

最終結果：128 tests／0 failures／0 errors／0 skipped，Lint 0 errors／67 warnings，兩份 APK 建置成功、主 APK v2 簽章驗證通過。20,000 筆合成館藏單次搜尋 844 ms；不是 Leaf2 效能數值。完整結果與 APK hash 見 [TEST_PLAN](TEST_PLAN.md)。本機 log：`.tools/topic-shelves-20261127/`；測試報告：`app/build/reports/tests/testDebugUnitTest/index.html`。原既有 GatewayTest 取消／復原測試混用了當天與固定 2026-11-25 日期，本輪統一假時鐘，避免因日期推進錯誤觸發 clock_changed；沒有放寬正式時鐘防護。新增 bundled SQLite 測試使用與既有測試相同的 Robolectric native 配置，避免 Windows DLL 被兩個 classloader 重複載入。

主機合成資料預覽由 UI 測試輸出到 `app/build/reports/librarian-preview/topic-home.png`、`topic-shelf.png`、`topic-excluded.png`；不是 Leaf2 截圖，不證明電子紙清晰度、刷新或按鍵表現。

## 接機後的待驗程序（尚未執行）

1. 使用者連線授權後執行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose_device.ps1`；先確認當下裝置與既有 HOME，保留去識別化結果。
2. 依既有驗收方式備份本 App 的資料與設定至忽略的本機路徑，記錄 books／sources／開啟時間／書靈／帳本摘要；不讀取 Key 明文或其他 App 私有資料。完成後再用 `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\deploy_debug.ps1` 覆蓋安裝。
3. 核對 schema 4 升級、原書與來源／開啟時間／HOME 未變。以合成書或使用者選定的書驗證兩個預設主題、空主題、六本分頁、收藏、補入、排除／復原、旋轉、程序重啟與實體鍵；量測真實大書庫耗時及 RAM。
4. 手動整理 20 本 EPUB 書目；測取消、返回、SAF 失效與 SD 遺失。斷網只測本機功能及已保存研究快取；不藉 ADB 修改系統網路設定。
5. 開書前重述 [P3 逐步程序](P3_PROCEDURE.md)，使用一份已授權的合成 EPUB／PDF，透過既有 ACTION_VIEW 開啟／返回，並驗證 chooser。
6. 真實 AI 另顯示確切書名／作者／主題、資料傳送範圍及本機估計費用，取得新的明確核准與裝置 UI 確認後，最多各一次延伸與聯網查證；以前兩次書靈測試授權已用完。查驗來源是否對應該書、快取零新增請求、分類不自動改動。不得把 mock 成功說成真實 API 成功。
7. 請使用者觀察字體、灰階、殘影與刷新；本輪不重新選取 HOME。
