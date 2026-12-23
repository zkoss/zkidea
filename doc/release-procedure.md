# 發佈 zkidea（外掛＋launcher）— 執行程序

每次發佈 `v<VER>` 都照這份清單**依序**做。外掛和 launcher 一定**一起**發佈，用同一個版號、同一個 tag：
launcher 的獨立 jar 是給 zul-writer 技能（`zkoss-demo/agent-skill`）下載的，外掛 ZIP 裡也內含一份。
launcher 的細節步驟在 [release-launcher-procedure.md](release-launcher-procedure.md)，本文件只標出它插在哪裡。

> **為什麼有這份文件**：2.0.0 的發佈計畫只改了外掛版號，`zk-preview-launcher/build.gradle` 停在
> `2.0.0-SNAPSHOT`，推 tag 時 launcher workflow 拒發（run 49490015624），而外掛已經上架，
> 直到 Hawk 問起才發現。補救時只能把公開的 tag `v2.0.0` 強制移到補上版號的 commit。

### 只發佈 launcher（不發佈外掛）

Hawk 指定只發佈 launcher 時（2.1.0 是第一次），改走這條路，不做第 1 節的外掛版號與 change notes、第 3 節、第 5 節的 Marketplace 項目：

- [ ] 只把 `zk-preview-launcher/build.gradle` 的 `version` 改成 `'<VER>'`；`zkidea/build.gradle` 不動
- [ ] 經 PR 合併到 master 後，`withjdk.sh 17 ./gradlew :zk-preview-launcher:cleanTest :zk-preview-launcher:test`：0 failed、0 skipped
- [ ] `git tag -a v<VER> -m "zk-preview-launcher <VER>"` → `git push origin v<VER>`
- [ ] 第 4 節全部照做；Release 標題用 `gh release edit v<VER> --title "zk-preview-launcher <VER>"`
- [ ] 之後外掛的下一版要跳過 `<VER>`（tag 已被用掉），例如 launcher 2.1.0 之後外掛發 2.2.0

---

## 1. 版號與 change notes（發佈前，commit 到 master）

- [ ] `zkidea/build.gradle` 的 `version` 改成 `'<VER>'`
- [ ] `zk-preview-launcher/build.gradle` 的 `version` 改成 `'<VER>'`（**兩個都要改**；workflow 會拒發版號與 tag 不一致的 launcher）
- [ ] `zkidea/src/main/resources/META-INF/plugin.xml` 的 `<change-notes>` 新增 `<p><VER></p>`，分 **New features**、**Bug fixes** 兩組
- [ ] change notes 文字交 Hawk 審過

## 2. 驗證（在要發佈的 commit 上）

- [ ] `withjdk.sh 17 ./gradlew cleanTest test runPluginVerifier`，從 `build/test-results` 讀數字：0 failed、0 skipped
- [ ] verifier 報告沒有新的 compatibility problem（deprecated／experimental 清單和上一版逐檔比對）
- [ ] 行為有變的功能，Hawk 已在 `runIde` 手動驗過

## 3. 建置與上架外掛

- [ ] `withjdk.sh 17 ./gradlew buildPlugin`，確認 `zkidea/build/distributions/zkidea-<VER>.zip` 裡的 `plugin.xml` 版號和 change notes 正確
- [ ] `git push origin master`
- [ ] `git tag -a v<VER> -m "zkidea <VER>"` → `git push origin v<VER>`
- [ ] `withjdk.sh 17 ./gradlew publishPlugin`（token 讀 `~/.gradle/gradle.properties` 的 `intellijPublishToken`）

## 4. launcher（tag 推上去之後，**不可省略**）

- [ ] `gh run list --workflow "Release zk-preview-launcher" --limit 3`：這個 tag 的 run 必須是 **success**；沒跑就手動觸發，失敗就先修好再往下
- [ ] `gh release view v<VER> --json assets`：同時有 `zk-preview-launcher-<VER>.jar` 和 `.jar.sha256`
- [ ] 照 [release-launcher-procedure.md](release-launcher-procedure.md) 第 6 節步驟 4–8：從已發佈的 `.sha256` 取 digest、更新 agent-skill 的 `preview-zul.py`、清快取驗證下載、跑合約套件。agent-skill 的改動交給負責它的 session 或維護者 push

## 5. GitHub Release 與 Marketplace 頁面

- [ ] Release 由 launcher workflow 建立；**不要**用本機 `gh release create`。workflow 跑完後用 `gh release edit v<VER>` 改標題（例如「zkidea <VER>」）和說明（由 change notes 轉成 Markdown），再 `gh release upload v<VER> zkidea/build/distributions/zkidea-<VER>.zip` 附上外掛 ZIP
- [ ] JetBrains 審核通過（`https://plugins.jetbrains.com/api/plugins/7855/updates?size=1` 的 `approve` 為 true）
- [ ] 有新功能截圖時，依 [marketplace-screenshot-standard.md](marketplace-screenshot-standard.md) 製作，由 Hawk 在 Marketplace 後台 Media 上傳

## 6. 完成條件

以下全部成立才算發佈完成：

- [ ] Marketplace 上 `<VER>` 已審核通過
- [ ] tag `v<VER>` 指向的 commit 裡，兩個 `build.gradle` 的版號都是 `<VER>`
- [ ] Release `v<VER>` 有三個附檔：外掛 ZIP、launcher jar、launcher `.sha256`
- [ ] agent-skill 已改釘 `<VER>`，或已交給負責的 session 並記下交接內容
