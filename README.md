# 小黑板 App（第一版）

在手機上用手指畫一張黑板，勾選一位或多位好友送出；對方手機會跳通知，桌面小工具也會換成你畫的黑板。

## 這一版有什麼

- **註冊 / 登入**：Email + 密碼。註冊時填的暱稱就是朋友看到的名字。
- **好友**：每個人有一組 6 碼好友代碼。輸入朋友的代碼就會互相加好友（雙方會同時出現在對方名單裡）。名單上長按可以刪除好友。
- **畫黑板**：6 種粉筆顏色、粗細滑桿、復原、清除。畫布是正方形。
- **板擦**：調色盤最左邊的板擦可以擦掉筆跡。板擦會越用越髒（外圈的環和毛氈顏色會顯示髒度），越髒越擦不乾淨，還會抹出一層粉筆灰。拿著手機用力甩一下就是「拍板擦」，拍 7~8 下就乾淨；不方便甩的時候，長按板擦可以用手指拍。
- **傳送**：可以勾選一位或多位好友。
- **收件**：主畫面會列出最近 30 張收到的黑板。
- **桌面小工具**：顯示最新一張黑板和寄件人、時間，點一下會打開 App。
- **即時推播**：朋友一送出，雲端函式就推播到你的手機，手機會自動下載黑板、更新小工具、跳出通知。
- **備援**：就算推播沒到（雲端函式被關掉、網路問題等），手機每 15 分鐘也會自己檢查一次，有新黑板一樣會更新並通知。

## 資料夾內容

```
chalkboard-app/
├─ app/                  Android App 程式（用 Android Studio 開啟整個 chalkboard-app 資料夾）
└─ firebase/
   ├─ firestore.rules    資料庫安全規則
   ├─ firebase.json      Firebase 部署設定
   └─ functions/         即時推播用的雲端函式
```

---

## 一、Firebase 設定（只要做一次）

如果你已經照之前的訊息做完「建立專案、新增 Android 應用程式、開啟電子郵件/密碼登入、建立 Firestore（asia-east1）」，就從第 4 步開始。

1. 到 <https://console.firebase.google.com> 建立專案。
2. 新增 Android 應用程式，**套件名稱填 `com.taro.chalkboard`**，下載 `google-services.json`。
3. Build → Authentication → 登入方式 → 啟用「電子郵件/密碼」。
   Build → Firestore Database → 建立資料庫 → 位置 `asia-east1` → 正式版模式。
4. **升級到 Blaze 方案**（即時推播需要）：專案左下角「Spark」旁的「升級」→ 選 Blaze → 綁信用卡。
   - Blaze 有每月免費額度（雲端函式每月 200 萬次呼叫），你們幾個朋友用，實際上應該是 0 元。
   - **建議馬上設預算提醒**：升級畫面或 Google Cloud 的「帳單 → 預算與快訊」設一個 1 美元的預算，超過會寄信通知你。
   - 注意：Blaze 超過免費額度時**不會自動停止**，而是開始計費。如果哪天收到預算提醒、想停掉推播，只要刪掉雲端函式就好（見下面「停掉推播」），App 會自動改成每 15 分鐘檢查並通知，不需要改程式。
5. 推播（Cloud Messaging）不用另外開，Firebase 預設就有。

## 二、上傳安全規則和雲端函式

這一步要用指令列工具。

1. 安裝 **Node.js 22 LTS**：<https://nodejs.org> 下載安裝，一路下一步。
2. 打開「命令提示字元」（Windows）或「終端機」（Mac），輸入：
   ```
   npm install -g firebase-tools
   firebase login
   ```
   會開瀏覽器，用你的 Google 帳號登入並允許。
3. 進到 `chalkboard-app/firebase` 資料夾（把資料夾拖進終端機視窗就會出現路徑）：
   ```
   cd 你的路徑/chalkboard-app/firebase
   firebase use --add
   ```
   從清單選你剛建立的專案，別名隨便打（例如 `default`）。
4. 安裝函式需要的套件並部署：
   ```
   cd functions
   npm install
   cd ..
   firebase deploy
   ```
   第一次部署會問要不要開啟一些 Google Cloud 服務，都選 Yes。如果問到「container images 要保留幾天」，直接按 Enter 用預設值（會自動清掉舊檔，避免產生儲存費用）。
   看到 `Deploy complete!` 就成功了。之後如果規則或函式有改，再跑一次 `firebase deploy` 就好。

