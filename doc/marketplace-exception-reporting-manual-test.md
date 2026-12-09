# Marketplace 例外回報：手動測試步驟（#76）

確認在真實 IDE 裡，歸屬 ZK 外掛（`org.zkoss.zkidea`）的例外，錯誤對話框會提供「回報給外掛作者」的選項。這個選項由 `plugin.xml` 登記的 `JetBrainsMarketplaceErrorReportSubmitter` 提供（見 `feature_overview.md` 第 9 節）。

自動化測試 `MarketplaceErrorHandlerTest` 只證明登記存在；這份手動測試補上「IDE 真的把 ZK 的例外交給它」這一段。

## 前置條件

- 同一時間只開一個 sandbox IDE。
- 在 repo 根目錄執行：`withjdk.sh 17 ./gradlew :zkidea:runIde`

## 步驟

1. 在 sandbox IDE 開任一專案。
2. 按 **⇧⌘A**（Windows / Linux 為 Ctrl+Shift+A，Find Action），輸入 `IDE Scripting Console` 後按 Enter，語言選 **Kotlin**。（IC 2023.3 的 Tools 選單沒有這一項。）
3. 貼上以下程式，全選後按 ⌘↩（Windows / Linux 為 Ctrl+Enter）執行。它用 `PluginException` 產生一個指定歸屬 ZK 外掛的錯誤，不需要改外掛程式碼：

   ```kotlin
   import com.intellij.diagnostic.PluginException
   com.intellij.openapi.diagnostic.Logger.getInstance("zk-test").error(PluginException("ZK #76 test", com.intellij.openapi.extensions.PluginId.getId("org.zkoss.zkidea")))
   ```

4. 點右下角狀態列的紅色驚嘆號，打開錯誤對話框。

## 預期結果

- 對話框顯示這個錯誤來自 **ZK** 外掛。
- 有送出報告的按鈕（例如 **Report to Third-Party Plugin**）。

失敗的樣子：只有「Clear All」之類的按鈕，沒有任何回報選項。

## 注意

- **不要按送出。** 開發版（SNAPSHOT）送出的報告會成為 Marketplace 上的一筆假資料。看完直接關閉對話框與 sandbox IDE。
- Marketplace 外掛頁的 **Exceptions / Freezes** 分頁只會由已發佈版本的報告填入，發佈前無法用此步驟驗證。
