package com.wuding.studio

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.wuding.studio.core.Prefs

/** 应用内设置页：悬浮窗里不放任何设置入口 */
class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = 0xFF05070C.toInt()
        setContentView(R.layout.activity_settings)

        val swHide = findViewById<Switch>(R.id.swRecordHide)
        val swTimer = findViewById<Switch>(R.id.swTimerFloat)
        val swFade = findViewById<Switch>(R.id.swAutoFade)
        val tvOffset = findViewById<TextView>(R.id.tvOffset)
        val seek = findViewById<SeekBar>(R.id.seekOffset)

        swHide.isChecked = Prefs.recordHideFloat(this)
        swTimer.isChecked = Prefs.timerAutoFloat(this)
        swFade.isChecked = Prefs.autoFade(this)

        swHide.setOnCheckedChangeListener { _, v -> Prefs.setRecordHideFloat(this, v) }
        swTimer.setOnCheckedChangeListener { _, v -> Prefs.setTimerAutoFloat(this, v) }
        swFade.setOnCheckedChangeListener { _, v -> Prefs.setAutoFade(this, v) }

        val offset = Prefs.lyricOffset(this)
        seek.progress = ((offset + 1000) / 50).coerceIn(0, 40)
        tvOffset.text = label(offset)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = (progress - 20) * 50
                tvOffset.text = label(v)
                Prefs.setLyricOffset(this@SettingsActivity, v)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
    }

    private fun label(v: Int): String {
        val sign = if (v > 0) "+" else ""
        val tail = when {
            v == 0 -> " · 正好"
            v > 0 -> " · 歌词更晚"
            else -> " · 歌词更早"
        }
        return "歌词延迟补偿  $sign${v} ms$tail"
    }
}
