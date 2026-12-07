package com.taro.chalkboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

/** 主畫面：顯示自己的好友代碼和收到的黑板。 */
class MainActivity : AppCompatActivity() {

    private var listener: ListenerRegistration? = null
    private val adapter = BoardAdapter()
    private lateinit var emptyText: TextView
    private lateinit var profileText: TextView
    private val askNotification =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        emptyText = findViewById(R.id.text_empty)
        profileText = findViewById(R.id.text_profile)
        val list = findViewById<RecyclerView>(R.id.list_boards)
        list.layoutManager = GridLayoutManager(this, 2)
        list.adapter = adapter

        findViewById<Button>(R.id.btn_draw).setOnClickListener {
            startActivity(Intent(this, DrawActivity::class.java))
        }
        findViewById<Button>(R.id.btn_friends).setOnClickListener {
            startActivity(Intent(this, FriendsActivity::class.java))
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        lifecycleScope.launch {
            try {
                Repo.saveFcmToken()
            } catch (e: Exception) {
                // 沒存成功也沒關係，還有 15 分鐘檢查
            }
        }

        lifecycleScope.launch {
            try {
                val p = Repo.myProfile() ?: Repo.createProfile(
                    Repo.auth.currentUser?.email?.substringBefore('@') ?: "我"
                )
                profileText.text = "嗨，${p.name}！你的好友代碼：${p.code}"
            } catch (e: Exception) {
                profileText.text = "讀取個人資料失敗：${e.message}"
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val me = Repo.uid ?: return
        RefreshWorker.schedule(this)
        // App 開著的時候即時監聽新黑板，順便更新桌面小工具。
        listener = Repo.inboxQuery(me).addSnapshotListener { snap, err ->
            if (err != null) {
                emptyText.text = "讀取失敗：${err.message}"
                emptyText.visibility = View.VISIBLE
                return@addSnapshotListener
            }
            val boards = snap?.documents?.mapNotNull { Repo.toBoard(it) } ?: emptyList()
            adapter.submit(boards)
            emptyText.text = "還沒有收到黑板。\n把好友代碼給朋友，請他畫一張給你吧！"
            emptyText.visibility = if (boards.isEmpty()) View.VISIBLE else View.GONE
            boards.firstOrNull()?.let { WidgetStore.save(this, it) }
        }
    }

    override fun onStop() {
        super.onStop()
        listener?.remove()
        listener = null
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_logout) {
            lifecycleScope.launch {
                try {
                    Repo.clearFcmToken()
                } catch (e: Exception) {
                    // 忽略
                }
                Repo.auth.signOut()
                WidgetStore.clear(this@MainActivity)
                startActivity(Intent(this@MainActivity, LoginActivity::class.java))
                finish()
            }
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private class BoardAdapter : RecyclerView.Adapter<BoardAdapter.Holder>() {
        private var items: List<Repo.Board> = emptyList()
        private val fmt = SimpleDateFormat("M/d HH:mm", Locale.getDefault())

        fun submit(list: List<Repo.Board>) {
            items = list
            notifyDataSetChanged()
        }

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val image: ImageView = v.findViewById(R.id.item_image)
            val caption: TextView = v.findViewById(R.id.item_caption)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_board, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val b = items[position]
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            holder.image.setImageBitmap(BitmapFactory.decodeByteArray(b.image, 0, b.image.size, opts))
            val time = b.createdAt?.let { fmt.format(it) } ?: ""
            holder.caption.text = "${b.fromName}  $time"
        }
    }
}
