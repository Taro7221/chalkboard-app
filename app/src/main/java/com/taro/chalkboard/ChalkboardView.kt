package com.taro.chalkboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.random.Random

/** 正方形的黑板畫布：可以換顏色、換粗細、復原、清除。 */
class ChalkboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Stroke(val path: Path, val color: Int, val width: Float)

    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null
    private var lastX = 0f
    private var lastY = 0f

    var penColor: Int = Color.WHITE
    /** 筆畫粗細（像素）。 */
    var penWidth: Float = 8f * resources.displayMetrics.density

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * 粉筆顆粒：每種顏色一個「有洞的」紋理，筆畫用它來上色。
     * 紋理固定在黑板座標上（像黑板表面的凹凸），所以重畫時顆粒不會跳動。
     */
    private val grainShaders = HashMap<Int, BitmapShader>()
    private val grainMatrix = Matrix().apply {
        val s = resources.displayMetrics.density * GRAIN_SCALE
        setScale(s, s)
    }

    private fun grainShader(color: Int): BitmapShader = grainShaders.getOrPut(color) {
        val rgb = color and 0x00FFFFFF
        val pixels = IntArray(GRAIN_SIZE * GRAIN_SIZE) { i -> (GRAIN_ALPHA[i] shl 24) or rgb }
        val bmp = Bitmap.createBitmap(pixels, GRAIN_SIZE, GRAIN_SIZE, Bitmap.Config.ARGB_8888)
        BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(grainMatrix)
        }
    }

    val isEmpty: Boolean get() = strokes.isEmpty()

    fun undo() {
        if (strokes.isNotEmpty()) {
            strokes.removeAt(strokes.lastIndex)
            invalidate()
        }
    }

    fun clear() {
        strokes.clear()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = if (h == 0) w else min(w, h)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawBoard(canvas)
    }

    private fun drawBoard(canvas: Canvas) {
        canvas.drawColor(BOARD_COLOR)
        for (s in strokes) drawStroke(canvas, s)
        current?.let { drawStroke(canvas, it) }
    }

    /**
     * 粉筆筆畫分兩層：外層較寬、較淡，做出粉筆邊緣稀疏的粉末感；
     * 內層較窄、較濃，讓筆畫中間扎實。兩層都帶顆粒紋理，會留下沒沾到粉的小洞。
     */
    private fun drawStroke(canvas: Canvas, s: Stroke) {
        paint.shader = grainShader(s.color)
        paint.color = Color.argb(150, 255, 255, 255) // 有 shader 時只用到這裡的透明度
        paint.strokeWidth = s.width
        canvas.drawPath(s.path, paint)
        paint.color = Color.argb(235, 255, 255, 255)
        paint.strokeWidth = s.width * 0.6f
        canvas.drawPath(s.path, paint)
        paint.shader = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val path = Path().apply {
                    moveTo(x, y)
                    lineTo(x + 0.1f, y) // 只點一下也會留下一個點
                }
                current = Stroke(path, penColor, penWidth)
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_MOVE -> {
                val path = current?.path ?: return true
                for (i in 0 until event.historySize) {
                    quadTo(path, event.getHistoricalX(i), event.getHistoricalY(i))
                }
                quadTo(path, x, y)
            }
            MotionEvent.ACTION_UP -> {
                current?.let {
                    it.path.lineTo(x, y)
                    strokes.add(it)
                }
                current = null
            }
            MotionEvent.ACTION_CANCEL -> current = null
        }
        invalidate()
        return true
    }

    private fun quadTo(path: Path, x: Float, y: Float) {
        path.quadTo(lastX, lastY, (x + lastX) / 2, (y + lastY) / 2)
        lastX = x
        lastY = y
    }

    /** 輸出成壓縮過的 WebP 圖檔，通常只有幾十 KB，可以直接存進 Firestore。 */
    fun exportImage(size: Int = 720, quality: Int = 85): ByteArray {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (width > 0) {
            val scale = size / width.toFloat()
            canvas.scale(scale, scale)
        }
        drawBoard(canvas)
        val format = if (Build.VERSION.SDK_INT >= 30) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val out = ByteArrayOutputStream()
        bmp.compress(format, quality, out)
        bmp.recycle()
        return out.toByteArray()
    }

    companion object {
        val BOARD_COLOR: Int = Color.rgb(0x2F, 0x4F, 0x3E)

        private const val GRAIN_SIZE = 128
        /** 一個顆粒大約幾 dp。 */
        private const val GRAIN_SCALE = 0.7f

        /** 顆粒的透明度圖（固定亂數種子，每次開 App 都一樣）。 */
        private val GRAIN_ALPHA: IntArray = Random(7).let { rnd ->
            IntArray(GRAIN_SIZE * GRAIN_SIZE) {
                val v = rnd.nextFloat()
                when {
                    v < 0.16f -> 0                          // 沒沾到粉的小洞
                    v < 0.34f -> 50 + rnd.nextInt(80)       // 薄薄一層粉
                    else -> 185 + rnd.nextInt(71)           // 實心的粉
                }
            }
        }
    }
}
