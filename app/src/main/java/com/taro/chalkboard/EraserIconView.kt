package com.taro.chalkboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 板擦圖示：木頭握把 + 毛氈，毛氈越髒越白、斑點越多；外圈的環表示髒了幾成。
 * 調色盤上的小按鈕和「清板擦」裡的大板擦都用它。
 */
class EraserIconView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** 0 = 乾淨，1 = 全髒。 */
    var dirt: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    /** 目前選的是板擦（畫一個淡淡的底）。 */
    var selectedTool: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    /** 斑點位置固定，越髒顯示越多顆。 */
    private val specks: List<FloatArray> = Random(3).let { rnd ->
        List(MAX_SPECKS) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.5f + rnd.nextFloat()) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f
        val ringW = max(2.5f * density, r * 0.11f)
        val ringR = r - ringW / 2

        if (selectedTool) {
            fill.color = SELECTED_BG
            canvas.drawCircle(cx, cy, ringR, fill)
        }

        // 髒度環：底色 + 已經髒的部分（超過七成變紅）
        rect.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR)
        ring.strokeWidth = ringW
        ring.color = TRACK
        canvas.drawCircle(cx, cy, ringR, ring)
        if (dirt > 0.005f) {
            ring.color = if (dirt >= DIRTY_WARN) WARN else AMBER
            canvas.drawArc(rect, -90f, 360f * dirt, false, ring)
        }

        // 板擦本體
        val bw = r * 1.1f
        val bh = r * 0.62f
        val left = cx - bw / 2
        val top = cy - bh / 2
        val corner = bh * 0.2f
        fill.color = WOOD
        rect.set(left, top, left + bw, top + bh * 0.62f)
        canvas.drawRoundRect(rect, corner, corner, fill)
        val feltTop = top + bh * 0.52f
        fill.color = ColorUtils.blendARGB(FELT_CLEAN, FELT_DIRTY, dirt)
        rect.set(left, feltTop, left + bw, top + bh)
        canvas.drawRoundRect(rect, corner, corner, fill)

        // 粉筆灰斑點
        val count = (dirt * MAX_SPECKS).toInt()
        fill.color = Color.argb(220, 0xF6, 0xF4, 0xEC)
        val feltH = top + bh - feltTop
        for (i in 0 until count) {
            val s = specks[i]
            val sr = max(0.8f * density, r * 0.035f) * s[2]
            canvas.drawCircle(left + sr + s[0] * (bw - 2 * sr), feltTop + sr + s[1] * (feltH - 2 * sr), sr, fill)
        }
    }

    companion object {
        const val DIRTY_WARN = 0.7f
        private const val MAX_SPECKS = 18
        private val SELECTED_BG = Color.argb(60, 0xC8, 0x8B, 0x3A)
        private val TRACK = Color.argb(60, 0x88, 0x88, 0x88)
        private val AMBER = Color.rgb(0xC8, 0x8B, 0x3A)
        private val WARN = Color.rgb(0xD9, 0x53, 0x4F)
        private val WOOD = Color.rgb(0x7A, 0x52, 0x30)
        private val FELT_CLEAN = Color.rgb(0x3A, 0x3A, 0x3A)
        private val FELT_DIRTY = Color.rgb(0xD9, 0xD6, 0xCC)
    }
}
