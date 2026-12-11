package com.taro.chalkboard

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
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
import kotlin.math.sqrt

/** 畫黑板、選好友、送出。 */
class DrawActivity : AppCompatActivity() {

    private lateinit var board: ChalkboardView
    private lateinit var sendBtn: Button
    private lateinit var seekWidth: SeekBar
    private lateinit var eraserIcon: EraserIconView
    private lateinit var dust: DustView
    private val swatches = mutableListOf<View>()

    /** 粗細滑桿的位置，粉筆和板擦各記各的。 */
    private var chalkProgress = 8
    private var eraserProgress = 18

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
        dust = findViewById(R.id.dust)

        val density = resources.displayMetrics.density
        seekWidth = findViewById<SeekBar>(R.id.seek_width).apply {
            max = 40
            progress = chalkProgress
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                    if (board.tool == ChalkboardView.Tool.ERASER) {
                        eraserProgress = value
                        board.eraserWidth = value.coerceAtLeast(4) * 2 * density // 板擦比粉筆粗，最粗 80dp
                    } else {
                        chalkProgress = value
                        board.penWidth = value.coerceAtLeast(2) * density
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        board.eraserWidth = eraserProgress * 2 * density

        setupEraser()
        setupPalette()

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

    override fun onResume() {
        super.onResume()
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(patListener, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(patListener)
        prefs.edit().putFloat(KEY_DIRT, board.eraserDirt).apply()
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

        palette.addView(eraserIcon, params())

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
        board.tool = ChalkboardView.Tool.CHALK
        board.penColor = color
        seekWidth.progress = chalkProgress
        refreshSwatches()
    }

    private fun selectEraser() {
        board.tool = ChalkboardView.Tool.ERASER
        seekWidth.progress = eraserProgress
        refreshSwatches()
    }

    private fun refreshSwatches() {
        val density = resources.displayMetrics.density
        val chalk = board.tool == ChalkboardView.Tool.CHALK
        eraserIcon.selectedTool = !chalk
        swatches.forEach { v ->
            val swatchColor = v.tag as Int
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                if (chalk && swatchColor == board.penColor) setStroke((4 * density).toInt(), Color.rgb(0xC8, 0x8B, 0x3A))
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
                rebuildPalette()
                selectColor(color)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 板擦：越用越髒，拍一拍就乾淨 ----------

    private val sensorManager by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private val vibrator: Vibrator by lazy {
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
    }
    private var lastPatAt = 0L

    /** 拿著手機用力甩一下／拍一下 = 拍一下板擦。走路的晃動遠低於這個門檻。 */
    private val patListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val (x, y, z) = e.values
            val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
            if (g < PAT_G) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastPatAt < PAT_COOLDOWN_MS) return
            lastPatAt = now
            patEraser()
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    /** 「清板擦」視窗打開時，裡面的大板擦和它的粉筆灰圖層。 */
    private var cleanIcon: EraserIconView? = null
    private var cleanDust: DustView? = null

    private fun setupEraser() {
        eraserIcon = EraserIconView(this).apply {
            contentDescription = "板擦（長按可以清板擦）"
            setOnClickListener { selectEraser() }
            setOnLongClickListener { showCleanDialog(); true }
        }
        board.eraserDirt = prefs.getFloat(KEY_DIRT, 0f)
        eraserIcon.dirt = board.eraserDirt
        board.onEraserDirtChanged = { dirt ->
            val before = eraserIcon.dirt
            eraserIcon.dirt = dirt
            cleanIcon?.dirt = dirt
            if (before < EraserIconView.DIRTY_WARN && dirt >= EraserIconView.DIRTY_WARN) warnDirty()
        }
    }

    /** 板擦髒到七成：圖示抖一下，第一次還會提示怎麼清。 */
    private fun warnDirty() {
        ObjectAnimator.ofFloat(eraserIcon, View.ROTATION, 0f, -16f, 16f, -12f, 12f, -6f, 0f)
            .setDuration(500)
            .start()
        if (!prefs.getBoolean(KEY_DIRTY_HINT, false)) {
            prefs.edit().putBoolean(KEY_DIRTY_HINT, true).apply()
            Toast.makeText(this, "板擦髒了，拍一拍吧！（甩一下手機，或長按板擦）", Toast.LENGTH_LONG).show()
        }
    }

    /** 拍一下：髒度降一點、震一下、噴一團粉筆灰。拍到全乾淨時「叮」一下。 */
    private fun patEraser() {
        val before = board.eraserDirt
        if (before <= 0f) return
        val after = (before - PAT_CLEAN).let { if (it < 0.02f) 0f else it }
        board.eraserDirt = after
        prefs.edit().putFloat(KEY_DIRT, after).apply()

        if (after == 0f) {
            vibrate(VibrationEffect.createWaveform(longArrayOf(0, 25, 70, 25), intArrayOf(0, 160, 0, 255), -1))
            Toast.makeText(this, "板擦乾淨了！", Toast.LENGTH_SHORT).show()
        } else {
            vibrate(VibrationEffect.createOneShot(35, 220))
        }

        val amount = (10 + before * 30).toInt()
        val big = cleanIcon
        val bigDust = cleanDust
        if (big != null && bigDust != null) {
            bigDust.puff(big.x + big.width / 2f, big.y + big.height * 0.62f, amount * 2)
            bounce(big)
        } else {
            val icon = IntArray(2).also { eraserIcon.getLocationInWindow(it) }
            val layer = IntArray(2).also { dust.getLocationInWindow(it) }
            dust.puff(
                icon[0] - layer[0] + eraserIcon.width / 2f,
                icon[1] - layer[1] + eraserIcon.height / 2f,
                amount,
            )
            bounce(eraserIcon)
        }
    }

    private fun bounce(v: View) {
        v.animate().cancel()
        v.scaleX = 0.86f
        v.scaleY = 0.86f
        v.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
    }

    private fun vibrate(effect: VibrationEffect) {
        if (vibrator.hasVibrator()) vibrator.vibrate(effect)
    }

    /** 長按板擦打開：用手指拍畫面上的大板擦（不方便甩手機的時候用）。 */
    @SuppressLint("ClickableViewAccessibility")
    private fun showCleanDialog() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val icon = EraserIconView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(180), dp(180), Gravity.CENTER)
            dirt = board.eraserDirt
            contentDescription = "拍板擦"
            setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) patEraser()
                if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                true
            }
        }
        val layer = DustView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val stage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(240))
            addView(icon)
            addView(layer)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(this@DrawActivity).apply {
                text = "拍一拍板擦，把粉筆灰拍掉。\n也可以拿著手機用力甩一下。"
            })
            addView(stage)
        }
        cleanIcon = icon
        cleanDust = layer
        MaterialAlertDialogBuilder(this)
            .setTitle("清板擦")
            .setView(content)
            .setPositiveButton("好了", null)
            .setOnDismissListener {
                cleanIcon = null
                cleanDust = null
            }
            .show()
    }

    private companion object {
        const val KEY_CUSTOM = "custom_colors"
        const val MAX_CUSTOM = 8
        const val KEY_DIRT = "eraser_dirt"
        const val KEY_DIRTY_HINT = "eraser_dirty_hint_shown"
        /** 超過幾倍重力算「拍一下」。 */
        const val PAT_G = 2.6f
        const val PAT_COOLDOWN_MS = 220L
        /** 拍一下少掉多少髒（大約拍 7~8 下全乾淨）。 */
        const val PAT_CLEAN = 0.14f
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
