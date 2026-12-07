// 有人寄黑板時（inboxMeta/{收件人uid} 被寫入），送一則即時推播到收件人的手機。
// 手機收到後會自己去下載黑板、更新桌面小工具、跳通知。
// 如果這個函式沒跑（關掉了、額度問題、推播沒送到），手機每 15 分鐘的背景檢查會補上。

const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { setGlobalOptions, logger } = require("firebase-functions/v2");
const admin = require("firebase-admin");

admin.initializeApp();

// 跟 Firestore 同一區（台灣），最多同時 2 個執行個體，避免意外大量用量。
setGlobalOptions({ region: "asia-east1", maxInstances: 2, memory: "256MiB" });

exports.notifyNewBoard = onDocumentWritten("inboxMeta/{uid}", async (event) => {
  const after = event.data && event.data.after && event.data.after.data();
  if (!after) return; // 被刪除就不用通知

  const uid = event.params.uid;
  const tokenDoc = await admin.firestore().doc(`tokens/${uid}`).get();
  const token = tokenDoc.get("token");
  if (!token) return;

  try {
    await admin.messaging().send({
      token,
      data: {
        type: "board",
        latestId: String(after.latestId || ""),
        fromName: String(after.fromName || ""),
      },
      android: { priority: "high" },
    });
  } catch (err) {
    const code = err && err.code;
    if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-argument") {
      // 對方已經解除安裝或登出，清掉舊代號
      await tokenDoc.ref.delete();
    } else {
      logger.warn("推播失敗，等手機背景檢查補上", err);
    }
  }
});
