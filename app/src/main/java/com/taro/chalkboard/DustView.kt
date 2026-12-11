package com.taro.chalkboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** 蓋在畫面最上層的透明圖層，拍板擦時從板擦噴出一團粉筆灰。不會擋到底下的觸控。 */
class DustView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Particle(
        var x: Float, var y: Float,
        var vx: Float, var vy: Float,
        val r: Float, var life: Float, val maxLife: Float,
    )

    private val density = resources.displayMetrics.density
    private val particles = ArrayList<Particle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastFrame = 0L

    /** 在 (x, y)（這個 View 的座標）噴出 [amount] 顆粉筆灰。 */
    fun puff(x: Float, y: Float, amount: Int) {
        repeat(amount) {
            val angle = Random.nextDouble(0.0, Math.PI * 2)
            val speed = (60 + Random.nextFloat() * 260) * density
            val life = 0.5f + Random.nextFloat() * 0.6f
            particles += Particle(
                x, y,
                (cos(angle) * speed).toFloat(),
                (sin(angle) * speed).toFloat() - 60 * density, // 稍微往上飄
                (1.2f + Random.nextFloat() * 2.8f) * density,
                life, life,
            )
        }
        if (lastFrame == 0L) lastFrame = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (particles.isEmpty()) {
            lastFrame = 0L
            return
        }
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = now
        val drag = 0.04f.pow(dt)
        val gravity = 90 * density
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.life -= dt
            if (p.life <= 0f) {
                iter.remove()
                continue
            }
            p.vx *= drag
            p.vy = p.vy * drag + gravity * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            paint.color = Color.argb((200 * p.life / p.maxLife).toInt(), 0xEE, 0xEC, 0xE4)
            canvas.drawCircle(p.x, p.y, p.r, paint)
        }
        postInvalidateOnAnimation()
    }
}
