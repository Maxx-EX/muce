package com.wuding.studio.ui

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/** dp → px */
fun Context.dp(v: Float): Float = v * resources.displayMetrics.density

fun Context.dpi(v: Float): Int = dp(v).roundToInt()

fun View.dp(v: Float): Float = context.dp(v)

/** sp（与系统字体缩放联动）→ px */
fun Context.spPx(v: Float): Float = v * resources.displayMetrics.scaledDensity

/** 统一字重 */
object Fonts {
    val medium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val regular: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    val light: Typeface by lazy { Typeface.create("sans-serif-light", Typeface.NORMAL) }
}

/** 直接改 view 的 MarginLayoutParams，省掉一堆重复代码 */
fun View.margins(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
    val lp = layoutParams
    if (lp is ViewGroup.MarginLayoutParams) {
        lp.setMargins(left, top, right, bottom)
        layoutParams = lp
    }
}
