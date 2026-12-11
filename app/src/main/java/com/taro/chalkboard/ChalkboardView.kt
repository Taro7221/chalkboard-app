package com.taro.chalkboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** 正方形的黑板畫布：可以換顏色、換粗細、用板擦擦、復原、清除。 */
class ChalkboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    enum class Tool { CHALK, ERASER }

    /**
     * 一筆。粉筆的 [eraseStrength] 是 null。
     * 板擦也算一筆：記下當時能擦掉多少（[eraseStrength]，0~1）和會留下多少粉筆灰（[smudge]，0~1），
     * 所以復原、重畫、輸出圖片時，結果都跟當下看到的一模一樣。
     */
    private class Stroke(
        val path: Path,
        val color: Int,
        val width: Float,
        val eraseStrength: Float? = null,
        val smudge: Float = 0f,
    )

    private val strokes = mutableListOf<Stroke>()
    private var current: Stroke? = null
    private var lastX = 0f
    private var lastY = 0f

    private val density = resources.displayMetrics.density

    var tool: Tool = Tool.CHALK
    var penColor: Int = Color.WHITE
    /** 筆畫粗細（像素）。 */
    var penWidth: Float = 8f * density
    /** 板擦寬度（像素）。 */
    var eraserWidth: Float = 36f * density

    /** 板擦髒的程度：0 = 全新乾淨，1 = 髒到不行。 */
    var eraserDirt: Float = 0f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (v == field) return
            field = v
            onEraserDirtChanged?.invoke(v)
        }
    var onEraserDirtChanged: ((Float) -> Unit)? = null

    /** 已經畫完的筆畫先畫在這張透明圖上，畫面每次只要貼這張圖，也拿來判斷板擦底下有多少粉筆。 */
    private var cache: Bitmap? = null
    private var cacheCanvas: Canvas? = null

    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 255, 255, 255) }
    private val cursorLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.argb(150, 255, 255, 255)
    }
    private var cursorX = 0f
    private var cursorY = 0f

    /** 這一筆板擦已經擦過的小格子（同一格同一筆只算一次髒）。 */
    private val visitedCells = HashSet<Int>()
    private var pickX = 0f
    private var pickY = 0f
    private var chalkFeel = 0f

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
            rebuildCache()
            invalidate()
        }
    }

    /** 整塊擦乾淨（像用濕抹布），不會弄髒板擦。 */
    fun clear() {
        strokes.clear()
        rebuildCache()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cache?.recycle()
        cache = null
        cacheCanvas = null
        if (w > 0 && h > 0) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            cache = bmp
            cacheCanvas = Canvas(bmp)
            rebuildCache()
        }
    }

    private fun rebuildCache() {
        val c = cacheCanvas ?: return
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        for (s in strokes) drawStroke(c, s)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = if (h == 0) w else min(w, h)
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(BOARD_COLOR)
        val bmp = cache
        val cur = current
        val erasing = cur != null && cur.eraseStrength != null
        if (bmp == null) {
            drawStrokesLayer(canvas)
        } else if (cur != null && erasing) {
            // 板擦要擦到底下的筆畫，所以先開一層，擦完再疊回黑板上。
            canvas.saveLayer(null, null)
            canvas.drawBitmap(bmp, 0f, 0f, null)
            drawStroke(canvas, cur)
            canvas.restore()
        } else {
            canvas.drawBitmap(bmp, 0f, 0f, null)
            cur?.let { drawStroke(canvas, it) }
        }
        if (cur != null && erasing) drawEraserCursor(canvas, cur.width)
    }

    /** 輸出圖片用：黑板底色 + 所有筆畫（不畫板擦外框）。 */
    private fun drawBoard(canvas: Canvas) {
        canvas.drawColor(BOARD_COLOR)
        drawStrokesLayer(canvas)
    }

    private fun drawStrokesLayer(canvas: Canvas) {
        canvas.saveLayer(null, null)
        for (s in strokes) drawStroke(canvas, s)
        current?.let { drawStroke(canvas, it) }
        canvas.restore()
    }

    /** 手指下面的板擦外框，讓你看得到擦到哪裡。 */
    private fun drawEraserCursor(canvas: Canvas, size: Float) {
        val h = size / 2
        val r = 4 * density
        canvas.drawRoundRect(cursorX - h, cursorY - h, cursorX + h, cursorY + h, r, r, cursorFill)
        canvas.drawRoundRect(cursorX - h, cursorY - h, cursorX + h, cursorY + h, r, r, cursorLine)
    }

    /**
     * 粉筆筆畫分兩層：外層較寬、較淡，做出粉筆邊緣稀疏的粉末感；
     * 內層較窄、較濃，讓筆畫中間扎實。兩層都帶顆粒紋理，會留下沒沾到粉的小洞。
     */
    private fun drawStroke(canvas: Canvas, s: Stroke) {
        if (s.eraseStrength != null) {
            drawErase(canvas, s, s.eraseStrength)
            return
        }
        paint.shader = grainShader(s.color)
        paint.color = Color.argb(150, 255, 255, 255) // 有 shader 時只用到這裡的透明度
        paint.strokeWidth = s.width
        canvas.drawPath(s.path, paint)
        paint.color = Color.argb(235, 255, 255, 255)
        paint.strokeWidth = s.width * 0.6f
        canvas.drawPath(s.path, paint)
        paint.shader = null
    }

    /**
     * 板擦一筆：先依乾淨程度擦掉底下的粉筆（乾淨的板擦擦得掉全部，髒的只擦得掉一部分），
     * 再依髒的程度鋪上一層有顆粒的白灰，就算擦的是空白的地方也一樣會抹出灰。
     */
    private fun drawErase(canvas: Canvas, s: Stroke, strength: Float) {
        erasePaint.strokeWidth = s.width
        erasePaint.alpha = (strength * 255).roundToInt()
        canvas.drawPath(s.path, erasePaint)
        if (s.smudge < 0.03f) return
        paint.shader = grainShader(DUST_COLOR)
        paint.strokeCap = Paint.Cap.SQUARE
        paint.color = Color.argb((s.smudge * 55).roundToInt(), 255, 255, 255)
        paint.strokeWidth = s.width
        canvas.drawPath(s.path, paint)
        paint.color = Color.argb((s.smudge * 45).roundToInt(), 255, 255, 255)
        paint.strokeWidth = s.width * 0.55f
        canvas.drawPath(s.path, paint)
        paint.strokeCap = Paint.Cap.ROUND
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
                current = if (tool == Tool.ERASER) {
                    val dirt = eraserDirt
                    visitedCells.clear()
                    chalkFeel = 0f
                    pickX = x
                    pickY = y
                    Stroke(path, 0, eraserWidth, eraseStrength = 1f - MAX_STRENGTH_LOSS * dirt, smudge = dirt)
                } else {
                    Stroke(path, penColor, penWidth)
                }
                lastX = x
                lastY = y
                cursorX = x
                cursorY = y
                current?.let { if (it.eraseStrength != null) pickUpAlong(it, x, y) }
            }
            MotionEvent.ACTION_MOVE -> {
                val cur = current ?: return true
                for (i in 0 until event.historySize) {
                    val hx = event.getHistoricalX(i)
                    val hy = event.getHistoricalY(i)
                    quadTo(cur.path, hx, hy)
                    if (cur.eraseStrength != null) pickUpAlong(cur, hx, hy)
                }
                quadTo(cur.path, x, y)
                if (cur.eraseStrength != null) pickUpAlong(cur, x, y)
                cursorX = x
                cursorY = y
            }
            MotionEvent.ACTION_UP -> {
                current?.let {
                    it.path.lineTo(x, y)
                    strokes.add(it)
                    cacheCanvas?.let { c -> drawStroke(c, it) }
                }
                current = null
            }
            MotionEvent.ACTION_CANCEL -> current = null
        }
        invalidate()
        return true
    }

    /** 板擦從上一個位置移到 (x, y)，沿路沾上粉筆灰。 */
    private fun pickUpAlong(s: Stroke, x: Float, y: Float) {
        val step = max(s.width / 3, CELL_DP * density)
        val dist = hypot(x - pickX, y - pickY)
        val n = max(1, ceil(dist / step).toInt())
        for (i in 1..n) {
            val t = i / n.toFloat()
            pickUp(s, pickX + (x - pickX) * t, pickY + (y - pickY) * t)
        }
        pickX = x
        pickY = y
    }

    /**
     * 看板擦底下有多少粉筆（用已畫好的那張圖，每個小格子取一點），
     * 擦到越多粉筆板擦就越髒；擦空白的地方幾乎不會變髒。
     */
    private fun pickUp(s: Stroke, x: Float, y: Float) {
        val bmp = cache ?: return
        val cell = CELL_DP * density
        val half = s.width / 2
        val cols = ceil(bmp.width / cell).toInt()
        val rows = ceil(bmp.height / cell).toInt()
        val c0 = max(0, floor((x - half) / cell).toInt())
        val c1 = min(cols - 1, floor((x + half) / cell).toInt())
        val r0 = max(0, floor((y - half) / cell).toInt())
        val r1 = min(rows - 1, floor((y + half) / cell).toInt())
        var chalk = 0f
        for (r in r0..r1) for (c in c0..c1) {
            if (!visitedCells.add(r * cols + c)) continue
            val px = min(bmp.width - 1, ((c + 0.5f) * cell).toInt())
            val py = min(bmp.height - 1, ((r + 0.5f) * cell).toInt())
            chalk += Color.alpha(bmp.getPixel(px, py)) / 255f
        }
        if (chalk <= 0f) return
        val strength = s.eraseStrength ?: 1f
        val area = chalk * cell * cell * strength
        eraserDirt += area / (DIRT_FULL_AREA_DP2 * density * density)
        // 擦過粉筆時手機輕輕震，像在磨黑板。
        chalkFeel += chalk
        if (chalkFeel >= HAPTIC_STEP) {
            chalkFeel = 0f
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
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

        /** 髒板擦抹出來的粉筆灰顏色。 */
        private val DUST_COLOR: Int = Color.rgb(0xDD, 0xE2, 0xDA)
        /** 板擦髒到極限時，擦掉的力道會少掉多少（1 - 0.65 = 只剩 35%）。 */
        private const val MAX_STRENGTH_LOSS = 0.65f
        /** 判斷板擦底下有沒有粉筆的小格子大小（dp）。 */
        private const val CELL_DP = 6f
        /** 擦掉多少面積（dp²）的粉筆會讓乾淨的板擦變成全髒。大約是擦兩三次整塊寫滿字的黑板。 */
        private const val DIRT_FULL_AREA_DP2 = 40000f
        /** 擦過幾格粉筆震一下。 */
        private const val HAPTIC_STEP = 6f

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
