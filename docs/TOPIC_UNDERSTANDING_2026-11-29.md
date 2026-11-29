# 主題理解、分區與每輪八本自動研究

後續更新：完成搜尋但來源不足已改為保存待確認紀錄並繼續下一本，仍計入每輪八本；結構／執行錯誤仍停止。詳見 [來源不足與錯誤處理](TOPIC_RESILIENCE_2026-11-29.md)。下方真實兩次呼叫及失敗描述是修正前觀察。

使用者指出僅以「書名包含科幻」分類過於簡單，要求繼續開發，並指定有對外網路時自動研究、**每輪最多 8 本**。這個要求取代先前「每本都要主動點選」的產品流程；其他付費問答與手動重新查證仍保留逐次確認。

## 分類與證據

- 書架新增「全部線索／主題作品／延伸閱讀／待確認」，保留每頁六本、分類數量、排序、收藏、旋轉與返回。
- 書名命中只列待確認；EPUB subject 可支持暫列作品，簡介可結合敘事、科技假設及人物／社會影響找候選。科幻細分人工智慧與社會、時間與記憶、太空與文明、生命與科技、未來社會。價值投資亦可從簡介中的估值與安全邊際找線索。
- 評論、文學研究、會議與相關科普分入延伸閱讀。作者身分不一致、否定描述或奇幻類型衝突保留待確認，不靠作者名聲直接定類。
- 本機分類是可解釋的規則，不宣稱模型理解全文；規則仍可能誤判。沒有書目線索的作品不保證被找到，可補充 EPUB 書目或搜尋「補入漏掉的書」。沒有完整書名辭典或背景全文掃描。
- 聯網要求核對書名／作者，回傳身分、分區及附來源理由。只有有效的結構化判斷、有 HTTPS 原生引用、且書籍版本一致，才用於「網路來源推測」分區。舊的純文字快取仍能查看，不自動升格成結構化結論。
- 使用者可將書移到主題作品、延伸閱讀、待確認、排除，或恢復自動分類；人工決定優先於本機和網路推測。

## 自動研究

一次性設定位於「更多 → 書靈與費用設定」：啟用 V4、單本書目聯網查證及「同意自動研究」。仍需原有 OpenAI opt-in、Key、支援模型與單價設定。新開關預設關閉，不因升級就替所有使用者同意上傳。

啟用後，進入主題書架或等待 Android 回報 `INTERNET + VALIDATED` 網路時，依序查證待確認候選；每輪最多 **8 本**，不逐本跳確認。只傳每本的主題、書名、作者，不傳 URI、路徑或正文。驗證連線不保證 OpenAI 一定可達；HTTP／認證／解析錯誤、預算限制會停止本輪。

- 每本最多一次搜尋，共用單次／每日／每月預算、每日總請求 20 次、緊急停止及單一請求通道。工具費及 token 計算沿用既有價格設定，估算不是供應商硬上限或帳單。
- 每次進入書架僅啟動一輪。翻頁、排序、重新整理、旋轉或重複網路通知不會額外啟動一輪；再次進入可整理下一輪。
- 已有該版本快取就跳過；發送前保存嘗試紀錄，逾時、錯誤、程序結束後不自動重送相同主題／書籍版本。即使被預算攔下也保守保留嘗試紀錄，使用者可從書籍選單手動重查。
- 離開頁面、停止按鈕、網路失去驗證或緊急停止會取消；已送出請求仍可能計費。成功保存的結果保留，離線可看來源與分類。
- 不在背景常駐研究整個書庫，也不把每輪上限當成必須花完的配額。

## 資料相容性

主庫 schema **4→5**：`topic_decisions.section` 預設 `works` 保留既有人工確認；`topic_research.assessment` 預設空字串，舊回答不自動分類；新增 `topic_attempts` 保存版本嘗試紀錄。原 `books`／`sources`／掃描進度不改，書靈庫仍為 v1。不能直接安裝只支援 schema 4 的舊 APK 降版。

## 驗證命令

```powershell
. .\scripts\use_local_tools.ps1
$env:PATH = "$env:ANDROID_HOME\platform-tools;$env:PATH"
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose_device.ps1
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug --console plain
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\deploy_debug.ps1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class org.kobostyle.launcher.TopicDeviceAcceptanceTest,org.kobostyle.launcher.TopicAutomaticDeviceTest -e skipEnrichment true org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
```

上述自動化裝置測試用隔離 Room／設定、合成書目、假 Key 與模擬 transport，不呼叫真實 API；既有真實回答另做免費快取顯示回歸。接著依使用者本輪自動研究要求，已透過正式 UI 啟用並執行一輪實際館藏，結果如下。原始本機紀錄保存於 `.tools/topic-understanding-20261129/`，私人 DB 與截圖不提交。

## 實際結果

