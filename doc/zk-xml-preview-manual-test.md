# 手動測試：Layout Preview 套用專案 `WEB-INF/zk.xml`（#81）

自動測試已涵蓋過濾規則與隔離（`ProjectZkXmlTest`、`ProjectZkXmlOverlayTest`、`PreferredThemeTest`、`PreviewServerKeyTest`），以及存檔 `zk.xml` 後重新準備預覽、停掉舊 launcher 的邏輯（`ZkXmlEventMatchTest`、`SupersededServerTest`、`ZkXmlSaveRefreshesPreviewTest`）。本文件只驗證「真正的 IDE 裡看得到」的部分：JCEF 預覽畫面、提示列、存檔後 JCEF 畫面換到新 launcher。

## 準備

1. 在 repo 根目錄啟動 sandbox IDE：`withjdk.sh 17 ./gradlew runIde`（同一時間只開一個 sandbox）。
2. 在 sandbox IDE 用 **File → Open** 開 `manual-test-zkxml/` 這個資料夾，等 Maven import 完成（右下角進度條消失）。
3. （對照組，可選）另開終端機：
   ```bash
   cd manual-test-zkxml
   mvn jetty:run
   ```
   瀏覽 `http://localhost:8080/zkxml-test/index.zul`，作為「真實 servlet container」的樣子。測完用 Ctrl+C 停掉。

每一步都記錄：通過 / 不通過 / 截圖。

## 測試案例

### M1 三項設定都生效

1. 開 `src/main/webapp/index.zul`，等右側預覽出現。
2. 檢查：

| 設定 | 預期畫面 |
|---|---|
| `org.zkoss.theme.preferred` = `sapphire` | window 標題列與按鈕是 sapphire 佈景（藍色標題），不是預設 iceblue |
| `<theme-uri>/css/custom.css</theme-uri>` | 第二個方塊有紅色虛線框 |
| `<embed>` 裡的 `<style>` | 第三個方塊是黃色背景 |

3. 若有開 Jetty 對照組，兩邊畫面應一致。

### M2 存檔 `zk.xml` 後，開著的預覽自動更新，舊 launcher 停掉

1. 預覽開著時，把 `WEB-INF/zk.xml` 的 `sapphire` 改成 `iceblue`，存檔。
2. 預期：**不必重開** `index.zul` 分頁，幾秒內預覽自動變成 iceblue 佈景。新 launcher 啟動要幾秒，這段時間仍顯示舊畫面，不會變成空白。
3. 確認舊 launcher 已停：在 repo 根目錄的終端機執行 `pgrep -f "zk-preview-launcher.*--webapp $PWD/manual-test-zkxml"`，應只印出一個 PID。
4. 同一 docroot 開兩個預覽：在 `src/main/webapp/` 新增 `second.zul`（內容 `<window title="second" border="normal"><button label="OK"/></window>`），打開它，讓 `index.zul` 與 `second.zul` 兩個預覽都顯示過一次。
5. 把 `sapphire` 改回，存檔。預期：兩個分頁都自動變回 sapphire，第 3 步的指令仍只印出一個 PID。
6. 刪掉 `second.zul`。

### M3 壞掉的 `zk.xml` 會在頁面上提示，且頁面照常渲染

1. 在 `WEB-INF/zk.xml` 刪掉 `</desktop-config>` 這個結束標籤，存檔。
2. 關掉 `index.zul` 分頁再打開。
3. 預期：
   - 預覽頂端出現黃色提示列，以 `ZK preview: WEB-INF/zk.xml could not be read (line …` 開頭，說明檔案被忽略。
   - 頁面仍正常渲染，但三項設定都**不**生效（iceblue、沒有紅框、沒有黃底），因為整份檔案被忽略。
   - 點提示列右側 `×` 可關閉它。
4. 把結束標籤補回，關掉再開分頁：提示列消失，M1 的三項設定恢復。

### M4 沒有 `zk.xml` 時與以前相同

