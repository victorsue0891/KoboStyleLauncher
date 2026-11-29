# 自動書目研究：來源不足與錯誤處理

使用者要求繼續優化、測試與排除問題。本輪針對前一輪第二本研究未通過證據檢查的情況，改善解析、繼續條件及診斷。前一輪沒有保存原始回應，**無法追認當時究竟缺少引用還是格式不符**；下列為程式可重現情境的修正，不宣稱已還原那筆回應。

## 行為

- 搜尋確實完成、恰好一個搜尋呼叫及一段有效回答，卻沒有可用的原生 HTTPS 引用：保存「來源不足」紀錄，丟棄未受支持的模型說法與分類。自動隊列原本待確認的書仍留在待確認，繼續下一本，**包含來源不足在內每輪最多八本**。
- 來源不足也有版本快取與嘗試紀錄，重進書架不會重送。使用者仍可自行分類，或經既有費用確認手動重查。人工分類及原有書目證據規則不改。
- 有來源不等於已證明相關；只有有效結構化判斷才能影響網路推測分區，人工決定優先。
- 格式不符、缺少／多次搜尋、未完成回應或服務拒絕仍停止整輪；HTTP、離線、預算、取消及緊急停止沿用原有控制。已保存結果保留，不自動重試，費用紀錄不因解析失敗抹除。
- 分別顯示固定錯誤碼 `web_format`、`web_assessment`、`web_search`、`web_incomplete`、`web_refusal`，不把服務原始內容或例外訊息帶入錯誤。沒有新增 Key、回應全文或私人書名的診斷日誌。
- 容許完整單一 Markdown JSON 圍欄；仍嚴格驗證三個字串欄位、枚舉及理由長度，拒絕圍欄外尾文。缺引用不會讓不合法的 JSON 分類蒙混過關。
- 畫面區分「有來源／來源不足」，來源不足詳情不顯示不存在的來源按鈕，也不再宣稱「已保存來源」。

主庫維持 schema 5，書靈庫維持 v1；不修改書籍原始資料、來源授權、預算或自動研究設定。本輪不發送真實 API 請求；裝置測試使用隔離資料庫、合成書目、假 Key 與模擬 transport，另免費回放既有公開書目回答。

## 可重現命令

```powershell
. .\scripts\use_local_tools.ps1
$env:PATH = "$env:ANDROID_HOME\platform-tools;$env:PATH"
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose_device.ps1
.\gradlew.bat assembleDebug assembleDebugAndroidTest testDebugUnitTest lintDebug --console plain
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\deploy_debug.ps1
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r -e class org.kobostyle.launcher.TopicDeviceAcceptanceTest,org.kobostyle.launcher.TopicAutomaticDeviceTest -e skipEnrichment true org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#savedPublicResearchPreviewWithoutNetwork' org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose app/build/outputs/apk/debug/app-debug.apk
Get-FileHash app/build/outputs/apk/debug/app-debug.apk -Algorithm SHA256
git diff --check
```

免費回放測試需要前次已保存於測試裝置的公開回應，不會自行補做付費查詢。本機證據放在忽略的 `.tools/topic-resilience-20261129/`；備份包含私人資料，不提交。

## 實際結果

| 驗證 | 結果 |
|---|---|
| 唯讀診斷 | 同一已授權 Leaf2，BOOX 4.0.2／Android 11；0 個命令失敗 |
| 最終完整建置 | `BUILD SUCCESSFUL in 1m 17s`；147 tests，0 failures／errors／skipped |
| Lint | 0 errors／68 warnings；沒有宣稱零警告 |
| Leaf2 主題驗收 | 4 tests PASS，35.665 秒；原生 Room、實際館藏、畫面／旋轉／大字、模擬 gateway |
| 混合證據自動研究 | 10 筆合成回應，其中 3 筆沒有引用；首輪 8、次輪 2、再進入 0，來源不足不升格、不阻斷後續書目、不重送；隔離帳本共 10 筆 |
| 來源不足 UI | 已保存結果可離線重看，顯示來源不足、沒有來源按鈕，保留人工分類操作 |
| 舊公開回應相容性 | 免費回放 PASS，4.517 秒；未建立真實 API service |
| 實際館藏搜尋 | 13,618 本；價值投資 5 筆／4,313 ms，科幻 293 筆／3,628 ms，各一次樣本，不是 P95 |
| SAF | 11 本樣本可讀；4 個既有讀取授權保留，`skipEnrichment=true`，沒有新增 EPUB 解析 |
| 升級與資料 | 主／測試 APK 安裝成功、主 APK v2 簽章驗證成功；schema 5／1 不變 |
| 真實費用 | 帳本仍 8 筆且逐列摘要相同，本輪沒有新增真實請求 |

新增主機案例涵蓋無引用／不安全引用下捨棄強斷言、單一 JSON 圍欄、格式錯誤即使沒有來源也須拒絕、固定錯誤碼不含原文、來源不足跨 ViewModel 重建仍不重送，以及解析失敗後帳本費用保留。既有離線、取消、錯誤停止、人工修正、版本失效與預算測試一併通過。

