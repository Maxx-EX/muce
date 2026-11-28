package com.wuding.studio

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.wuding.studio.core.WudingCore
import com.wuding.studio.ui.AuroraView
import com.wuding.studio.ui.EmblemView
import com.wuding.studio.ui.ProgressLine

/**
 * 过渡页：极光背景 + 徽标呼吸 + 2 秒进度，2 秒后淡入工作室首页。
 * native 握手在 0.8 秒时完成并回填状态文案。
 */
class SplashActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var launched = false

    private val goHome = Runnable { go() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        setContentView(R.layout.activity_splash)

        val aurora = findViewById<AuroraView>(R.id.aurora)
        aurora.glow = 1f

        val emblem = findViewById<EmblemView>(R.id.emblem)
        val title = findViewById<TextView>(R.id.title)
        val subTitle = findViewById<TextView>(R.id.subTitle)
        val tagline = findViewById<TextView>(R.id.tagline)
        val bar = findViewById<ProgressLine>(R.id.bar)
        val status = findViewById<TextView>(R.id.status)
        val coreInfo = findViewById<TextView>(R.id.coreInfo)

        // 入场动画
        emblem.alpha = 0f
        emblem.scaleX = 0.78f
        emblem.scaleY = 0.78f
        emblem.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(760).start()

        listOf(title, subTitle, tagline).forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = 18f
            v.animate().alpha(1f).translationY(0f).setStartDelay(300L + i * 130L).setDuration(560).start()
        }

        bar.alpha = 0f
        bar.animate().alpha(1f).setStartDelay(500).setDuration(400).start()

        // native 握手
        WudingCore.load(this)
        coreInfo.text = "${WudingCore.version} · ${WudingCore.abi}"

        handler.postDelayed({
            if (isFinishing) return@postDelayed
            status.text = if (WudingCore.handshakeOk)
                "核心握手完成 · token 0x${WudingCore.tokenHex}"
            else
                "核心握手未通过 · 以兼容模式进入"
        }, 820)

        // 2 秒进度条
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f)
        anim.duration = 2000
        anim.interpolator = android.view.animation.LinearInterpolator()
        anim.addUpdateListener { bar.progress = it.animatedValue as Float }
        anim.start()

        handler.postDelayed(goHome, 2000)
    }

    private fun go() {
        if (launched || isFinishing) return
        launched = true
        startActivity(Intent(this, HomeActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        handler.postDelayed({ if (!isFinishing) finish() }, 280)
    }

    override fun onDestroy() {
        handler.removeCallbacks(goHome)
        super.onDestroy()
    }
}
