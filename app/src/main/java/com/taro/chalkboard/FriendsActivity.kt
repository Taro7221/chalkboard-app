package com.taro.chalkboard

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** 好友頁：顯示自己的代碼、用代碼加好友、長按刪除好友。 */
class FriendsActivity : AppCompatActivity() {

    private var profile: Repo.Profile? = null
    private var friends: List<Repo.Friend> = emptyList()
    private lateinit var listAdapter: ArrayAdapter<String>
    private lateinit var emptyText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_friends)
        title = "好友"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val codeText = findViewById<TextView>(R.id.text_my_code)
        val input = findViewById<EditText>(R.id.input_code)
        val addBtn = findViewById<Button>(R.id.btn_add)
        val list = findViewById<ListView>(R.id.list_friends)
        emptyText = findViewById(R.id.text_no_friends)

        listAdapter = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf<String>())
        list.adapter = listAdapter

        findViewById<Button>(R.id.btn_share_code).setOnClickListener {
            val code = profile?.code ?: return@setOnClickListener
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "來黑板 App 加我好友！我的好友代碼是 $code")
            }
            startActivity(Intent.createChooser(send, "分享好友代碼"))
        }

        addBtn.setOnClickListener {
            val me = profile ?: return@setOnClickListener
            addBtn.isEnabled = false
            lifecycleScope.launch {
                try {
                    val f = Repo.addFriendByCode(input.text.toString(), me.name)
                    input.setText("")
                    Toast.makeText(this@FriendsActivity, "已加入 ${f.name}", Toast.LENGTH_SHORT).show()
                    reload()
                } catch (e: Exception) {
                    Toast.makeText(this@FriendsActivity, e.message ?: "加入失敗", Toast.LENGTH_LONG).show()
                } finally {
                    addBtn.isEnabled = true
                }
            }
        }

        list.setOnItemLongClickListener { _, _, position, _ ->
            val f = friends[position]
            MaterialAlertDialogBuilder(this)
                .setMessage("要刪除好友 ${f.name} 嗎？")
                .setPositiveButton("刪除") { _, _ ->
                    lifecycleScope.launch {
                        try {
                            Repo.removeFriend(f.uid)
                            reload()
                        } catch (e: Exception) {
                            Toast.makeText(this@FriendsActivity, "刪除失敗：${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                .setNegativeButton("取消", null)
                .show()
            true
        }

        lifecycleScope.launch {
            try {
                profile = Repo.myProfile()
                codeText.text = profile?.code ?: "—"
            } catch (e: Exception) {
                codeText.text = "讀取失敗"
            }
            reload()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private suspend fun reload() {
        try {
            friends = Repo.friends()
        } catch (e: Exception) {
            Toast.makeText(this, "讀取好友失敗：${e.message}", Toast.LENGTH_LONG).show()
        }
        listAdapter.clear()
        listAdapter.addAll(friends.map { it.name })
        emptyText.visibility = if (friends.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
    }
}
