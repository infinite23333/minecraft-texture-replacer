麥塊材質替換
Minecraft Java 版 Fabric,支援1.21.x 26.x
*演示影片我還在錄，可能有點正確

檔案

|1.21.x |texture-replacer-1.21-1.0.0.jar
| 26.x| texture-replacer-26-1.0.0.jar
支援mod menu

開啟

遊戲內按 K ,按鍵在遊戲設定修改.
mod menu裡改

導入材質

- 素材庫資料夾位於 遊戲目錄下的 `texture-replacer-library`資料夾，非相對路徑 `.minecraft`。
- 畫面右側有 PNG 素材庫列表，開畫面時讀取該資料夾內的 PNG
- 匯入 PNG這個按鈕 會開 Windows 檔案對話框，但是開啓不了，沒有影響，這個我認

替換
不是透過mod內建材質包，要去遊戲裡的材質包選項選擇。
在低設備上替換全部材質會很卡，騙你的，高配也一樣。
我的記憶體只有16g，加上爲了免費獲得token下了好多agent，全是chromuium的，佔用高的嚇人，媽的不會用webview2嗎，每個agent都單開一個內核，關掉了窗口還繼續渲染前端，在全部替換的時候直接卡退了。
- 單獨替換：就是選一個方塊，選擇材質，然後替換
- 批量替換：選一張 PNG 後，可選全部／方塊／非方塊預設，或逐項勾選方塊、物品、實體、介面、特效、其他；可用關鍵字排除。選全部連標題都替換
- 已套用：列出目前替換，可搜尋、逐項還原或全部還原。

檔案位置

- 材質包：`<遊戲目錄>/resourcepacks/TextureReplacer/`
- PNG 素材庫：`<遊戲目錄>/texture-replacer-library/`
- 狀態：`<遊戲目錄>/config/texturereplacer/state.json`

協議：MITNC1.0 也叫麻省理工學院沒有克勞德 似乎不算開源協議吧 雖然新版出了但是我不用
