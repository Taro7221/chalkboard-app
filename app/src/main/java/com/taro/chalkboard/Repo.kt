package com.taro.chalkboard

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import java.util.Date

/**
 * 所有跟 Firebase 打交道的程式都在這裡。
 *
 * Firestore 資料結構：
 *   codes/{好友代碼}              -> { uid, name }            用代碼找人
 *   users/{uid}                   -> { name, code }           個人資料
 *   users/{uid}/friends/{好友uid} -> { name }                 好友名單（雙向各存一份）
 *   inbox/{收件人uid}/items/{id}  -> { from, fromName, image, createdAt }  收到的黑板
 *   inboxMeta/{收件人uid}         -> { latestId, from, fromName, createdAt } 最新一張的小索引，給小工具省流量用
 *   tokens/{uid}                  -> { token }                推播用的手機代號，只有自己和雲端函式看得到
 */
object Repo {
    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    val uid: String? get() = auth.currentUser?.uid

    data class Profile(val name: String, val code: String)
    data class Friend(val uid: String, val name: String)
    class Board(val id: String, val fromName: String, val image: ByteArray, val createdAt: Date?)

    // 去掉容易看錯的 0/O、1/I
    private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private fun requireUid(): String = uid ?: throw IllegalStateException("尚未登入")
    private fun friendsRef(owner: String): CollectionReference =
        db.collection("users").document(owner).collection("friends")

    suspend fun register(email: String, password: String, name: String) {
        auth.createUserWithEmailAndPassword(email, password).await()
        createProfile(name)
    }

    suspend fun login(email: String, password: String) {
        auth.signInWithEmailAndPassword(email, password).await()
        if (myProfile() == null) createProfile(email.substringBefore('@'))
    }

    suspend fun createProfile(name: String): Profile {
        val me = requireUid()
        repeat(10) {
            val code = (1..6).map { CODE_CHARS.random() }.joinToString("")
            val codeRef = db.collection("codes").document(code)
            val ok = db.runTransaction<Boolean> { tx ->
                if (tx.get(codeRef).exists()) {
                    false
                } else {
                    tx.set(codeRef, mapOf("uid" to me, "name" to name))
                    tx.set(db.collection("users").document(me), mapOf("name" to name, "code" to code))
                    true
                }
            }.await()
            if (ok) return Profile(name, code)
        }
        throw IllegalStateException("產生好友代碼失敗，請再試一次")
    }

    suspend fun myProfile(): Profile? {
        val me = uid ?: return null
        val snap = db.collection("users").document(me).get().await()
        if (!snap.exists()) return null
        return Profile(snap.getString("name") ?: "", snap.getString("code") ?: "")
    }

    suspend fun addFriendByCode(rawCode: String, myName: String): Friend {
        val me = requireUid()
        val code = rawCode.trim().uppercase()
        if (code.isEmpty()) throw IllegalArgumentException("請輸入好友代碼")
        val snap = db.collection("codes").document(code).get().await()
        val other = snap.getString("uid") ?: throw IllegalArgumentException("找不到這個好友代碼")
        if (other == me) throw IllegalArgumentException("這是你自己的代碼喔")
        val name = snap.getString("name") ?: "朋友"
        db.batch().apply {
            set(friendsRef(me).document(other), mapOf("name" to name))
            set(friendsRef(other).document(me), mapOf("name" to myName))
        }.commit().await()
        return Friend(other, name)
    }

    suspend fun removeFriend(other: String) {
        val me = requireUid()
        db.batch().apply {
            delete(friendsRef(me).document(other))
            delete(friendsRef(other).document(me))
        }.commit().await()
    }

    suspend fun friends(): List<Friend> {
        val me = requireUid()
        return friendsRef(me).get().await().documents
            .map { Friend(it.id, it.getString("name") ?: "朋友") }
            .sortedBy { it.name }
    }

    /** 把一張黑板同時送給好幾位朋友。 */
    suspend fun sendBoard(image: ByteArray, myName: String, to: List<String>) {
        val me = requireUid()
        val batch = db.batch()
        for (r in to) {
            val item = db.collection("inbox").document(r).collection("items").document()
            batch.set(
                item, mapOf(
                    "from" to me,
                    "fromName" to myName,
                    "image" to Blob.fromBytes(image),
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.set(
                db.collection("inboxMeta").document(r), mapOf(
                    "from" to me,
                    "fromName" to myName,
                    "latestId" to item.id,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            )
        }
        batch.commit().await()
    }

    /** 存下這支手機的推播代號，雲端函式靠它把通知送到這支手機。 */
    suspend fun saveFcmToken(token: String? = null) {
        val me = uid ?: return
        val t = token ?: FirebaseMessaging.getInstance().token.await()
        db.collection("tokens").document(me).set(mapOf("token" to t)).await()
    }

    /** 登出前呼叫，別讓這支手機繼續收到這個帳號的通知。 */
    suspend fun clearFcmToken() {
        val me = uid ?: return
        db.collection("tokens").document(me).delete().await()
    }

    fun inboxQuery(me: String): Query =
        db.collection("inbox").document(me).collection("items")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(30)

    fun toBoard(doc: DocumentSnapshot): Board? {
        val blob = doc.getBlob("image") ?: return null
        return Board(
            id = doc.id,
            fromName = doc.getString("fromName") ?: "",
            image = blob.toBytes(),
            createdAt = doc.getTimestamp("createdAt")?.toDate(),
        )
    }
}