1. 把 `WEB-INF/zk.xml` 暫時改名為 `zk.xml.bak`。
2. 關掉再開 `index.zul` 分頁。
3. 預期：頁面以 iceblue 渲染，沒有紅框、沒有黃底、**沒有**提示列。
4. 改回 `zk.xml`。

### M5 專案的 listener 與 class 設定不會被套用

1. 在 `WEB-INF/zk.xml` 的 `<zk>` 內加入：
   ```xml
   <listener>
       <listener-class>com.example.DoesNotExist</listener-class>
   </listener>
   <system-config>
       <ui-factory-class>com.example.DoesNotExist</ui-factory-class>
   </system-config>
   ```
2. 關掉再開 `index.zul` 分頁。
3. 預期：頁面與 M1 完全相同（三項設定仍生效）、沒有錯誤頁、沒有提示列。
   - 注意：這一步只確認「加了這些設定不會弄壞預覽」。這兩段確實沒被套用（專案 class 沒被載入），由自動測試 `ProjectZkXmlTest.projectHooksCannotReplaceTheIsolationHooks` 以 canary class 證明，畫面上看不出來。
4. 移除這兩段。

### M6 既有專案不受影響（回歸）

1. 在 sandbox IDE 開 `manual-test/`，打開 `src/main/webapp/index.zul`。
2. 預期：預覽與改版前相同（`manual-test` 的 `zk.xml` 只有 `debug-js`，不在允許清單內，所以不影響畫面），沒有提示列。

### M7 錯誤頁也顯示提示列

1. 照 M3 把 `WEB-INF/zk.xml` 弄壞（刪掉 `</desktop-config>`），存檔。
2. 在 `index.zul` 的 `<vlayout>` 內加一個未關閉的標籤（例如 `<label value="x">`），存檔。
3. 預期：預覽顯示格式化的錯誤頁，頁面頂端同時有黃色提示列，說明 `WEB-INF/zk.xml` 被忽略。
4. 還原兩個檔案，預覽回到 M1 的樣子。

### M8 改名或移動 `WEB-INF` 後預覽重新準備

1. 預覽開著時，在 Project 視窗把 `src/main/webapp/WEB-INF` 改名為 `WEB-INF-x`（Refactor → Rename）。
2. 預期：幾秒內預覽重新準備，變成 iceblue、沒有紅框與黃底（找不到 `zk.xml`）。
3. 改回 `WEB-INF`。預期：預覽自動恢復 M1 的三項設定，不必重開分頁。

## 選做：允許清單中較少用的兩項

### M9 `label-location`

1. 新增 `src/main/webapp/WEB-INF/my-labels.properties`，內容：`greeting=Hello from label location`。
2. 在 `WEB-INF/zk.xml` 加入：
   ```xml
   <system-config>
       <label-location>/WEB-INF/my-labels.properties</label-location>
   </system-config>
   ```
3. 在 `index.zul` 的 `<vlayout>` 內加一行 `<label value="${labels.greeting}"/>`。
4. 關掉再開分頁。預期：出現 `Hello from label location`。
5. 還原三個檔案。

### M10 `data-handler`

1. 在 `WEB-INF/zk.xml` 加入（格式見 ZK Configuration Reference 的 `client-config` 頁）：
   ```xml
   <client-config>
       <data-handler>
           <name>probe</name>
           <script>
           function (wgt, dataValue) {
               jq(wgt.$n()).css('outline', '4px solid green');
           }
           </script>
       </data-handler>
   </client-config>
   ```
2. 在 `index.zul` 的 `<vlayout>` 內加：
   ```xml
   <label xmlns:ca="client/attribute" ca:data-probe="on" value="data-handler target"/>
   ```
3. 關掉再開分頁。預期：`data-handler target` 這個 label 有綠色外框。
4. 還原兩個檔案。

## 結束

- 關閉 sandbox IDE；若有開 Jetty，Ctrl+C 停掉。
- 確認 `manual-test-zkxml/` 沒有殘留修改：`git status manual-test-zkxml`。
