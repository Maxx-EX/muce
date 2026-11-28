package com.wuding.studio.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/** 极细的播放进度条 */
class ProgressLine @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var progress: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shader: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        shader = LinearGradient(
            0f, 0f, w.toFloat(), 0f,
            intArrayOf(0xFF56E1FF.toInt(), 0xFF8B7CFF.toInt()),
            null, Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val r = h / 2f
        paint.color = 0x33FFFFFF
        val track = RectF(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(track, r, r, paint)

        if (progress > 0f) {
            paint.shader = shader
            val bar = RectF(0f, 0f, width.toFloat() * progress, h)
            canvas.drawRoundRect(bar, r, r, paint)
            paint.shader = null
        }
    }
}
