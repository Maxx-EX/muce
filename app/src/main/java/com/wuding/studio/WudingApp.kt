package com.wuding.studio

import android.app.Application
import com.wuding.studio.audio.MusicBox
import com.wuding.studio.core.WudingCore

class WudingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 进程一启动就加载 native 核心并握手
        WudingCore.load(this)
        // 扫描 assets/music 与上次导入的音频
        MusicBox.init(this)
    }
}
