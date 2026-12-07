package com.taro.chalkboard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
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

    // ---------- 調色盤：內建顏色 + 自訂顏色 + 「＋」 ----------

    private val prefs by lazy { getSharedPreferences("draw", MODE_PRIVATE) }

    /** 自訂顏色存在手機裡，最新的排前面。 */
    private var customColors: MutableList<Int>
        get() = prefs.getString(KEY_CUSTOM, "").orEmpty()
            .split(',').mapNotNull { it.toIntOrNull() }.toMutableList()
        set(value) = prefs.edit().putString(KEY_CUSTOM, value.joinToString(",")).apply()

    private fun setupPalette() {
        rebuildPalette()
        selectColor(colors[0])
    }

    private fun rebuildPalette() {
        val palette = findViewById<LinearLayout>(R.id.palette)
        palette.removeAllViews()
        swatches.clear()
        val density = resources.displayMetrics.density
        val size = (36 * density).toInt()
        val margin = (6 * density).toInt()
        fun params() = LinearLayout.LayoutParams(size, size).apply { setMargins(margin, 0, margin, 0) }

        val custom = customColors
        (colors + custom).forEach { color ->
            val v = View(this)
            v.layoutParams = params()
            v.tag = color
            v.setOnClickListener { selectColor(color) }
            if (color in custom && color !in colors) {
                v.setOnLongClickListener { confirmDeleteColor(color); true }
            }
            swatches.add(v)
            palette.addView(v)
        }

        val add = TextView(this).apply {
            layoutParams = params()
            text = "＋"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            contentDescription = "自訂顏色"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke((1.5f * density).toInt(), Color.GRAY, 4 * density, 3 * density)
            }
            setOnClickListener { showColorPicker() }
        }
        palette.addView(add)
        refreshSwatches()
    }

    private fun selectColor(color: Int) {
        board.penColor = color
        refreshSwatches()
    }

    private fun refreshSwatches() {
        val density = resources.displayMetrics.density
        swatches.forEach { v ->
            val swatchColor = v.tag as Int
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                if (swatchColor == board.penColor) setStroke((4 * density).toInt(), Color.rgb(0xC8, 0x8B, 0x3A))
                else setStroke((1 * density).toInt(), Color.GRAY)
            }
        }
    }

    private fun confirmDeleteColor(color: Int) {
        MaterialAlertDialogBuilder(this)
            .setMessage("要刪掉這個自訂顏色嗎？")
            .setPositiveButton("刪除") { _, _ ->
                customColors = customColors.apply { remove(color) }
                if (board.penColor == color) board.penColor = colors[0]
                rebuildPalette()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 用色相、飽和度、亮度三條滑桿調出顏色，預覽是畫在黑板底色上的粉筆圓點。 */
    private fun showColorPicker() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val hsv = FloatArray(3).also { Color.colorToHSV(board.penColor, it) }
        val previewDot = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
        }
        val preview = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(ChalkboardView.BOARD_COLOR)
            }
            addView(previewDot)
        }
        fun currentColor() = Color.HSVToColor(hsv)
        fun updatePreview() {
            previewDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(currentColor())
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), 0)
            addView(preview)
        }
        fun addSlider(label: String, max: Int, initial: Int, onChange: (Int) -> Unit) {
            content.addView(TextView(this).apply {
                text = label
                setPadding(0, dp(12), 0, 0)
            })
            content.addView(SeekBar(this).apply {
                this.max = max
                progress = initial
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                        onChange(value)
                        updatePreview()
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            })
        }
        addSlider("色相", 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        addSlider("飽和度", 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        addSlider("亮度", 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        updatePreview()

        MaterialAlertDialogBuilder(this)
            .setTitle("自訂顏色")
            .setView(content)
            .setPositiveButton("使用這個顏色") { _, _ ->
                val color = currentColor()
                if (color !in colors) {
                    customColors = customColors.apply {
                        remove(color)
                        add(0, color)
                        while (size > MAX_CUSTOM) removeAt(lastIndex)
                    }
                }
                board.penColor = color
                rebuildPalette()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private companion object {
        const val KEY_CUSTOM = "custom_colors"
        const val MAX_CUSTOM = 8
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
