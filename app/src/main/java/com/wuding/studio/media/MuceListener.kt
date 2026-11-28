package com.wuding.studio.media

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * 通知使用权入口：只负责触发 MediaSession 重新扫描，不读通知内容。
 * 用户在系统设置里勾选「Muce」之后，ExternalPlayer 才能 getActiveSessions。
 */
class MuceListener : NotificationListenerService() {

    override fun onListenerConnected() {
        ExternalPlayer.init(this)
        ExternalPlayer.refresh(this)
    }

    override fun onListenerDisconnected() {
        ExternalPlayer.disconnect()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (ExternalPlayer.targets.any { it.pkg == pkg }) ExternalPlayer.refresh(this)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (ExternalPlayer.targets.any { it.pkg == pkg }) ExternalPlayer.refresh(this)
    }
}
