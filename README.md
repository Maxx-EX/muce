# Muce

Kotlin + C(NDK) 写的安卓音乐悬浮工具：**2 秒过渡页 → 首页 → 悬浮迷你播放条 → 点一下展开大窗（歌词 / 歌单）**，另带计时器与录屏。

---

## 一、它长什么样、怎么用

| 模块 | 说明 |
| --- | --- |
| 过渡页 | 极光背景 + 旋转渐变环「M」徽标 + 呼吸光晕，底部 2 秒进度条，走完淡入首页 |
| 首页 | 品牌区、正在播放卡（盘面 / 歌名 / 当前歌词 / 进度 / 播放控制）、三张工具卡（悬浮条 / 计时器 / 录屏）、固定 10 首曲库 |
| 悬浮条 · 收起 | 232×64dp 迷你条：盘面、歌名、播放/暂停、下一首、细进度线；可拖动、松手吸边、静置 6 秒自动半透明，碰一下恢复 |
| 悬浮条 · 展开 | 点条身（或长按）展开 316×452dp 大窗：盘面、歌名、歌词页签 / 歌单页签、进度、上一首/播放/下一首 |
| 展开 / 收缩动画 | 窗口 x / y / 宽 / 高逐帧插值 + C 层 `ease` 缓动，大窗同时淡入并 0.9→1 缩放，收缩反向，不是硬切视图 |
| 关闭 | 大窗右上角 ✕，或通知栏「关闭播放条」，或首页再次点悬浮条卡 |
| 计时器 | 5 / 15 / 25 / 45 分钟预设，表盘倒计时，前台服务推进，结束震动提醒 |
| 录屏 | 系统录屏授权后录到相册 `Movies/Muce`，通知栏可随时停止 |
| 音乐 | 前台服务 + 通知栏控制；10 首固定曲目槽位，绑定后永久记住（URI 持久化授权） |

---

## 二、固定曲库（10 首）

| # | 曲目 |
| --- | --- |
| 01 | 七月七日 |
| 02 | Dear John（比莉 Billie） |
| 03 | 24/7 |
| 04 | River Flows In You |
| 05 | 只对你有感觉（飞轮海 / 田馥甄） |
| 06 | 红色高跟鞋（蔡健雅） |
| 07 | Wasted (Nightcore)(Bass Boosted)（huken / Murkish） |
| 08 | バカみたいに（柿崎ユウタ） |
| 09 | Catch My Breath（Kelly Clarkson） |
| 10 | 海阔天空 / 灰色轨迹（尾奏）（Beyond） |

曲目槽位是**永久**的：绑定关系存在 `SharedPreferences`，重启、换版本都在。音频本身有两条路进来：

1. **内置（推荐，装完即播）**：把音频文件放进 `app/src/main/assets/music/`，文件名含歌名即可自动匹配（模糊匹配已做归一化，中文 / 日文 / 英文都能认）。
2. **运行中绑定**：首页点未绑定的曲目 → 系统文件选择器选音频 → 授权被持久化，下次直接播。
3. **整个文件夹**：首页右上「导入音乐文件夹」，选一个目录，按文件名自动匹配全部 10 首。

歌词：同名 `.lrc` 放在音频旁边（内置目录或同一文件夹）即可自动跟随；也可以在代码里用 `TrackRepo.bindLrc()` 单独绑定。

> 版权说明：仓库不附带任何商用版权音频。酷狗等平台的歌曲需要你自己拥有可播放的音频文件，再按上面任一方式接入；槽位和播放能力本身是永久免费的。

---

## 三、构建

```bash
export ANDROID_SDK_ROOT=<sdk>          # platform 33 / build-tools 33.0.2 / ndk 25.2.9519653 / cmake 3.22.1
export JAVA_HOME=<jdk17>
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

Android Studio 直接 Open 本目录，Sync 后 Run 也可以。CI 在 `.github/workflows/android.yml`，推 tag `v*` 会自动出 Release APK。

---

## 四、代码结构

```
app/src/main/
├── java/com/wuding/studio/
│   ├── SplashActivity.kt        2 秒过渡页
│   ├── HomeActivity.kt          首页（播放卡 / 悬浮条 / 计时器 / 录屏 / 曲库）
│   ├── core/Prefs.kt            配置 + 逐曲绑定 + 文件夹授权
│   ├── core/TrackRepo.kt        10 首固定曲库、绑定解析、文件夹扫描、歌词读取
│   ├── core/Lrc.kt              LRC 解析与时间轴索引
│   ├── core/WudingCore.kt       JNI 门面（版本、握手、缓动）
│   ├── audio/MusicBox.kt        播放器单例（MediaPlayer + 通知/界面同步）
│   ├── audio/MusicService.kt    音乐前台服务 + 通知栏控制
│   ├── audio/TimerBox.kt        计时器状态机
│   ├── audio/TimerService.kt    计时器前台服务（结束震动）
│   ├── rec/RecorderService.kt   MediaProjection + MediaRecorder → 相册
│   ├── floaty/FloatService.kt   悬浮条宿主：拖动、吸边、半透明、morph 动画
│   └── ui/                      DiscView / MiniBarView / PanelView /
│                                NowPlayingCard / SongRowView / CountdownView /
│                                AuroraView / EmblemView / IconButton / ProgressLine
├── cpp/wuding_core.c            C 核心（握手 / 缓动 / 自述）
├── res/layout/                  activity_splash.xml / activity_home.xml
└── assets/music/                内置音频目录（放文件即自动匹配）
```

C 层导出：`nativeVersion()`、`nativeHandshake(pkg, sigHash)`、`nativeQuote(seed)`、`nativeEase(from, to, t)`。悬浮条的展开 / 收缩 / 吸边动画都用 `nativeEase` 的 smoothstep。

---

## 五、权限

- `SYSTEM_ALERT_WINDOW`：悬浮条（首页会引导去系统设置授权，回来自动续上）
- `FOREGROUND_SERVICE`：悬浮条 / 音乐 / 计时器 / 录屏常驻
- `POST_NOTIFICATIONS`（Android 13+）：通知栏控制
- `VIBRATE`：计时器结束提醒

targetSdk 33。要升 34+ 时给 `RecorderService` 补 `FOREGROUND_SERVICE_MEDIA_PROJECTION` 权限，音乐服务声明 `mediaPlayback`。

---

## 六、还能往哪长

1. 播放条吸边后只露半个盘面，滑一下再回来（更像系统级小组件）。
2. Media3/ExoPlayer 替换 MediaPlayer，做淡入淡出、均衡器、gapless。
3. 歌词做成逐行滚动 + 点击跳转对应时间。
4. 桌面小组件：显示当前曲目 + 一键开播放条。
5. 播放条双击收起 / 上滑关掉等手势。
6. 睡眠定时：播到指定时间自动暂停（和现有计时器共用一套状态机）。
