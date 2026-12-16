# Marketplace 截圖標準（2.0.0 起）

zkidea 在 JetBrains Marketplace 的輪播圖（Media）都依這份標準製作；文件網站（docs.zkoss.org 的 ZK Developer's Reference / IntelliJ IDEA ZK Plugin）沿用同一批圖。舊的 Layout Preview 截圖計畫見 [zul-preview-screenshot-plan.md](zul-preview-screenshot-plan.md)，其中拍攝自動化的經驗仍然適用。

## 1. 使用者在哪裡看到這些圖

大多數使用者是在 IDE 的 *Settings ▸ Plugins ▸ ZK ▸ Overview* 看到輪播圖，而不是 Marketplace 網頁。

| 量測項目 | 數值 | 來源 |
|---|---|---|
| 安裝畫面中，圖片的顯示大小 | 約 325×232 pt | Hawk 2026-12-15 的安裝畫面截圖（Settings 視窗 981×718） |
| 現有 hero（1381×946）的縮放比例 | 約 0.24 | 同上 |
| JetBrains 最小建議尺寸 | 1200×760，整組同一比例 | [Best practices for listing — Media](https://plugins.jetbrains.com/docs/marketplace/best-practices-for-listing.html) |
| JetBrains 允許的圖上文字 | 允許 overlay text 與說明投影片 | 同上 |

結論：圖片在安裝畫面會縮到原寸的一到兩成左右，**IDE 裡的程式碼和選單文字在那裡一定讀不到**。所以每張圖要靠兩件事傳達意思：
1. 一行讀得到的大標題。
2. 一眼認得出的形狀，例如彈出清單、gutter 圖示、波浪底線、左右分割的預覽。

細節文字留給 Marketplace 網頁和文件，那裡的圖片顯示得比較大。

## 2. 規格

| 項目 | 規定 |
|---|---|
| 畫布 | **2400×1520 PNG**，是 JetBrains 建議尺寸 1200×760 的兩倍，整組同一比例 |
| 標題條 | 放在頂部，高 336 px（22%），背景用 ZK 品牌藍的深色版。白字對背景的對比至少 4.5:1，製作時用腳本量 |
| 標題 | 英文，Inter SemiBold 104 px，**一行，最多 32 個字元**，只講使用者得到什麼（例如 "See every event listener"），不放 issue 編號 |
| 副標 | 英文，Inter Regular 52 px，一行，最多 70 個字元。說明怎麼觸發或補充限制；它只在網頁和文件裡讀得到，所以不能承載主要訊息 |
| 截圖區 | 下方 2400×1184，來自 Retina 螢幕的 2 倍截圖，也就是 1200×592 pt 的 IDE 區域，直接貼上、不縮放。放大靠 IDE 的 Zoom IDE，不靠放大圖片，文字才會清晰 |
| 焦點 | 每張只講一個功能。裁切框住焦點元素（彈出框、gutter、提示框、預覽）和它所在的那一行，前後最多各留兩行；不需要整個檔案，也不留大片空白的編輯區。焦點元素至少佔截圖區面積的三成 |
| 標示 | 不加箭頭、光暈、漸層或外框。需要強調時，靠裁切和 IDE 本身的選取或高亮狀態 |
| 檔名 | `marketplace-NN-<feature>.png`，`NN` 是輪播順序 |

## 3. 拍攝環境

| 項目 | 規定 | 原因 |
|---|---|---|
| IDE | Hawk 日常使用的 IntelliJ IDEA 2024.3.7（243.28141.18），裝 `zkidea-2.0.0.zip` | 比 runIde 用的 2023.3 新，也是使用者實際看到的樣子 |
| 主題 | 2024.3 新 UI 的預設 **Dark** 主題 | JetBrains 建議用預設主題；也跟現有 hero 一致 |
| 螢幕 | 內建 Retina 螢幕（3024×1964），IDE 視窗固定大小與位置 | 取得 2 倍解析度 |
| 縮放與字型 | Zoom IDE 150%（`other.xml` 的 `NotRoamableUiSettings` › `ideScale` = 1.5），編輯器字型 JetBrains Mono 14 pt | 2026-12-15 實測：175% 時補全清單比截圖區還高；150% 剛好放得下 |
| 畫面整理 | 收起 Project tool window、關閉通知氣泡，只開一個編輯器分頁；不出現使用者名稱、絕對路徑或 Git 分支 | JetBrains 不允許截圖出現個人資訊 |
| AI 補全 | 拍攝期間停用 GitHub Copilot、Full Line completion、AI Assistant 等會插入灰色建議程式碼的外掛，拍完恢復 | 建議程式碼看起來像 ZK 外掛的功能，會誤導 |
| 游標定位 | 用 `idea --line L --column C <file>` 開檔；`--column` 從 0 起算。檔案若同時屬於另一個已開的專案（例如 `PLUGIN` 包含所有 `manual-test-*`），`idea` 會開到那個視窗；要在示範專案自己的視窗開檔，改用該視窗的 Navigate ▸ File… | 2026-12-15 實測；2026-12-16 檔案跑進使用者的 PLUGIN 視窗，接著的 Close Other Tabs 關掉了使用者的分頁 |
| 示範專案 | ZK 10 功能用 `manual-test`；ZK 11 功能用 `manual-test-zk11`；需要 `zk.xml` 的 #11 用 `manual-test-zk11-zkxml`，避免它的 `theme-uri` 改到其他 ZK 11 頁面的配色。拍攝專用的檔案放在 `preview/` 或新的 `marketplace/` 目錄，完成後要確認 fixture 已還原 | 畫面內容是真的程式碼，不是修圖 |
| 操作 | AppleScript 全自動：用 `unix id` 指定 IDE 程序、以選單項目為主，在每批按鍵前重新把視窗切到前景。拍攝期間 Hawk 不使用電腦 | 先前曾有按鍵打到別的程式 |
| 合成 | `tool/marketplace/compose-screenshot.sh`：截圖區和標題條用 HTML 排版，再用 headless Chrome 輸出 PNG 和 325 px 縮圖 | 字型和尺寸可以精確控制 |

## 4. 驗收

每張圖交付前，要先用腳本確認以下各項：
- 尺寸是 2400×1520。
- 標題最多 32 個字元，而且是一行。
- 標題文字對背景的對比至少 4.5:1。

接著把圖縮到 325 px 寬，檢查兩件事：
- 標題讀得到。
- 焦點形狀可以辨認。

縮圖並排成一張總覽表，交給 Hawk 判斷。

## 5. 拍攝清單（2.0.0，11 張，依 change notes 順序）

成品在 [doc/marketplace/](marketplace/)。示範頁在 `manual-test-zk11/src/main/webapp/marketplace/`、`manual-test/src/main/webapp/marketplace/` 和 `manual-test-zk11-zkxml/src/main/webapp/marketplace/`，檔名開頭的數字就是這裡的編號。

| # | 功能 | 標題（草稿） | 畫面 |
|---|---|---|---|
| 01 | #92 ZK 11 schema | Complete ZK 11 components | ZK 11 專案的 `.zul` 裡，元件補全清單出現 ZK 11 新元件 |
| 02 | #96 依專案 ZK 版本補全 | Completion matches your ZK version | ZK 10 模組的補全清單沒有 ZK 11 元件（副標說明） |
| 03 | #89 Marble utility classes | Complete Marble utility classes | `sclass="z-…"` 的補全清單，旁邊是 quick documentation |
| 04 | #93 ZK 11 改名的 CSS 變數 | Fix CSS variables renamed in ZK 11 | 舊變數名的警告，加上 quick fix 選單 |
| 05 | #94 `stubonlyDescendants` | Check stubonlyDescendants names | 屬性值的補全清單，或拼錯名稱的錯誤標示 |
| 06 | #95 `ctrlKeys` | Complete and check ctrlKeys | `ctrlKeys` 值的補全或語法錯誤標示 |
| 07 | #57 ViewModel 提示註解 | Name the ViewModel for the IDE | `<!-- @init('…VM') -->` 註解讓屬性補全生效 |
| 08 | #97 事件 listener gutter | See every event listener | gutter 圖示加上 listener 清單的彈出框 |
| 09 | #4 zscript 補全 | Complete zscript objects and ids | `onClick` 裡補全 `self`／元件 id |
| 10 | #65 `<custom-attributes>` | Complete custom-attributes | `<custom-attributes>` 的屬性名稱補全 |
| 11 | #81 Preview 套用 `zk.xml` | Preview with your zk.xml theme | ZK 11 專案：左邊是 `zk.xml`（`theme-uri` 指向改 Marble 顏色變數的 `brand.css`），右邊是 Layout Preview 顯示改色後的 Marble。ZK 11 只有 Marble 一個主題，preferred theme 看不出差別，所以不用它示範 |

## 6. 上架順序（2026-12-15 決定）

2.0.0 的 11 張放在最前面，後面接 Marketplace 上原有的圖。原有的圖如果講的事和新圖重複，就下架。

原有 12 張的處理（依 2026-12-15 Marketplace API 列出的順序）：

| 原順序 | 內容 | 處理 |
|---|---|---|
| 1 | Layout Preview 動圖（GIF） | 保留 |
| 2 | Layout Preview hero | 保留 |
| 3 | Preview 右鍵選單（View Rendered HTML／Open DevTools） | 保留 |
| 4 | `.zul` 檔案圖示 | 保留 |
| 5 | Help ▸ ZK Feedback 選單 | 保留 |
| 6 | `lang-addon.xml` 補全 | 保留 |
| 7 | `zk.xml` 補全 | 保留 |
| 8 | `.zul` 元件標籤補全 | **下架**：與新圖 01（ZK 11 元件補全）重複 |
| 9 | 事件屬性補全（`onClick`…） | 保留 |
| 10 | `@global-command` 補全 | 保留 |
| 11 | 從 ZK Maven archetype 建立專案 | 保留 |
| 12 | 編輯器右鍵 Go To 選單 | 保留 |

尚待決定：文件網站要用哪幾張。