安裝前備份 APK、兩個 DB／WAL 及非金鑰偏好；安裝與免費回歸後，`books`、`sources`、書靈／知識包／章節／邊界／用量、四份偏好及 HOME 摘要完全相同。另逐列核對五個主題表：shelves 1、decisions 0、metadata 40、research 1、attempts 2，全部不變。自動研究開關沿用使用者先前已開啟的設定。

最終 APK SHA-256：`1ddb9638e0cac3901ddb26cdca9c4ddae82186bda165f623ca9ee80dbb4cb5a1`。本機證據包括 `diagnose.txt`、`build-final.log`、`install.txt`、`device-tests.txt`、`legacy-preview.txt`、`signature.txt`、`before/`、`after/` 及合成畫面 `insufficient-evidence.png`。

本輪沒有重新呼叫供應商，因此只確認新版解析／排程在合成回應及既有公開回應上的行為，不能宣稱已驗證所有真實回應或還原上輪失敗。沒有重測拔卡、NeoReader 開書或韌體更新；沿用既有範圍證據。實體電子紙殘影與觸感不能靠截圖判定。沒有 root、系統設定寫入、更換 HOME 或讀取 NeoReader 私有資料。

## 使用者要求追加多輪測試（同日）

本次只擴充測試，沒有修改正式程式或重新安裝主 APK；主 APK hash 仍為上列值。新增三項主機情境：

1. 已保存兩本（其中一本無來源）後第三本格式錯誤：立即停止、保留兩筆結果，後續進入跳過三本已嘗試版本，沒有重送。
2. 第一筆完成、第二筆執行中模擬失去連線：取消且不保存半筆結果；恢復連線並重複通知不重送，下一次進入才整理其他候選。
3. 全部回應都無引用：首輪八本、次輪六本，重進十次不增加呼叫；修改其中一本檔案版本後，只有新版可再自動查證一次。

裝置隔離 gateway 測試增加連續 50 次網路通知及 10 次重進書架，重跑時使用新的隔離 DB 與設定。這是模擬網路狀態／transport；沒有切換裝置 Wi-Fi，也不是十次真實聯網。

追加命令（沿用前述工具環境與唯讀診斷）：

```powershell
.\gradlew.bat assembleDebugAndroidTest testDebugUnitTest lintDebug --console plain
# --rerun 只強制重跑 test task；確認不是 UP-TO-DATE。
foreach ($round in 2..3) {
    .\gradlew.bat testDebugUnitTest --tests 'org.kobostyle.launcher.topics.*' --rerun --console plain
    if ($LASTEXITCODE -ne 0) { throw "Host round $round failed" }
}
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
foreach ($round in 1..3) {
    adb shell am instrument -w -r -e class org.kobostyle.launcher.TopicDeviceAcceptanceTest,org.kobostyle.launcher.TopicAutomaticDeviceTest -e skipEnrichment true org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
    adb shell am instrument -w -r -e class 'org.kobostyle.launcher.TopicLiveAcceptanceTest#savedPublicResearchPreviewWithoutNetwork' org.kobostyle.launcher.test/androidx.test.runner.AndroidJUnitRunner
}
```

實際執行把各輪輸出另存並檢查 `OK (4 tests)`／`OK (1 test)`，不僅看 ADB exit code。主機各輪 XML 另存 `.tools/topic-repeat-20261129/host-N-results/`，避免後一次篩選測試覆蓋完整套件的證據。完整主機 150 項通過（1m 6s）；主題 39 項再跑兩輪，各 18 秒，合計 **228 次案例執行、150 個不同案例**，0 failures／errors／skipped；Lint 0 errors／68 warnings。最終 Gradle 預設測試結果資料夾只含最後一輪 39 項，完整 150 項證據在 `host-1-results/`。

Leaf2 三輪實際結果：

| 輪次 | 主題驗收（4 項） | 免費回放（1 項） | 價值投資／科幻搜尋時間 |
|---|---|---|---|
| 1 | PASS，36.880 秒 | PASS，4.333 秒 | 3,472／3,482 ms |
| 2 | PASS，33.700 秒 | PASS，4.585 秒 | 3,902／3,412 ms |
| 3 | PASS，33.687 秒 | PASS，4.072 秒 | 3,883／3,440 ms |

合計 **15 次案例執行（5 個不同裝置案例）全部通過**，未發現不穩定失敗。每輪皆確認 13,618 本館藏、價值投資 5 筆／科幻 293 筆、11 本樣本可讀、4 個授權保留；搜尋時間只是三次樣本，不是效能保證。每輪模擬服務恰好 10 次，首輪八本、次輪兩本；連續通知及之後反覆進入不會增加請求。

追加測試前後再次備份／比對，原書籍、來源、五個主題表、書靈與知識包、設定、HOME 和用量完全相同。真實帳本維持 8 筆，沒有新增真實 API 費用；已回到正式 App 首頁。原始紀錄位於 `.tools/topic-repeat-20261129/` 的 `build.log`、`host-2.log`、`host-3.log`、`device-1..3.txt`、`legacy-1..3.txt`、`before/`、`after/`。本輪驗證範圍仍為模擬回應與既有公開快取，不代表新增真實 OpenAI／搜尋服務測試。
