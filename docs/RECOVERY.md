# Restore BOOX HOME — safe recovery

## 2026-12-18 休眠圖復原

1. 進入 KoboStyle「更多 → 休眠封面」，取消「開書時自動更新休眠圖」，按「儲存並更新」停止寫入。
2. 「更多 → 桌面與復原 → 開啟原有桌面」後，在原廠「應用 → system → 桌布」選回原先樣式。此台 Leaf2 起初使用「圖片」，可在「圖片選擇 → 本地」取消 KoboStyle-Reading，改選 standby-1、standby-2、standby-3。關機圖獨立設定。
3. 若想移除共用圖片，請在相簿或檔案管理中只刪除 KoboStyle 建立的那一張。檔名顯示在休眠封面設定裡。停用功能和解除安裝不會主動刪除相簿中的檔案。重新啟用若建立了新檔，請再次選圖。
4. 休眠圖不需要切換預設桌面或新增特殊權限。原廠 zRAM 維持現有設定，沒有需要回復的核心或交換空間變更。

## 2026-11-29：主題理解與自動研究

新版主庫 schema **5**，保留 schema 4 的書籍／來源／收藏／研究與修正；新增人工分區、研究判斷及已嘗試版本紀錄。不能直接降版到 schema 4 APK。停止自動付費：在「更多 → 書靈與費用設定」取消「同意自動研究」，或使用緊急停止；已保存來源與分類仍可離線看。頁面「停止／取消」只停止當輪，已送出可能計費，不自動重試。本機單次／日／月預算是估算限制，不能當供應商帳單硬上限。詳 [實作與升級驗收](TOPIC_UNDERSTANDING_2026-11-29.md)。

## 2026-11-27：主題書架相容性

新版主書庫由 schema 3 升為 **4**，只新增主題、分類修正、書目及研究快取四個附加表；獨立書靈 DB 仍為 v1。主機 migration 測試通過；2026-11-29 已覆蓋安裝到 Leaf2，原書籍與來源等逐列摘要保留，見 [升級驗收](TOPIC_DEVICE_2026-11-29.md)。升級後不能直接安裝僅支援 schema 3 的舊 APK；不提供 destructive downgrade。停用「主題書架 AI 延伸詞」「單本書目聯網查證」或啟用緊急停止即可停止付費功能，收藏／修正／研究快取仍保留。一般書庫與原有桌面復原入口持續可用；不要清除 App data 當作回復方式。備份與舊 APK 不等於已驗證的降版程序。

## 2026-11-25：V4 功能回復

同日後續使用者接機，新版已覆蓋安裝並啟用 V4；13,618 本原書、來源及開啟紀錄升級保留，未更改既有 HOME。若啟用 V4 遇到問題，可在「更多 → 書靈與費用設定」勾選「緊急停止所有 AI」，或取消「啟用 V4 書靈與分頁書庫」並儲存，回到 V3 介面；原書、書靈、知識包與用量資料保留。刪除單本書靈／知識包也不會刪原書。當前實測範圍見 [V4 實機驗收](v4/DEVICE_ACCEPTANCE_2026-11-25.md)。

主書庫已新增 schema 2→3 migration，獨立 `spirits.db` 為 v1。**停用功能不是資料庫降版；不能直接安裝僅支援 schema 2 的舊 APK。** 不使用 destructive migration、不清除 App data 當作一般回復方法。回到舊 APK 需另外準備並驗證相容備份／匯出流程，尚未提供；清除資料會丟失來源授權、索引、書靈與本機費用紀錄。預設桌面復原仍使用下方原有系統 UI 路徑。

2026-11-20 導覽更新：「應用程式」移到「更多」，桌面復原仍位於「更多 → 桌面與復原」。喵館員異常可先在「更多 → 喵館員 AI 設定」停用 AI；一般書庫與開書不依賴 API。此次只在主機開發，未重新切換或驗證 Leaf2 HOME。金鑰刪除／程式回退細節見 [喵館員紀錄](LIBRARIAN_2026-11-20.md)。

