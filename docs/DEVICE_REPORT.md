# P0 裝置與環境報告

## 2026-12-18 喵館員與休眠圖

本次實機為 Leaf2，Android 11，原廠韌體 4.0.2，1264 × 1680，300 dpi。已授權單台裝置。安裝使用 adb install -r，原廠桌面仍可開啟，KoboStyle HomeEntry 仍為預設。未變更系統權限、預設桌面或核心設定。

- 記憶體報告的 ZRAM 摘要為實體 107,068 KiB、交換已用 454,932 KiB、交換總量 1,572,860 KiB。稍後實體 154,132 KiB、交換已用 581,632 KiB，總量相同。原廠已啟用壓縮交換，不另裝應用或修改核心。這些數字是兩個時間點的占用量，未測得速度增幅。OEM 拒絕讀取 /proc/swaps、/sys/block/zram0 下的 disksize、mm_stat、comp_algorithm，無法確認壓縮演算法。診斷腳本採用 dumpsys meminfo 的 ZRAM 摘要，不保留程序表。
- 本機索引 14,975 筆，排除已知驗收資料等後可推薦 14,950 筆。自動產生 38 組書架，真實館藏兩次測試讀取及分組各耗時 4,482 和 4,499 ms。今日三本、換一批、盲盒共七次抽樣均能開啟唯讀描述符。科幻小說 702 本、價值投資 11 本為線索候選數，未逐本查證。實機字體倍率 1.3，調整後今日三本可同列顯示。
- 經使用者同意在裝置以 gpt-4.1-mini 呼叫兩次 Responses API，策展和找書各回傳 HTTP 200。只傳預設主題與本數、指定的「星艦探險」需求。策展兩個主題、18 本，找書 8 個延伸詞、10 本匹配。帳本依 usage 和裝置單價推算分別為 USD 0.000294 與 USD 0.000143，合計 USD 0.000437。測試使用獨立同意開關和正式用量帳本，保留結果快取。沒有開啟日常自動付費或執行網路書目查證。
- 這版原廠「桌布」的休眠樣式有圖片、詩詞、單詞、行事曆、時鐘、透明、月曆，沒有獨立「正在閱讀」。裝置內說明明列 Pictures 為本地掃描路徑。已在 KoboStyle 啟用休眠圖並在原廠只選 KoboStyle-Reading。兩次用 KEYCODE_SLEEP 進入 Dozing，使用者先看到正確書籍封面，再看到同一路徑更新後的「文字封面測試／喵館員」。休眠時 screencap 無法提供有效圖像，顯示結果以使用者目視為準。已重新輸出原書封面，確認 URI、原書最後開啟紀錄不變，檔案大小恢復為 1,542,995 bytes。詳見[復原方式](RECOVERY.md)。



