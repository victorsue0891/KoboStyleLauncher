# 主題書架 Leaf2 驗收（2026-11-29）

使用者接上 Leaf2 並要求繼續開發與測試。本輪使用既有授權的 ADB 連線；沒有變更 HOME、停用原廠套件、root、刷機或讀取 NeoReader 私有資料庫。使用者另行核准兩次真實 AI 及代點費用確認，已各執行一次，沒有重送。

## 裝置、升級與資料保留

- 唯讀診斷確認一台 authorized Leaf2，BOOX 4.0.2／Android 11／API 30／build 10545、1264×1680、density 300；0 個命令失敗。
- 驗收結束再次執行相同診斷，仍為 0 個失敗，原 HOME／閱讀器能力保留。正式介面已由首頁進入「喵館員 → 主題書架 → 科幻小說」，顯示 293 本／49 頁；測試隔離庫沒有混入正式館藏。
- JDK 17.0.21、既有 Android SDK／Gradle wrapper 可用。先開啟系統設定作為前景，再停止本 App，保存原 APK、library／spirits DB 與 WAL、非金鑰偏好至已忽略的 `.tools/topic-device-20261129/before/`。未讀取或匯出 Key 明文。
- 覆蓋安裝並啟動後，主庫 schema **3→4**。逐列摘要核對：13,618 本書、4 個來源、原有書靈 1、知識包 1／片段 4、章節邊界 1、用量 4 筆與偏好完全一致。預設 HOME 仍為 `org.kobostyle.launcher/.ui.HomeEntry`；原廠桌面保留。
- 此版不能直接降回只支援 schema 3 的 APK。備份與原 APK 是復原證據，不是已驗證的自動降版流程。
- 全部自動驗收後再次停止本 App 並比對：13,618 本書、4 個來源、書靈／知識包／片段／章節邊界逐列完全相同；四份偏好 XML 與 HOME 完全相同。原有四筆用量保留，僅新增核准的 `topic`／`topic_web` 各一筆。新書目補充只寫附加表。

## 實機發現與修正

初版在同一實際館藏搜尋「價值投資」26,088 ms（5 本）、「科幻小說」34,535 ms（293 本）。檢查發現每本書重複建立查詢詞、正規表示式與文字正規化。改為每次查詢只建立一份 matcher／詞彙，每個書目欄位正規化一次，空欄位直接略過；保留英文詞邊界、Unicode 全形轉換、人工排除優先與分批 250 筆讀取。

覆蓋安裝修正後，同館藏搜尋為 **4,212 ms／3,419 ms**，命中數仍為 5／293。這是各一次端到端樣本，不是 P95、峰值記憶體或長期效能保證。每頁最多六本，僅載入當頁書封。

## 自動測試

`TopicDeviceAcceptanceTest` 最終 **OK (3 tests)**，48.33 秒：

| 項目 | 結果與範圍 |
|---|---|
| 實際館藏 | 兩個主題共檢查六頁，11 本樣本可透過 SAF 讀取；未知主題為空，沒有付費 API |
| EPUB 補充 | 兩次測試各 20 本，共 40 本嘗試，36 本成功、4 本 error；不更動原書籍／來源／開啟紀錄，不解析正文 |
| 原生持久化 | 隔離 DB 關閉／重開後收藏、加入／排除、分類復原與研究快取保留；unavailable 下不提供書籍，恢復狀態後重新出現 |
| 介面 | 合成 20 本書的六本分頁、收藏、旋轉／recreate、查看研究、人工確認、字級 1.3、橫向與標準 Page Down 事件通過 |
| 離線快取 | fake transport 禁止網路，查看預存合成研究仍成功；不讀真實 Key、不新增真實 API |

第一輪 UI 測試誤將書封內同名文字當作按鈕；修正測試優先尋找可點選項後全組重跑成功，未略過斷言。四筆 EPUB error 僅表示未成功補充書目，不能據此宣稱原書損壞或不能閱讀；保留既有書目與 ZIP／XML 防禦限制。

主機最終完整建置通過（1m 19s）：**130 tests／0 failures／0 errors／0 skipped**，Lint **0 errors／67 warnings**；增加全形英文與詞邊界回歸，以及真實回答長網址的編號顯示測試，沒有新增相依套件。主 APK v2 簽章驗證成功；測試 APK 另包含顯式 opt-in 的真實 AI 驗收，不會在一般驗收中送出付費請求。

## 閱讀器、人工與真實 AI