## 2026-11-16：新增桌面與復原入口

使用者已要求設定 KoboStyle 為預設桌面。新版在「更多 → 桌面與復原」提供下列入口，安裝本身不切換桌面；實際進度見 [HOME 設定紀錄](HOME_SETUP_2026-11-16.md)。

使用者後續已完成手動示範並明確核准，現在 Leaf2 預設為 KoboStyle。系統 UI 恢復 ContentBrowser 並切回已實測；一次正常重開機保留 KoboStyle 預設，但 BOOX 會先顯示原廠介面，按 Home 即進入書房。

**若書房崩潰後看到「選取主畫面應用程式」：**這是本次故障注入已實測的系統行為。要復原原廠桌面，選 **ContentBrowser → 一律採用**；原廠桌面會重新成為預設。KoboStyle 仍保留為一般 App，可從原廠應用頁重新開啟。若再次選 KoboStyle，請先確認 App 能正常啟動。

1. 「開啟原有桌面」：啟動安裝後從 PackageManager 驗證並保存的原有 HOME。本機基準為 `com.onyx/.StartupActivity`，程式沒有硬編碼該名稱；每次啟動仍確認候選可用。這個動作只是開啟桌面，不更改預設值。
2. 「預設桌面設定／恢復原有桌面」：開啟 Android 的 HOME_SETTINGS。要恢復預設值，在該頁選原有桌面。
3. 「使用 KoboStyle 作為桌面」：先要求確認已測試復原，再只啟用本 App 的 HOME alias 並開啟系統設定，仍由系統 UI 選擇預設桌面。找不到已驗證原有 HOME 或設定頁時不啟用。

手動示範：從 KoboStyle 開啟原有桌面，在原廠應用頁重新開啟 KoboStyle，再開啟上述預設桌面設定並確認原有桌面選項。這項示範完成前，不選 KoboStyle 為預設。切換後需實測 Home 鍵、恢復原有桌面／切回、重開機與程序故障復原；未完成項目不可宣稱通過。

以下為原有備援程序與歷史紀錄。

1. Before any change, record the current HOME component with `adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME`. Preserve its output locally.
2. Do not disable/uninstall the BOOX Launcher, NeoReader, Settings or other stock components.
3. If KoboStyle crashes or navigation is broken, connect USB ADB (already authorized) and open Android Home settings if supported:
   `adb shell am start -a android.settings.HOME_SETTINGS`
   Select the recorded original BOOX Home using the on-device UI. Some BOOX ROMs do not expose this page.
4. Another possible recovery: launch stock settings with `adb shell am start -a android.settings.SETTINGS`, then navigate to Default Apps > Home if firmware exposes it.
5. If the HOME picker is unavailable, **do not run guessed shell component IDs**. Re-run read-only HOME resolution and inspect `DEVICE_REPORT.md`. Use stock UI first; seek exact OEM-specific procedure only after verification.
6. Only after confirming stock HOME works, uninstall just our app using `adb uninstall <actual.kobostyle.package.id>` (replace with the app ID printed by Gradle; NEVER use this on BOOX packages).
7. If ADB is unavailable, no universal Leaf2 hardware-key recovery can be guaranteed; restoring original HOME through accessible system settings is the preferred path. Avoid factory reset unless device is otherwise unrecoverable and user accepts data loss.

## 2026-11-15 baseline（尚未示範復原）

唯讀 P0 已確認當前 HOME 為 `com.onyx/.StartupActivity`，裝置為 Leaf2 / Android 11。這只記錄既有解析結果，不保證 HOME 設定頁或復原流程可用。此次未執行上述任何 `am start` 或 uninstall 命令，也未變更 HOME。

目前 App ID 為 `org.kobostyle.launcher`，此版僅提供 MAIN/LAUNCHER。日後若使用第 6 步，仍須先確認原廠 HOME 正常，且只能移除本 App。P5 必須另有實機手動示範與使用者明確核准。
