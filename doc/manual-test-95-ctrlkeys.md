# 手動測試：`ctrlKeys` 補全與檢查（#95）

自動化測試（`CtrlKeysSyntaxTest`、`CtrlKeysHighlightingTest`、`CtrlKeysCompletionTest`）已涵蓋 AC-1～AC-10。這份步驟是在真的 IDE 裡再看一次，確認警告的位置與文字、補全清單和使用者看到的一致。

## 準備

1. 在 repo 根目錄執行 `withjdk.sh 17 ./gradlew runIde`，等 sandbox IDE 開好。
2. 在 sandbox IDE 用 **File → Open** 開 `manual-test-zk11` 資料夾，讓 Maven 匯入完成（右下角進度條跑完）。
3. 打開 `src/main/webapp/ctrlkeys.zul`，切到純文字編輯器（不需要 Layout Preview）。

警告是黃色底線（WARNING）。把滑鼠移到底線上可看到訊息。也可開 **Problems** 工具視窗（⌘6）看整份檔案的清單。

## A. 沒有警告的值

| # | 行 | 預期 |
|---|---|---|
| A1 | `<borderlayout … ctrlKeys="^k^h#f1@x%s$#down">` | 沒有任何底線（AC-3、AC-10） |
| A2 | `<window ctrlKeys="^K#Home#space#tab"/>` | 沒有底線（大小寫不分，AC-4） |
| A3 | `<window ctrlKeys="^@k"/>` | 沒有底線（不同修飾鍵組合，D1） |
| A4 | `<window viewModel="@id('vm')" ctrlKeys="@load(vm.keys)"/>` | 沒有底線（binding 不檢查，AC-9） |
| A5 | `<window ctrlKeys="${keys}"/>` | 沒有底線（EL 不檢查，AC-9） |
| A6 | `<window ctrlKeys=""/>` | 沒有底線（空值合法） |
| A7 | `<n:div ctrlKeys="k"/>` | 沒有底線（native 標籤不檢查） |

## B. 有警告的值

每一列只應有列出的底線，底線範圍正好蓋住「底線範圍」那欄的字元，不多也不少。

| # | 行 | 底線範圍 | 訊息包含 |
|---|---|---|---|
| B1 | `ctrlKeys="$a"` | `$a` | `Shift ($) supports only navigation keys`（AC-5） |
| B2 | `ctrlKeys="#f13"` | `#f13` | `Unknown navigation key "#f13"`（AC-6） |
| B3 | `ctrlKeys="#pageup"` | `#pageup` | `Unknown navigation key "#pageup"`（AC-6） |
| B4 | `ctrlKeys="#homex"` | `#homex` | `Unknown navigation key "#homex"` |
| B5 | `ctrlKeys="^"` | `^` | `is missing a key`（AC-7） |
| B6 | `ctrlKeys="^k@"` | `@` | `is missing a key`（AC-7） |
| B7 | `ctrlKeys="k"` | `k` | `needs a modifier`（AC-8） |
| B8 | `ctrlKeys="^^k"` | `^^k` | `Repeated modifier` |
| B9 | `<textbox ctrlKeys="^k k$a#pageup"/>` | 四段：空白、`k`、`$a`、`#pageup` | 依序為 `Unexpected character " "`、`needs a modifier`、`Shift ($)…`、`Unknown navigation key` |
| B10 | `<textbox ctrlKeys="^k#"/>`（檔案開頭的補全範例） | `#` | `"#" needs a navigation key name` |

## C. 補全

| # | 操作 | 預期 |
|---|---|---|
| C1 | 在 B10 那行的 `#` 後面按 Ctrl+Space | 列出 25 個名稱：`home end ins del left right up down pgup pgdn bak tab space f1`～`f12`（AC-1） |
| C2 | 接著打 `f` | 清單只剩 `f1`～`f12`，沒有 `left`、`ins` 等 |
| C3 | 選 `f5` 按 Enter | 值變成 `^k#f5`，B10 的底線消失 |
| C4 | 在 A1 那行值的最後加上 `$#`，再按 Ctrl+Space | 同 C1 的 25 個名稱（AC-2） |
| C5 | 在任一 `title="#"` 裡按 Ctrl+Space（可自己加一個 `<window title="#"/>`） | 不出現導覽鍵名稱 |

C3、C4、C5 改過的內容測完後用 ⌘Z 還原，或不存檔關閉。

## D. 其他檔案不受影響

| # | 操作 | 預期 |
|---|---|---|
| D1 | 打開 `src/main/webapp/no-xmlns.zul` | `borderlayout` 的 `ctrlKeys="^k#f1"` 沒有底線 |
| D2 | 在 `src/main/webapp/WEB-INF/zk.xml` 任一標籤加上 `ctrlKeys="k"` | 沒有本功能的警告（只檢查 `.zul`）。測完還原 |

## 結果紀錄

| 區塊 | 通過 / 不通過 | 備註 |
|---|---|---|
| A | 通過 | 2026-12-09 runIde，Hawk 確認 |
| B | 通過 | 2026-12-09 runIde，Hawk 確認 |
| C | 通過 | 2026-12-09 runIde，Hawk 確認 |
| D | 通過 | 2026-12-09 runIde，Hawk 確認 |
