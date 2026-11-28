package com.wuding.studio.rec

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.wuding.studio.core.Prefs

/**
 * 一个透明的“过路”Activity：只负责弹系统录屏授权 / 录音权限。
 *
 * 从悬浮窗点录制时不再把 Muce 首页拉到前台，用户当前在哪个 App
 * 就停在那个 App，授权弹窗盖在上面，授权完直接开录并 finish，
 * 画面自然回到原来的 App。
 */
class RecordRequestActivity : Activity() {

    companion object {
        private const val REQ_AUDIO = 2001
        private const val REQ_PROJECTION = 2002
    }

    private var mode = RecorderService.MODE_SILENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = Prefs.recordAudioMode(this)

        if (RecorderService.recording) {
            RecorderService.stop(this)
            toast("正在保存到相册")
            finish()
            return
        }
        if (mode == RecorderService.MODE_INTERNAL && Build.VERSION.SDK_INT < 29) {
            toast("系统声音内录需要 Android 10 及以上")
            finish()
            return
        }
        if (mode != RecorderService.MODE_SILENT &&
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        askProjection()
    }

    private fun askProjection() {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_AUDIO) return
        val ok = grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (ok) {
            askProjection()
        } else {
            toast("没有录音权限，无法录声音；可在设置里改成无声音")
            finish()
        }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PROJECTION) return
        if (resultCode == RESULT_OK && data != null) {
            RecorderService.start(this, resultCode, data, mode)
            // 不跳首页；录屏服务自己在通知栏常驻
        } else {
            toast("未授权录屏")
        }
        finish()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
