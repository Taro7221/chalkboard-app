package com.taro.chalkboard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/** 畫黑板、選好友、送出。 */
class DrawActivity : AppCompatActivity() {

    private lateinit var board: ChalkboardView
    private lateinit var sendBtn: Button
    private val swatches = mutableListOf<View>()

    private val colors = listOf(
        Color.WHITE,
        Color.rgb(0xFF, 0xE8, 0x73), // 黃
        Color.rgb(0xFF, 0x9E, 0xC7), // 粉紅
        Color.rgb(0x8F, 0xD3, 0xFF), // 藍
        Color.rgb(0xA8, 0xE6, 0xA1), // 綠
        Color.rgb(0xFF, 0xB3, 0x6B), // 橘
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_draw)
        title = "畫黑板"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        board = findViewById(R.id.board)
        sendBtn = findViewById(R.id.btn_send)
        setupPalette()

        val density = resources.displayMetrics.density
        findViewById<SeekBar>(R.id.seek_width).apply {
            max = 40
            progress = 8
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                    board.penWidth = value.coerceAtLeast(2) * density
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }

        findViewById<Button>(R.id.btn_undo).setOnClickListener { board.undo() }
        findViewById<Button>(R.id.btn_clear).setOnClickListener {
            if (board.isEmpty) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setMessage("要把整塊黑板擦乾淨嗎？")
                .setPositiveButton("擦掉") { _, _ -> board.clear() }
                .setNegativeButton("取消", null)
                .show()
        }
        sendBtn.setOnClickListener { chooseFriends() }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun setupPalette() {
        val palette = findViewById<LinearLayout>(R.id.palette)
        val density = resources.displayMetrics.density
        val size = (36 * density).toInt()
        val margin = (6 * density).toInt()
        colors.forEachIndexed { index, color ->
            val v = View(this)
            v.layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(margin, 0, margin, 0) }
            v.setOnClickListener { selectColor(index) }
            swatches.add(v)
            palette.addView(v)
        }
        selectColor(0)
    }

    private fun selectColor(index: Int) {
        board.penColor = colors[index]
        val density = resources.displayMetrics.density
        swatches.forEachIndexed { i, v ->
            // 先取出顏色：在 GradientDrawable.apply 裡面，`colors` 會指到 GradientDrawable 自己的 colors 屬性。
            val swatchColor = colors[i]
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                if (i == index) setStroke((4 * density).toInt(), Color.rgb(0xC8, 0x8B, 0x3A))
                else setStroke((1 * density).toInt(), Color.GRAY)
            }
        }
    }

    private fun chooseFriends() {
        if (board.isEmpty) {
            Toast.makeText(this, "先畫點東西吧", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val friends = try {
                Repo.friends()
            } catch (e: Exception) {
                Toast.makeText(this@DrawActivity, "讀取好友失敗：${e.message}", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (friends.isEmpty()) {
                Toast.makeText(this@DrawActivity, "你還沒有好友，先到「好友」頁加好友", Toast.LENGTH_LONG).show()
                return@launch
            }
            val checked = BooleanArray(friends.size) { friends.size == 1 }
            MaterialAlertDialogBuilder(this@DrawActivity)
                .setTitle("要傳給誰？")
                .setMultiChoiceItems(friends.map { it.name }.toTypedArray(), checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("送出") { _, _ ->
                    val to = friends.filterIndexed { i, _ -> checked[i] }
                    if (to.isEmpty()) {
                        Toast.makeText(this@DrawActivity, "沒有選任何人", Toast.LENGTH_SHORT).show()
                    } else {
                        send(to)
                    }
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun send(to: List<Repo.Friend>) {
        sendBtn.isEnabled = false
        sendBtn.text = "傳送中…"
        val image = board.exportImage()
        lifecycleScope.launch {
            try {
                val myName = Repo.myProfile()?.name ?: "朋友"
                Repo.sendBoard(image, myName, to.map { it.uid })
                Toast.makeText(this@DrawActivity, "已送給 ${to.joinToString("、") { it.name }}！", Toast.LENGTH_LONG).show()
                finish()
            } catch (e: Exception) {
                Toast.makeText(this@DrawActivity, "傳送失敗：${e.message}", Toast.LENGTH_LONG).show()
                sendBtn.isEnabled = true
                sendBtn.text = "傳送"
            }
        }
    }
}