- 閱讀器回歸最終 **OK (1 test)**，62.097 秒，包含 EPUB、PDF、chooser 開書與取消不記錄、開啟事件、返回、大字／橫向／旋轉與原離線選書。最終三本均一次返回；逐張核對普通內容翻頁：EPUB **9／10→10／10**、PDF **1／2→2／2**、chooser EPUB **4／10→5／10**。
- 先前輪次曾有 chooser 點選不穩與返回焦點失敗，沒有算成通過。修正測試等 OEM 彈窗位置穩定後點圖示，並識別返回後殘留的 chooser／reader task，必要時多按一次返回；保留失敗斷言。首輪 EPUB 恢復在末頁，不能將結束畫面當翻頁，後續改成先 Page Up 再 Page Down。只調整測試操作，沒有更改 NeoReader 或系統設定。
- 實體電子紙清晰度、殘影與兩個實體按鍵仍待使用者觀察。注入標準按鍵不等於人工按鍵驗收。橫向／大字需捲動查看書架。
- 實際拔插 microSD／撤銷 SAF 本輪尚未執行；已保存授權可讀與隔離 DB 的 unavailable 復原不能替代拔卡測試。
- 真實 AI「科幻小說」延伸詞 **OK (1 test)**：8 個詞，單次請求，使用量 162 input／38 output，帳本 `SUCCESS`，依回報 tokens 計 USD **0.000126**；送出前估 USD 0.000818。
- 公開書目《三體》／劉慈欣的聯網查證 **OK (1 test)**：一次搜尋、3 個原生引用來源；回報 8,749 input／367 output，本機保守帳本 `ESTIMATED_WEB` USD **0.017287**，送出前估 USD 0.015070。估計不是供應商硬上限或實際帳單；兩筆本機合計 USD **0.017413**。
- 只傳主題／公開測試書名與作者，不傳私人館藏、檔案路徑或正文；真實結果保存到隔離庫後重開不觸發 transport、不自動分類。測試完成恢復原付費開關，沒有替使用者常駐開啟新功能。
- 實際回答的 Markdown 長網址影響電子紙閱讀，改為僅將已驗證來源對應的連結顯示成 `[來源 n]`，保留原回答與 HTTPS 來源按鈕。使用剛才保存的公開回答重播 **OK (1 test)**，未建立 API service、沒有第三次付費請求。
- 聯網成功不等於事實全部正確：本次來源為維基百科與百科彙整站，沒有達到優先出版社／圖書館的理想來源；回答也包含書系與單本出版資訊。未將每項敘述視為已核實；UI 持續標示「網路資料推測 · 尚待你核對」，必須人工確認才加入。

2026-11-29 核對[工具價格](https://developers.openai.com/api/docs/pricing)及[模型頁](https://developers.openai.com/api/docs/models/gpt-4.1-mini)：`gpt-4.1-mini` 每百萬輸入／輸出 tokens USD 0.40／1.60，web_search 每次 USD 0.01，加固定 8,000 搜尋內容輸入 tokens 與一般用量。本機記錄為估算，可能高於帳單。官方已標示 Deprecated，列出 2027-01-14 停用日期，後續需規劃模型遷移；本輪不擅自更換模型或多送請求。見[官方時程](https://developers.openai.com/api/docs/deprecations)。

## 重現命令與證據

```powershell
. .\scripts\use_local_tools.ps1
$env:PATH = "$env:ANDROID_HOME\platform-tools;$env:PATH"
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose_device.ps1
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug --console plain
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\deploy_debug.ps1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class org.kobostyle.launcher.TopicDeviceAcceptanceTest org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
# 先公開 P3 程序，再執行開書測試
adb shell am instrument -w -r -e class org.kobostyle.launcher.LibrarianDeviceAcceptanceTest -e openReaders true org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
# 已保存公開測試回答的免費顯示回歸；沒有檔案時跳過，不自行發送 AI
adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#savedPublicResearchPreviewWithoutNetwork' org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose app/build/outputs/apk/debug/app-debug.apk
Get-FileHash app/build/outputs/apk/debug/app-debug.apk -Algorithm SHA256
```

僅限新的付費核准後、確認螢幕資料與費用，才可各呼叫一次（不是一般建置步驟）：

```powershell
adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#approvedVocabularyOnce' -e approvedTopicLive 20261129 org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#approvedWebOnce' -e approvedTopicLive 20261129 org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
```

本機證據：`.tools/topic-device-20261129/`，含診斷、升級摘要、`topic-device-optimized.txt`、`reader-regression*.txt`、`live-vocabulary.txt`、`live-web.txt`、`public-preview.txt`、`final-build-compact.log`。私人資料與 DB 不提交。最終主 APK SHA-256：`d06c50f5ffdacd5b2bcb70238c22d1396746fda708fa86e8d47b5ae7b1fd6f96`。

合成研究截圖明確標示不是真實聯網結果，不能作為真實 OpenAI 成功證據。

## 可分享畫面

只納入合成書與公開測試書目；原始私人館藏截圖與 DB 留在忽略目錄。下列畫面上的圓形按鈕為裝置既有浮動導航。

<img src="acceptance-images/20261129-topic-home.png" width="330" alt="主題書架入口">
<img src="acceptance-images/20261129-topic-synthetic-shelf.png" width="330" alt="合成書庫的大字級主題分頁">
<img src="acceptance-images/20261129-topic-public-research.png" width="330" alt="公開書目三體的真實查證結果快取，顯示精簡來源編號">

第三張是核准真實請求的保存回答，在修正後介面離線重播；不是再次呼叫。前兩張使用隔離合成書庫，不能當作使用者實際藏書。