| 驗證 | 結果 |
|---|---|
| 主機完整建置 | 1m 20s，142 tests、0 failures／errors／skipped；Lint 0 errors／68 warnings |
| 傳輸說明文字補充 | 主／測試 APK 重建、8 項 `LibrarianUiTest` 通過，38s；沒有變更請求或分類邏輯 |
| 主題實機驗收 | 4 tests PASS，34.131s；原生持久化、分區／旋轉／大字、實際館藏、模擬自動研究 |
| 八本上限 | 隔離模擬服務：首輪 8 次、下一輪剩餘 2 次，再進入 0 次；各有本機帳本紀錄，不是真實付費 |
| 搜尋效能 | 實際 13,618 本，價值投資 5 本／4,253 ms、科幻 293 本／3,682 ms；各一次樣本，不是 P95 |
| SAF 與原資料 | 11 本樣本可讀，4 個授權保留；本輪 skipEnrichment，沒有新增 EPUB 暫存／解析 |
| 真實自動一輪 | 送出 2 次後停止，非 8 本全成功；第一本保存 `identity=match, section=works` 與 3 個原生引用，第二本未通過完整證據檢查 |
| 舊公開研究回放 | `savedPublicResearchPreviewWithoutNetwork` PASS，6.42s，3 個來源仍可顯示，未建立 API service |
| 安裝套件 | 最終 APK v2 簽章驗證成功，已覆蓋安裝 |

真實一輪前已說明最多八本、沿用單次 USD 0.02 本機估計上限、會傳候選書名／作者／主題。兩筆均收到帶 usage 的回應，記為 `ESTIMATED_WEB`：

- 第一筆 9,113 input／282 output，本機保守記錄 USD 0.017297；保存 3 個來源與結構化分類。
- 第二筆 8,872 input／120 output，本機保守記錄 USD 0.016941；未通過研究證據檢查，未保存為成功研究。
- 合計 **USD 0.034238**，不是供應商帳單。嘗試紀錄恰好 2 筆，沒有重試；保存研究 1 筆。一般 HTTP／tokens 成功不能代表分類證據完整。

初次進度訊息誤將停止畫面描述成「第一本失敗」，核對帳本與研究表後已更正為第一本成功、第二本停止。沒有原始回應可重新解析，因此不把第二本失敗武斷歸因為特定格式或單純找不到書，也沒有為釐清原因重送付費請求。

以唯讀診斷確認同一 Leaf2 BOOX 4.0.2／Android 11；0 失敗。安裝前保存原 APK、主庫／書靈庫與 WAL、非金鑰偏好。模擬驗收後逐列摘要與四份偏好、HOME 完全一致。真實一輪後原 books 13,618／sources 4、spirits 1、packs 1、sections 4、boundaries 1 保留；用量僅多上述兩筆。HOME／閱讀控制／原 AI 偏好不變；費用設定有意啟用 `paid_topic_web`、`auto_topic_web`，價格確認日期更新為 2026-11-29，工具費與預算數值未提高。預設空的 `paid_topics=false`、工具費亦由設定 UI 明確保存。

最終說明文字更新安裝及公開回放後，再核對與真實一輪結束時的摘要完全一致，沒有額外付費呼叫。沒有 root／刷機／更換 HOME／存取 NeoReader 私有資料；不匯出 Key 明文。此版的實體電子紙感受與按鍵仍待使用者確認；沒有重做拔卡或原閱讀器開書測試，沿用較早本日的閱讀器回歸證據。

本機分類與模型判斷都可能有誤，同名書、宣傳性檔名、書目缺漏仍須人工修正。新版供應商回應只觀察這一輪兩次，不能推論所有書籍均可查證；搜尋／引用格式依 [OpenAI 官方工具文件](https://developers.openai.com/api/docs/guides/tools-web-search)處理，缺少有效原生引用不升格成研究證據。

額外命令：

```powershell
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest --tests 'org.kobostyle.launcher.librarian.LibrarianUiTest' lintDebug --console plain
adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#savedPublicResearchPreviewWithoutNetwork' org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose app/build/outputs/apk/debug/app-debug.apk
Get-FileHash app/build/outputs/apk/debug/app-debug.apk -Algorithm SHA256
```

最終 APK SHA-256：`ad06a2cea9c5f761aedaecd43effb44b87f8460a0f016b28b6649f76683ac00a`。本機證據包含 `build-final.log`、`copy-build.log`、`device-tests.txt`、`legacy-preview.txt`、`before/`、`after-mock/`、`after-live-one/`、`final/`；私人資料不提交。

<img src="acceptance-images/20261129-topic-sections-synthetic.png" width="400" alt="合成書庫的主題分區，大字級需向下捲動查看書封">

此圖使用合成書，不是真實私人館藏或真實查證結果；14 本僅因標題含科幻，所以全列待確認。大字級畫面需捲動查看封面。
