# LiRadio

安卓收音机 App。应用名 **LiRadio**，启动封面与主视觉均为红色 `LiRadio` 字母。

## 〇、已打包好的 APK

`LiRadio-debug.apk`（约 22 MB）已用 Android SDK 35 / JDK 17 实际编译完成并通过签名校验：

- 包名：`com.liradio.app`，版本 1.0（versionCode 1）
- 兼容：Android 5.0（API 24）及以上，targetSdk 35
- 签名：Android 标准调试签名，可直接传到手机安装（首次安装需允许「安装未知来源应用」）

**播放引擎升级（解决起播慢 / 播放中断 / 卡顿）**

- 播放引擎为 **ExoPlayer（Media3）**，单一播放器、一条播放路径：点播放一律完整 `setMediaItem + prepare + playWhenReady=true`（唯一经过验证"一定能出声"的可靠路径）。
- **断流静默重连**：网络流中断后按指数退避 0.4s→0.8s→…→6.4s 静默重连，连续失败 6 次才提示。
- **音频焦点管理**：来电、微信语音或其他 App 播放时自动让出音频，结束后自动恢复；拔耳机自动暂停。
- 缓冲 min 8s / max 60s / 起播 1s / rebuffer 恢复 4s；连接超时 15s、读超时 30s、跟随重定向。
- 前台播放服务用 `startForegroundService` 规范启动，声明 `foregroundServiceType=mediaPlayback`，兼容 Android 15（targetSdk 35）。

**关于"秒开 / 卡顿"的说明（重要）**

此前几版尝试过"双播放器 + 本地缓存预热"来实现首播秒开，但引入了无声、播 2 秒卡、乃至网络直播完全无声音的回归。现已**彻底移除该复杂机制**，回到最可靠的单播放器架构——优先保证"能正常收听"。

客观限制：预置的是免费公网电台流，实测首包需 1.6~10 秒、服务器供速常低于音频码率，因此网络直播的首播等待与偶发卡顿源自私有的流媒体服务器，App 侧已用超时/缓冲/静默重连尽可能吸收，但无法根除。实践建议：

- 想要**秒开且完全流畅**：对常听电台点一次「下载到本地」，切到「离线缓存」模式播放，声音完全来自手机本地，不受网络影响。
- 网络直播模式：9 个预置电台均已换成实测可用的 `qtfm.cn` 流；若某台失效，可在「自定义」里替换流地址。

**流畅度优化**

- 频率/音量滑杆、收藏、定时等状态改为内存态即时生效，磁盘写入做 200ms 合并；拖动滑杆不再逐帧写盘，也不再做文件存在性检查。
- 通知栏只在播放状态或电台真正变化时刷新，避免连续调频时反复重建通知。
- 系统音量按整数量化去重下发；打赏二维码改在后台线程生成；启动封面从 1.7 秒缩短到 0.65 秒。

**后台占用清理**

- 播放服务改为 `START_NOT_STICKY`，不再被系统杀掉后自动复活空转；服务意外销毁时会停止残留播放，不会留下无通知的后台音频。
- 停止播放 30 秒后彻底释放音频线程与播放器实例；期间再次播放仍可秒开复用。
- 移除未使用的 `WAKE_LOCK` 权限。
- 保留的必要后台：播放时的前台服务通知、用户主动启用的定时闹钟、开机后恢复定时任务；关闭定时后不会注册任何闹钟。

**定时与开机恢复（本次完善）**

- 修复了开机恢复时可能读到未加载的默认设置、导致闹钟没有重建的问题：现在会等待设置从磁盘加载完成后再判断。
- 应用每次启动也会校正一次闹钟，防止闹钟被系统清理后丢失。
- 已声明 Android 12+ 精确闹钟权限；未获授权时自动降级为允许少量延迟的闹钟，定时仍可用。定时卡片中会出现「未获精确闹钟权限」提示和「去授权」入口。
- 开机恢复仅在用户开启定时功能时生效；关闭定时后不会注册或恢复任何闹钟。

## 一、用 Android Studio 构建 / 重新打包

1. 安装 Android Studio（建议 Ladybug 或更新版本）+ Android SDK 35 + JDK 17。
2. `File → Open` 选择本目录 `LiRadio/`。
3. 等待 Gradle 同步完成。
4. 连接真机或启动模拟器 → 点击 Run。
5. 打包 APK：`Build → Build Bundle(s) / APK(s) → Build APK(s)`。

