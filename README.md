# Muce

Kotlin + C(NDK) 写的安卓悬浮播放控制器：**2 秒过渡页 → 首页 → 悬浮迷你播放条 → 点一下展开大窗（动效歌词 / 计时器 / 可拖动进度）**，只跟随酷狗概念版 / 酷狗音乐 / 网易云 / QQ音乐，另带录屏。

> v2.4.1：从悬浮窗点录制不再把 Muce 首页拉到前台——改由一个透明授权页就地弹系统录屏/录音授权，授权完直接开录并退出，当前 App 画面不被打断；补上系统“停止共享”回调，文件会正常收尾；内录失败提示更明确。

> v2.4：录屏新增三种声音模式——无声音 / 麦克风（你说的话）/ 系统声音（对方发的语音、手机里正在播放的声音，不收麦克风环境杂音）；应用内设置页选择，Android 10+ 才开放系统内录，录完仍保存为相册里的一个 mp4。

> v2.3.1：小悬浮条锁定更明确（右上角小锁 + 10 秒进度环），收起时不再刷新大窗省电；新增“后台不限制”：电池优化白名单入口、自启动说明、开机/划卡后自动恢复悬浮条，前台服务改 START_STICKY。

> v2.3：歌词改成“内存缓存 + 后台准备”，10Hz 刷新不再扫文件夹，唱词不再慢半拍；大窗新增「歌单」页读外部播放器的 MediaSession 队列；计时一开始悬浮条整条变成大号倒计时，结束弹悬浮窗；锁定改成按住 10 秒（拖拽/点击都解不开）；悬浮窗头部可一键录屏，配合设置页“录制时不录悬浮窗”；刷新提速到 100ms。

> v2.2：移除固定 10 首曲库，Muce 不自己放音频，只做外部播放器的“播放条 + 歌词 + 计时”层；悬浮条新增锁定、倒计时、可拖动 seek；歌词自动匹配失败时会去公开接口兜底取词并缓存。

> v2.1 修复：首页在过渡页之后闪退（`NowPlayingCard` 参加 XML inflate 时缺 `AttributeSet` 构造函数，已补齐）。

---

## 一、它长什么样、怎么用

| 模块 | 说明 |
| --- | --- |
| 过渡页 | 极光背景 + 旋转渐变环「M」徽标 + 呼吸光晕，底部 2 秒进度条，走完淡入首页 |
| 首页 | 品牌区、正在播放卡（盘面 / 歌名 / 当前歌词 / 进度 / 播放控制）、三张工具卡（悬浮条 / 计时器 / 录屏）、固定 10 首曲库 |
| 悬浮条 · 收起 | 232×64dp 迷你条：盘面、歌名、当前歌词行（有倒计时时前缀 ⏱）、播放/暂停、下一首、细进度线；可拖动、松手吸边、静置 6 秒自动半透明，碰一下恢复；长按锁定位置 |
| 悬浮条 · 展开 | 点条身展开 316×402dp 大窗：盘面、歌名、**歌词 / 计时**两个页签、**可拖动进度条**、上一首/播放/下一首、锁定 / 收起 / 关闭 |
| 展开 / 收缩动画 | 窗口 x / y / 宽 / 高逐帧插值 + C 层 `ease` 缓动，大窗同时淡入并 0.9→1 缩放，收缩反向，不是硬切视图 |
| 关闭 | 大窗右上角 ✕，或通知栏「关闭播放条」，或首页再次点悬浮条卡 |
| 计时器 | 5 / 15 / 25 / 45 分钟预设，表盘倒计时；大窗里有独立「计时」页，收起时迷你条上也会显示剩余时间；结束震动 |
| 录屏 | 系统录屏授权后录到相册 `Movies/Muce`，通知栏可随时停止；声音三选一：无声音 / 麦克风 / 系统内录（只录手机里播放的对方语音，不收外界杂音） |
| 锁定 | 大窗右上锁按钮 + 迷你条长按：锁定后禁止拖动、禁止自动半透明，防止误碰 |
| 音乐 | 前台服务 + 通知栏控制；10 首固定曲目槽位，绑定后永久记住（URI 持久化授权） |
| 外部播放器 | 走系统 MediaSession 跟随酷狗概念版 / 酷狗音乐 / 网易云 / QQ音乐：读歌名、歌手、进度、封面，下发播放/暂停/上下首/seek，音频始终由对方 App 播放 |
| 歌词动效 | 五行歌词窗口：切行整块上滑（300ms 缓动）、当前行放大 + 渐变高亮 + 按时间逐字点亮（karaoke），前后行按距离淡出；迷你条也直接显示当前歌词行 |
| 歌词匹配 | `.lrc` 三路来源：内置 `assets/lrc`、导入「歌词夹」、单曲手动绑定；按歌名 / 歌手归一化模糊匹配，外部播放器切歌自动换词 |

---

## 二、现在是什么形态

Muce 不再内置曲库、不再自己解码音频。它是一层“外壳”：

- 读外部播放器的 MediaSession（歌名 / 歌手 / 进度 / 状态）
- 悬浮条与大窗负责显示与控制
- 歌词按歌名匹配 `.lrc`，本机没有就后台取一份缓存
- 计时器、录屏是独立小工具

所以只要酷狗概念版在放歌，Muce 就能显示它、控制它，而版权与音频都由酷狗自己处理。

