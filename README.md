# 无定工作室 · Wuding Studio

Kotlin + C(NDK) 写的安卓应用：**2 秒过渡页 → 工作室首页 → 无定悬浮窗 → 内置音乐控制**。

---

## 一、现在能做什么

| 模块 | 说明 |
| --- | --- |
| 过渡页 | 极光背景 + 旋转渐变环徽标 + 呼吸光晕，底部 2 秒进度条，进度走完淡入首页 |
| 工作室首页 | 品牌区、每日一言（C 层选句）、启动悬浮窗主按钮、主题 / 音乐 / 透明度 / 关于四张功能卡、底部迷你播放条 |
| 悬浮窗 · 收起 | 66dp 渐变悬浮球，可拖动，松手自动吸附左右边缘 |
| 悬浮窗 · 展开 | 圆角玻璃面板：每日一言、音乐控制（上一首 / 播放暂停 / 下一首 + 细进度条）、打开工作室、收起、关闭 |
| 悬浮窗 · 关闭 | 面板右上角关闭，或首页长按主按钮关闭，或通知栏「关闭悬浮窗」 |
| 音乐 | 前台服务 + 通知栏控制条；支持 `assets/music` 内置曲目与本地文件导入，播完自动下一首 |
| native | `libwuding_core.so`：架构自述、APK 握手令牌、每日一言、缓动函数 |

过渡流程：`SplashActivity`（2s）→ `HomeActivity` → 点「启动悬浮窗」→ `FloatService` 挂载系统级悬浮窗。

---

## 二、构建

环境要求：JDK 11+、Android SDK Platform 33、Build-Tools 33.0.2、NDK 25.2.9519653、CMake 3.22.1。

Android Studio：直接 `Open` 本目录，Sync 后 Run。

命令行：

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

只用 `arm64-v8a` 和 `x86_64` 两个 ABI，需要 32 位真机就在 `app/build.gradle` 的 `abiFilters` 里加 `'armeabi-v7a'`。

> 注意：`local.properties` 里是本机 SDK 路径，换机器请让 Android Studio 重新生成。

---

## 三、把你的音乐放进来

1. 内置方式：把 `mp3 / m4a / aac / wav / ogg / flac` 丢进
   `app/src/main/assets/music/`
   文件名就是曲名，多个文件按名称排序，播完自动下一首。
2. 运行中方式：首页**长按底部播放条** → 系统文件选择器选一首 → 自动持久化授权，下次启动还在。

音乐播放器在 `MusicBox`（单例），状态同步给：首页播放条、悬浮窗面板、通知栏，三处永远一致。

---

## 四、代码结构

```
app/src/main/
├── java/com/wuding/studio/
│   ├── SplashActivity.kt        过渡页
│   ├── HomeActivity.kt          工作室首页（权限 / 音乐 / 主题 / 透明度）
│   ├── WudingApp.kt             进程启动即加载 native + 扫描音乐
│   ├── core/WudingCore.kt       native 门面（版本、握手、每日一言、缓动）
│   ├── core/Prefs.kt            轻量配置
│   ├── floaty/FloatService.kt   悬浮窗宿主（前台服务 + WindowManager 手势/动画）
│   ├── audio/MusicBox.kt        播放器单例
│   ├── audio/MusicService.kt    音乐前台服务 + 通知栏控制
│   └── ui/                      AuroraView / EmblemView / BubbleView /
│                                GlowButton / FeatureCard / MiniPlayer /
│                                IconButton / ProgressLine / UiKit
├── cpp/
│   ├── CMakeLists.txt
│   └── wuding_core.c            C 核心
├── res/layout/                  activity_splash.xml / activity_home.xml
└── assets/music/                内置音乐目录
```

原生层导出的四个 JNI 方法：

- `nativeVersion()`：返回 `无定核心 v1.0 · aarch64` 这类自述串
- `nativeHandshake(pkg, sigHash)`：包名 + 签名摘要 → FNV-1a + 双轮 avalanche → 32 位令牌（签名为空返回 0）
- `nativeQuote(seed)`：在 C 的句子表里按 seed 选一句
- `nativeEase(from, to, t)`：smoothstep 缓动，悬浮窗展开/收起、贴边动画都用它算

---

## 五、权限

- `SYSTEM_ALERT_WINDOW`：悬浮窗（首页会引导去系统设置授权，回来后自动继续启动）
- `FOREGROUND_SERVICE`：悬浮窗与音乐常驻
- `POST_NOTIFICATIONS`（Android 13+）：音乐控制条通知

targetSdk 33，因此不需要 Android 14 的前台服务类型声明；若要升到 34+，给两个 Service 补
`android:foregroundServiceType`（悬浮窗用 `specialUse` 并加 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`，音乐用 `mediaPlayback`）。

---

## 六、还可以继续做什么（按性价比排序）

1. **悬浮窗贴边自动隐藏**：吸到边缘后只露半个球，滑一下再展开，更像系统级工具。
2. **悬浮窗多面板**：面板底部加「便签 / 计时器 / 剪贴板」三个 tab，用同一套展开动画切换。
3. **播放器升级**：换成 Media3/ExoPlayer，加歌词滚动、均衡器、后台切歌淡入淡出。
4. **手势进阶**：双击悬浮球开合、上滑收起、下滑关闭，长按弹出快捷环。
5. **native 深化**：把握手改成真正的签名校验白名单（C 里存公钥指纹），令牌参与悬浮窗解锁；或把每日一言改成 C 里的发音/排版计算。
6. **桌面小组件**：AppWidget 显示每日一言 + 一键开悬浮窗。
7. **主题系统**：极光 / 深空之外加自定义取色，AuroraView 已经支持换色板。
8. **开机自启**：监听 `BOOT_COMPLETED` 恢复悬浮窗（需要用户显式开关，别默认开）。

需要哪个我可以直接在这个工程上继续加。
