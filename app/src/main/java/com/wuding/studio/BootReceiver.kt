package com.wuding.studio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.wuding.studio.core.Prefs
import com.wuding.studio.floaty.FloatService

/** 开机/升级后把用户开着的悬浮条恢复回来 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Prefs.floatOn(context)) return
        if (!Settings.canDrawOverlays(context)) {
            Prefs.setFloatOn(context, false)
            return
        }
        runCatching { FloatService.start(context) }
    }
}