## 三、跟随外部播放器（酷狗概念版优先）

1. 首页点「音乐软件」那一行 → 系统「通知使用权」列表里勾选 **Muce**（只读 MediaSession，不读通知内容）。
2. 打开酷狗概念版播一首，回到 Muce：首页播放卡、悬浮条、大窗会自动换成它正在放的歌，进度与状态同步。
3. 手动选择：点「选择」→ 四个播放器里点一个，Muce 会先**测试**能不能读到它的歌（提示“标题 · 歌手 · 播放中”），成功才锁定；也可「恢复自动选择」。
4. 悬浮条/大窗上的播放、暂停、上下一首、拖动进度都是原样下发；对方不支持上/下一首时会提示“不支持”，不会假装成功。
5. 悬浮条 **长按 = 锁定/解锁**：锁定后不能拖动、不再自动半透明，位置固定；大窗右上角也有锁按钮（蓝色 = 已锁）。

支持包名：`com.kugou.android.lite`（酷狗概念版）、`com.kugou.android`（酷狗音乐）、`com.netease.cloudmusic`（网易云）、`com.tencent.qqmusic`（QQ音乐）。

## 四、歌词

- 优先级：单曲绑定 > `assets/lrc` > 「歌词夹」> 网络兜底（公开接口按歌名+歌手取词，缓存到应用私有目录）。
- 首页长按播放卡 → 给当前外部歌曲绑定一个 `.lrc`；首页「歌词夹」→ 选目录，递归两层扫 `.lrc`。
- 搜不到 / 断网时显示「暂无歌词」或「歌词加载中…」，不会假造内容，也不会卡播放。

## 五、构建

```bash
export ANDROID_SDK_ROOT=<sdk>          # platform 33 / build-tools 33.0.2 / ndk 25.2.9519653 / cmake 3.22.1
export JAVA_HOME=<jdk17>
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

Android Studio 直接 Open 本目录，Sync 后 Run 也可以。CI 在 `.github/workflows/android.yml`，推 tag `v*` 会自动出 Release APK。

---

## 六、代码结构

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
│   ├── audio/Playback.kt        统一播放源（只跟随外部播放器）
│   ├── media/ExternalPlayer.kt  MediaSession 接入（酷狗概念版等）
│   ├── media/MuceListener.kt    通知使用权入口
│   ├── core/LyricRepo.kt        歌词多路匹配与缓存
│   ├── core/LyricNet.kt         网络歌词兜底（公开接口，缓存本机）
│   ├── rec/RecorderService.kt   MediaProjection + MediaRecorder → 相册
│   ├── rec/PlaybackAudioRecorder.kt  系统声音内录（AudioPlaybackCapture + AAC）
│   ├── floaty/FloatService.kt   悬浮条宿主：拖动、吸边、半透明、morph 动画
│   └── ui/                      DiscView / MiniBarView / PanelView / LyricFlowView /
│                                NowPlayingCard / SongRowView / CountdownView /
│                                AuroraView / EmblemView / IconButton / ProgressLine
├── cpp/wuding_core.c            C 核心（握手 / 缓动 / 自述）
├── res/layout/                  activity_splash.xml / activity_home.xml
└── assets/music/                内置音频目录（放文件即自动匹配）
```

C 层导出：`nativeVersion()`、`nativeHandshake(pkg, sigHash)`、`nativeQuote(seed)`、`nativeEase(from, to, t)`。悬浮条的展开 / 收缩 / 吸边动画都用 `nativeEase` 的 smoothstep。

---

## 七、权限

- `SYSTEM_ALERT_WINDOW`：悬浮条（首页会引导去系统设置授权，回来自动续上）
- `FOREGROUND_SERVICE`：悬浮条 / 音乐 / 计时器 / 录屏常驻
- `POST_NOTIFICATIONS`（Android 13+）：通知栏控制
- `VIBRATE`：计时器结束提醒
- `BIND_NOTIFICATION_LISTENER_SERVICE`（由 MuceListener 自己声明）：读外部播放器的 MediaSession
- `INTERNET` / `ACCESS_NETWORK_STATE`：歌词兜底取词（只取文本，不下载音频）
- `RECORD_AUDIO`：仅在录屏选择“麦克风 / 系统声音”时申请；系统内录走 AudioPlaybackCapture，不打开麦克风

targetSdk 33。要升 34+ 时给 `RecorderService` 补 `FOREGROUND_SERVICE_MEDIA_PROJECTION` 权限，音乐服务声明 `mediaPlayback`。

---

## 八、还能往哪长

1. 播放条吸边后只露半个盘面，滑一下再回来（更像系统级小组件）。
2. Media3/ExoPlayer 替换 MediaPlayer，做淡入淡出、均衡器、gapless。
3. 歌词做成逐行滚动 + 点击跳转对应时间。
4. 桌面小组件：显示当前曲目 + 一键开播放条。
5. 播放条双击收起 / 上滑关掉等手势。
6. 睡眠定时：播到指定时间自动暂停（和现有计时器共用一套状态机）。
7. 双语歌词、桌面歌词（把 LyricFlowView 直接挂到悬浮窗第二种形态）。
8. 播放器音频焦点检测：外部被别的 App 抢走时自动降低刷新频率。