> 本项目未附带 `gradlew` 脚本，直接用 Android Studio 打开即可；如要用命令行，可在项目根目录执行 `gradle wrapper` 生成包装器后再 `./gradlew assembleDebug`。
> `settings.gradle.kts` 已加入阿里云镜像（首选）并保留 Google / Maven Central 兜底，国内网络也能顺利同步依赖。

## 二、功能对应

| 需求 | 实现位置 |
| --- | --- |
| 无网络收听无线电台 | `radio/SystemTunerBackend.kt`（真 FM/AM 射频）、`radio/MediaRadioBackend.kt` + `data/StationRepository.kt`（离线缓存） |
| 调频 / 调幅 + 音量 | `ui/MainScreen.kt` 的频段切换、频率滑杆、步进按钮、音量滑杆；`model/BandSpec.kt` 定义中国 FM 87.5–108MHz / AM 531–1602kHz 频段 |
| 收藏电台 | `data/StationRepository.kt` 使用 DataStore 持久化，`ui/MainScreen.kt` 星标与收藏列表 |
| 自定义播放 / 停止时间 | `timer/TimerScheduler.kt`（AlarmManager）、`receiver/TimerReceiver.kt`、`receiver/BootReceiver.kt` |
| 打赏作者 | `ui/DonationDialog.kt`：弹窗内只显示二维码（微信号已编码在二维码中），另有一键打开微信；界面任何位置均不显示号码 |
| 名称 LiRadio | `AndroidManifest.xml` 的 `android:label`、`strings.xml` |
| 红色 LiRadio 字母封面 | `ui/SplashScreen.kt`、`tools/generate_icons.py` 生成的各密度 mipmap 图标、`preview/liradio-cover.jpg` |

## 三、关于"无网络收听"的重要说明

安卓的 FM/AM 射频接口 `android.hardware.radio` 是 **`@hide` / `@SystemApi`**，并且需要 **`android.permission.ACCESS_RADIO`**（`signature|privileged` 级别）。
这意味着：

- 普通第三方 APK **无法直接驱动手机自带的 FM/AM 芯片**，即使声明该权限也不会被授予。
- 只有以下环境能使用本 App 的「硬件收音」模式：
  1. 应用随 ROM 预装并被平台证书签名；
  2. 设备已 root，并把应用安装为系统应用 / 授予 `ACCESS_RADIO`；
  3. 使用厂商提供的收音 SDK（需单独集成）。

因此 App 内置三种可随时切换的来源：

| 模式 | 是否真离线 | 条件 |
| --- | --- | --- |
| **硬件收音** | 是，完全离线，直接收空中电波 | 系统签名 / root 的带 FM/AM 芯片设备 |
| **离线缓存** | 是，飞行模式可听 | 先联网下载一次电台音频；可添加自己的流地址 |
| **网络直播** | 否，需要网络 | 任意设备 |

普通手机请选「离线缓存」模式：在「自定义」里添加带流地址的电台 → 点击「下载到本地」→ 之后断网也能播放。

9 个预置电台均已配置公开网络流地址（`model/Station.kt` 的 `defaultPresets`），可直接用「网络直播」收听，也可点「下载到本地」后离线播放。直播流没有终点，缓存上限约 16MB（约 35 分钟）。公开流地址可能因地区/运营商变化失效，可在「自定义」里替换。

## 四、目录结构

```
LiRadio/
├── app/src/main/java/com/liradio/app/
│   ├── MainActivity.kt / LiRadioApplication.kt
│   ├── model/       频段、电台、收音模式
│   ├── data/        DataStore 持久化、音频缓存下载
│   ├── radio/       三种收音后端 + 播放引擎
│   ├── timer/       定时闹钟
│   ├── receiver/    定时与开机广播
│   ├── service/     前台播放服务与通知栏控制
│   ├── ui/          封面、主界面、打赏弹窗、主题
│   └── util/        ZXing 二维码生成
├── app/src/main/res/mipmap-*/   红色 LiRadio 图标
├── tools/generate_icons.py      图标与封面生成脚本
└── preview/index.html           可在浏览器直接打开的 UI 预览
```

## 五、注意事项

- 定时播放依赖精确闹钟（`setExactAndAllowWhileIdle`）；部分国产 ROM 需要在系统设置中把 LiRadio 加入「自启动 / 后台高耗电白名单」。
- 前台服务需要通知权限（`POST_NOTIFICATIONS`，Android 13+ 首次启动会请求）。
- 下载电台流使用了 `usesCleartextTraffic="true"` 以支持 http 地址；正式发布建议改用 https 并移除该配置。
