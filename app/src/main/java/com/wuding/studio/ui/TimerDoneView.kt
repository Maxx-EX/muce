package com.wuding.studio.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** 计时结束的悬浮弹窗（独立小窗，可固定不动） */
class TimerDoneView(context: Context) : LinearLayout(context) {

    var onSnooze: (() -> Unit)? = null
    var onDismiss: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(dpi(20f), dpi(18f), dpi(20f), dpi(16f))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            0xF5152032.toInt(), 0xF20A101C.toInt()
        )).apply {
            cornerRadius = dp(22f)
            setStroke(dpi(1f), 0x6656E1FF)
        }
        elevation = dp(20f)

        addView(TextView(context).apply {
            text = "计时结束"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(Color.WHITE)
            typeface = Fonts.medium
            gravity = Gravity.CENTER
            includeFontPadding = false
        })
        addView(TextView(context).apply {
            text = "这一轮专注完成了，休息一下"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(0xFF8C9AB4.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(6f) })

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        val snooze = pill("再来 5 分钟", true).apply { setOnClickListener { onSnooze?.invoke() } }
        val done = pill("完成", false).apply { setOnClickListener { onDismiss?.invoke() } }
        row.addView(snooze, LinearLayout.LayoutParams(dpi(96f), dpi(34f)).apply { marginEnd = dpi(8f) })
        row.addView(done, LinearLayout.LayoutParams(dpi(72f), dpi(34f)))
        addView(row, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(14f) })
    }

    private fun pill(label: String, primary: Boolean): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        setTextColor(if (primary) Color.WHITE else 0xFF8C9AB4.toInt())
        typeface = if (primary) Fonts.medium else Fonts.regular
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            if (primary) intArrayOf(0xFF56E1FF.toInt(), 0xFF6B8CFF.toInt())
            else intArrayOf(0x1AFFFFFF, 0x14FFFFFF)
        ).apply { cornerRadius = dp(15f) }
    }

    private fun dpi(v: Float): Int = context.dpi(v)
    private fun dp(v: Float): Float = context.dp(v)
}