## 三、編譯並安裝到你的手機

1. 打開 Android Studio → **Open** → 選 `chalkboard-app` 資料夾（不是 app 資料夾）。
2. 把下載的 `google-services.json` 複製到 `chalkboard-app/app/` 裡面（跟 `build.gradle.kts` 同一層）。
3. 等 Android Studio 右下角跑完「Gradle Sync」（第一次會下載很多東西，可能要 5～15 分鐘）。
   - 如果跳出「建議升級 Android Gradle Plugin」，可以先按「Remind me later / 不要」。
4. 手機用 USB 線接電腦（要先開「USB 偵錯」），手機上跳出「允許 USB 偵錯嗎？」選允許。
5. Android Studio 上方工具列選到你的手機，按綠色 ▶ 執行。App 就會裝到手機並打開。

## 四、做成 APK 傳給朋友

1. Android Studio 選單：**Build → Build App Bundle(s) / APK(s) → Build APK(s)**。
2. 完成後右下角會跳通知，點「locate」，檔案在 `app/build/outputs/apk/debug/app-debug.apk`。
3. 用 LINE、Google 雲端硬碟等方式傳給朋友。朋友在手機上點開安裝，若提示「不明來源」就允許。
4. **之後更新版本**：你每次都用同一台電腦編譯的話，朋友直接裝新 APK 就會覆蓋更新，資料不會不見。（換電腦編譯的話簽章不同，朋友要先解除安裝舊版。）

## 五、開始使用

1. 打開 App → 填暱稱、Email、密碼 → 註冊。
2. 第一次會問要不要允許通知 → 選「允許」，不然收不到新黑板的通知。
3. 主畫面上方有你的好友代碼，按「好友」→「分享」可以直接傳給朋友。
4. 朋友在「好友」頁輸入你的代碼 → 加好友，你們就互為好友了。
5. 在手機桌面空白處長按 → 小工具 → 找「小黑板」→ 拖到桌面。
6. 按「畫黑板」→ 畫好 → 「傳送」→ 勾選要給誰 → 送出。

## 常見問題

- **收不到通知 / 小工具沒更新**：部分手機（小米、OPPO、vivo、華為等）會把背景 App 關掉。到「設定 → 應用程式 → 小黑板 → 電池」改成「不限制」或「允許背景活動」。打開 App 也會立刻更新。
- **「傳送失敗：PERMISSION_DENIED」**：通常是安全規則沒部署成功，重跑一次 `firebase deploy`；或對方已經把你刪除好友了。
- **登入時說找不到 Email**：先按「註冊新帳號」。
- **停掉推播**（例如不想再用 Blaze）：在 `firebase` 資料夾執行 `firebase functions:delete notifyNewBoard`。App 會改成只靠每 15 分鐘的背景檢查（一樣會跳通知），然後就可以在 Firebase 控制台降回 Spark 方案。

## 第一版先做的假設（之後都可以改）

- 登入用 Email + 密碼（沒有用 Google 帳號登入，因為那要多設定電腦的簽章指紋）。
- 加好友用 6 碼代碼，加了就是雙向好友，不需要對方同意。
- 一次可以送給一位或多位好友；沒有「群組黑板」。
- 黑板存成約 720×720 的壓縮圖片放在 Firestore（不用要另外付費的 Cloud Storage），一張大概幾十 KB。
- 小工具只顯示「最新一張」，不分寄件人。
- 一支手機登入一個帳號；同一個帳號登入第二支手機時，推播只會送到最後登入的那支（另一支靠 15 分鐘檢查）。
- 舊黑板不會自動刪除。

## Firestore 資料結構（給好奇的人）

| 路徑 | 內容 |
|---|---|
| `codes/{好友代碼}` | `uid`, `name` |
| `users/{uid}` | `name`, `code` |
| `users/{uid}/friends/{好友uid}` | `name` |
| `tokens/{uid}` | `token`（推播代號，只有自己看得到） |
| `inbox/{收件人uid}/items/{id}` | `from`, `fromName`, `image`, `createdAt` |
| `inboxMeta/{收件人uid}` | `latestId`, `from`, `fromName`, `createdAt` |

寄一張黑板時，App 會寫入 `inbox` 和 `inboxMeta`；雲端函式看到 `inboxMeta` 變動就推播給收件人。