2026-11-29 追加三輪驗收：唯讀診斷 0 失敗；Leaf2 每輪四項主題驗收與一項免費回放，三輪 15 次全部通過，包含每輪 50 次通知與 10 次重進的防重送檢查。正式 APK 未變，只更新測試 APK；前後館藏／授權／五個主題表／書靈／偏好／HOME／真實用量比對相同，沒有新增真實 API 請求。詳 [多輪測試紀錄](TOPIC_RESILIENCE_2026-11-29.md#使用者要求追加多輪測試同日)。

2026-11-29 研究韌性修正：再次唯讀診斷同一 Leaf2，0 失敗；修正版 APK 已安裝。147 項主機、4 項主題裝置驗收與 1 項免費回放通過，含混合來源不足的八本上限測試。原 13,618 本書、4 個來源、五個主題表、書靈資料、設定與 HOME 比對不變，真實 API 帳本仍 8 筆。本輪沒有付費呼叫，不能把模擬通過當成供應商實測。詳 [修正與證據](TOPIC_RESILIENCE_2026-11-29.md)。

2026-11-29 後續主題理解：同一 Leaf2 升到 schema 5，142 項主機測試、4 項主題原生驗收通過。搜尋仍為價值投資 5 本／4,253 ms、科幻 293 本／3,682 ms（單次樣本）。啟用使用者要求的每輪八本自動研究，真實一輪送出兩次：第一本保存 3 個來源與身分／分區推測，第二本未通過證據檢查而停止。原書籍／來源／書靈／開啟紀錄／HOME 保留；付費及自動研究開關為本輪有意啟用，用量增加兩筆，本機保守估計 USD 0.034238。詳 [最新驗收](TOPIC_UNDERSTANDING_2026-11-29.md)，以下保留早先狀態。

2026-11-29 主題書架接機：確認 authorized Leaf2／BOOX 4.0.2／Android 11／build 10545，完成 schema 3→4 升級。13,618 本書、4 個來源與原書靈／知識包／開啟紀錄／偏好／HOME 比對保留；只新增核准的兩筆 AI 用量。實際館藏兩個主題搜尋由 26～35 秒改善到約 3～4 秒（各一次樣本，命中不變）。130 項主機測試、3 項主題實機、1 項閱讀器整組回歸、2 項核准真實 AI、1 項公開結果離線重播通過。電子紙實體感受與實體鍵仍待本輪使用者確認，不推論其他韌體。詳 [最新實機報告、命令與截圖](TOPIC_DEVICE_2026-11-29.md)。

2026-11-27 主題書架與聯網研究：接機前主機 128 項 JVM／Robolectric 測試、兩份 APK 建置與 Lint（0 errors／67 warnings）通過，當天沒有 ADB 或真實 API。原紀錄見 [主機開發](TOPIC_SHELVES_2026-11-27.md)；以下各日期為歷史觀察。

2026-11-26 喵館員造型更新已接機：Leaf2／BOOX 4.0.2／Android 11／build 10545，前後唯讀診斷 0 失敗。覆蓋安裝後兩項相關 UI instrumentation 通過，13,618 本書／4 個來源與書靈資料／AI 用量／偏好／HOME 摘要一致，沒有新增付費 API。已檢視實機截圖，實體電子紙清晰度與殘影待使用者回覆；範圍與精確命令見 [造型驗收](design/CAT_REFRESH_2026-11-26.md)。

2026-11-25 韌體相容性重驗：目前仍為 Leaf2／BOOX 4.0.2／Android 11／build 10545，前後唯讀診斷皆 0 個失敗。新增 App UID 公開能力／bundled FTS5／TLS 檢查，連同原生 Keystore 與 V4 回歸共七項全通過；原書庫及書靈／知識包／費用資料測試前後一致，沒有新增 AI 呼叫。正式 APK 未更動，未刷機或更新韌體；其他版本未驗證。完整範圍及 OEM 啟動計時異常見 [韌體相容性報告](FIRMWARE_COMPATIBILITY_2026-11-25.md)。

2026-11-25 V4 正式流程補驗：SAF 合成知識包匯入、手動章節邊界、本機引用、真實單書問答與歡迎語精修成功；兩筆 SUCCESS、最後 HTTP 200，沒有額外重送。V4 關閉／重開與程序重啟均保留新舊資料，最終原 books／sources hash 與升級前相同。使用者已確認本輪電子紙文字、殘影／刷新可接受，上下實體鍵可捲動，本輪 P6 完成；細節、範圍限制與合成截圖見 [V4 驗收紀錄](v4/DEVICE_ACCEPTANCE_2026-11-25.md)。

2026-11-25 後續接機：重新執行唯讀診斷，已確認一台 authorized Leaf2／Android 11／API 30，0 個命令失敗。V4 新版已安裝，主書庫 schema 2→3，實際 13,618 本、4 個來源、17 本開啟時間逐列保留；不是合成數量。分頁、原生 Room、SAF 合成掃描、V4 UI 與既有閱讀器／Keystore 回歸共 8 項實機測試分別通過。原有 HOME、NeoReader 與加密 Key 保留。效能及尚待完成的正式畫面／真實 AI／人工項目見 [V4 實機驗收](v4/DEVICE_ACCEPTANCE_2026-11-25.md)。下方同日「沒有連接」為較早主機階段。

2026-11-25 V4 開發：使用者明確表示 Leaf2 沒有連接電腦，本輪未呼叫 ADB、診斷、安裝或真實 API。已確認的是 Windows 主機 106 項 JVM／Robolectric、2 項 Python 測試及 APK 建置通過；13,618／20,000 本皆為合成資料，不能當作本次實際書庫數量。新版 Room migration、bundled SQLite、SAF 知識包、AI 問答、E Ink 與 RAM／P95 尚待實機驗收，詳 [V4 紀錄](v4/IMPLEMENTATION_2026-11-25.md)。下方連線、HOME 與 API 成功皆為歷史觀察。

2026-11-20 最新館藏範圍更新已安裝：實際 Room 索引 8,166 本，排除 25 本既有驗收書後有 8,141 本參與推薦。本次實機核對 20 本文件可存取，離線及裝置內模擬 AI 各選出 3 本既有書籍；正式畫面已確認。書籍、來源及開啟時間與修改前逐欄一致，API 呼叫計數未增加。詳見 [實際館藏驗收](LIBRARIAN_DEVICE_2026-11-20.md)。下方為較早的驗收紀錄。

2026-11-20 後續接機：使用者已連接授權 Leaf2，重新執行唯讀診斷，Android 11／API 30、1264×1680／300 dpi，0 個診斷失敗。KoboStyle 仍是預設 HOME，原廠 HOME 可解析；同文輸入法未變更。覆蓋升級後資料逐列保留，Keystore 與喵館員／閱讀器實機驗收見 [最新紀錄](LIBRARIAN_DEVICE_2026-11-20.md)。下方同日「未連線」敘述屬接機前狀態。

2026-11-20 喵館員開發：使用者明確告知 Leaf2 尚未連接。本輪僅確認主機 JDK 17、SDK 36、build-tools 35.0.0、Gradle 8.13 與 adb 工具，完成本機建置及 mock 測試；沒有執行裝置診斷或任何 ADB 命令。新功能尚未證實可在 Leaf2 執行，HOME／閱讀器／Keystore 目前狀態待接機觀察。詳見 [喵館員待實測清單](LIBRARIAN_2026-11-20.md)。下方實機數據保留為歷史觀察。

2026-11-18 分類功能開發前重新執行唯讀診斷：一台已授權 Leaf2，Android 11／API 30，1264×1680／300 dpi，0 個診斷命令失敗；預設 HOME 為 KoboStyle HomeEntry，原廠 HOME 仍可解析。升級後再次確認 HOME 與同文輸入法未變更。分類與 UI 實機驗證詳見 [分類紀錄](CATEGORIES_2026-11-18.md)。

2026-11-16 後續使用者完成手動復原示範並核准，已透過 HOME_SETTINGS 設定 `org.kobostyle.launcher/.ui.HomeEntry` 為預設桌面。原廠 `ContentBrowser` 可由系統 UI 恢復；重開機保留預設，但 BOOX 仍先顯示原廠介面。刻意崩潰後系統清除預設、顯示兩桌面選擇器，已實測恢復原廠並再設回 KoboStyle。下方 P0 的 HOME 觀察為歷史狀態，最新證據見 [HOME 設定紀錄](HOME_SETUP_2026-11-16.md)。

日期：2026-11-15（Asia/Taipei）。使用者已確認 USB 連線並授權。

## 實際觀察

唯一裝置狀態為 `device`。僅透過 `scripts/diagnose_device.ps1` 執行唯讀裝置命令；本次 0 個命令失敗。序號未寫入報告。

| 項目 | 結果 | 證據 | 判定 |
|---|---|---|---|
| 型號／製造商 | Leaf2 / ONYX | getprop ro.product.model / manufacturer | 已確認 |
| Android / API | 11 / 30 | getprop ro.build.version.release / sdk | 已確認 |
| 韌體 | 2025-06-21_19-01_4.0.2-rel_0621_da686c4b1，build 10545 | getprop ro.build.fingerprint | 已確認；未記錄裝置識別碼 |
| 實體尺寸／密度 | 1264×1680 / 300 dpi | wm size / wm density | 已確認；未測旋轉或 App override |
| 目前 HOME | com.onyx/.StartupActivity | cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | 已確認 |
| HOME 候選 | 上述原廠 HOME、com.android.settings/.FallbackHome | cmd package query-activities（MAIN/HOME） | 已確認；FallbackHome 不代表可用復原桌面 |
| 閱讀器候選套件 | com.onyx.kreader | pm list packages（本機篩選）；後續 chooser UI | 已安裝；後續 UI 確認 Neo Reader V3.0 並實際開書 |
| EPUB content scheme handler | com.onyx.kreader/.ui.ReaderHomeActivity | query-activities VIEW/DEFAULT，content://org.kobostyle.probe/document/probe，application/epub+zip | 已確認 resolver 回應 |
| PDF content scheme handler | 同上 | 同上，application/pdf | 已確認 resolver 回應 |
| NeoReader 實際 SAF URI 讀取 | 合成 EPUB/PDF 可載入、翻頁，正常 Back 回書房 | P3 實機截圖及 UI hierarchy | 此韌體／externalstorage provider／測試文件已確認 |
| App UID 可見性／exported／URI grant 傳遞 | App 內能力查詢後實際開書成功 | PackageManager／ACTION_VIEW／ClipData 實機流程 | 已確認測試路徑；不推論其他 provider |
| HOME 選擇器／復原 | 未開啟、未變更 | 等待手動示範與 P5 核准 | 未確認 |
| 硬體翻頁鍵 | 後續人工依序按鍵取得 25／24，新增可選翻頁對應 | Window.Callback 實機觀察及對應事件測試 | 本次操作已確認；不推論所有方向／OEM 設定 |
| E Ink SDK | 未引入 | P4 no-op controller | 未確認 SDK 支援 |

P0 的合成 probe content URI 僅用來查詢 intent filter，不存在實際書籍、不授權、不呼叫 ACTION_VIEW 啟動。後續 P3 已依公開程序使用真實合成書籍與使用者授權的 SAF URI 測試。沒有讀取私有資料庫、停用原廠 App、變更 HOME 或系統設定。

## 主機初始環境

- 實際為 Windows 10 Pro x64，10.0.19045；規格的 Windows 11 是未成立的假設。
- PowerShell 5.1；Git 可執行，但此資料夾沒有 .git。
- adb 1.0.41 / platform-tools 37.0.0-14910828 可用。
- java、javac、gradle、sdkmanager 不在 PATH；JAVA_HOME / ANDROID_HOME / ANDROID_SDK_ROOT 空白。
- 一般 Android SDK 與 JDK 安裝路徑未找到工具。這不排除其他自訂路徑有工具。
- 初始沒有 Android source、Gradle wrapper 或 APK。
- 使用者已接受 Android SDK 授權，允許在專案 .tools 安裝並建置；不修改全域 PATH。

## P0 決策與風險

P0 已完成唯讀發現。先採原生 Views、minSdk 30、SAF 唯讀持續授權、Room、本 App 開啟事件及無動畫灰階介面。P1–P3 不提供 HOME intent filter 或選擇按鈕，不使用 BOOX 私有 SDK，也不硬編碼閱讀器元件。

主要未決風險：NeoReader 可能宣告支援卻拒絕特定 provider URI；記憶卡拔除／授權消失需要重新選取；沒有可驗證的閱讀進度 API；E Ink 實際殘影與 OEM HOME 限制只能在裝置驗收。P0 通過不代表 P1–P5 通過。

重現命令：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose_device.ps1
```

## 主機補齊工具（同日）

已在專案 `.tools` 安裝 Temurin JDK 17.0.21+9、Gradle 8.13、Android SDK platform 36 / build-tools 35.0.0。Gradle 另外安裝專案 SDK 的 platform-tools 37.0.1；P0 實際使用的是原本 PATH 上的 adb 37.0.0。沒有用新的 adb 重跑或修改裝置。

`gradlew.bat`、`gradlew`、wrapper JAR 與帶 distributionSha256Sum 的 properties 已建立。主機工具初始缺項已排除；SDK 與 Gradle cache 不納入原始碼。實際建置／測試結果以 TEST_PLAN.md 為準。

## 後續驗收進度

同日使用者已授權 P1–P3 實機驗收，APK 已安裝。實測發現原廠 `com.onyx` 將新裝 App 停用（enabled=3）；僅啟用 `org.kobostyle.launcher` 後成功啟動，並確認 App 的系統設定入口與返回可用。未切換 HOME。完整命令、截圖解讀及未完成項目見 [ACCEPTANCE_2026-11-15.md](ACCEPTANCE_2026-11-15.md)。

後續又觀察到停用，某次 lastDisabledCaller 為 android；完整 OEM 政策未確認。使用者在原廠介面解除 KoboStyle 凍結後，未再使用 pm enable，兩次返回桌面再開及 force-stop 後冷啟動皆成功，enabled=0，HOME 不變。短期阻擋已解除；長期待機、重開機與更新後持續性未測。使用者目視確認文字清楚、殘影／刷新可接受；未引入 E Ink SDK。

## 同日補充驗收更新

後續已完成一次正常重開機：boot_id 改變、開機完成、原廠 HOME 不變、主 App 未重新啟用即可開啟；內部儲存與 microSD 的既有 SAF grant 仍可讀取。單一文件真實撤銷／恢復授權、microSD 實體拔插／恢復、字級 1.0／1.3、1000 筆 UI 取樣及 60 秒 App 無重繪已通過。記憶卡上的合成 PDF 已在 NeoReader 實際載入並返回書房。

標準 PAGE_UP／PAGE_DOWN 注入事件已實機驗證。使用者後續依序按上方、下方實體鍵，公開 Window.Callback 觀察到 25／24（音量減／加）；新增可選書房翻頁對應與反轉方向，實機注入相同鍵碼驗證捲動、保存設定與音量不變。未假設其他旋轉方向或 OEM 設定一致。未驗證隔夜耗電、多次更新／重開機循環或 BOOX E Ink SDK。最新證據與限制見 [補充驗收](EXTENDED_ACCEPTANCE_2026-11-15.md)。

## 2026-11-17 繁體注音

經使用者同意安裝同文，官方 Rime 注音已部署。實際注音組字、Enter 提交及兩輪搜尋「驗收」顯示 11 本結果通過，原廠桌面往返後仍可用。Gboard 自身凍結問題未修復；同文的重開機／隔夜持續性未測。詳 [輸入法報告](INPUT_METHOD_2026-11-17.md)。

## 2026-11-17 大型書庫掃描

修正 10,000 項上限與超限誤判授權問題，現在有界處理 50,000 項並保留既有狀態。35 項 JVM 測試通過，Lint 0 errors／32 warnings，唯讀來源診斷 OK (1 test)。實際 Books 8,141 本全數入庫、缺漏 0，補入 4,049 本；全書庫 8,166 本、四個來源皆 ok、開啟紀錄保留。162 本採中繼資料回退，不宣稱全部書籍已由閱讀器實際開啟。詳 [修復紀錄](SCAN_FIX_2026-11-17.md)。
