package com.wuding.studio

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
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

        findViewById<TextView>(R.id.btnBattery).setOnClickListener { requestBattery() }
        findViewById<TextView>(R.id.btnAppDetail).setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }
        refreshBattery()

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

    override fun onResume() {
        super.onResume()
        refreshBattery()
    }

    private fun refreshBattery() {
        val pm = getSystemService(PowerManager::class.java)
        val ok = runCatching { pm.isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)
        findViewById<TextView>(R.id.tvBatteryStatus).text =
            if (ok) "电池优化白名单 · 已加入" else "电池优化白名单 · 未加入"
    }

    private fun requestBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (runCatching { pm.isIgnoringBatteryOptimizations(packageName) }.getOrDefault(false)) {
            Toast.makeText(this, "已经在白名单里了", Toast.LENGTH_SHORT).show()
            return
        }
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(direct) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        }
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
