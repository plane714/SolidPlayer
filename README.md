<h1 align="center">Kept You waiting huh?</h1>

<p align="center"><b>SolidPlayer</b> —— 为本地番剧配上弹幕的轻量安卓播放器</p>

<p align="center">
  <img alt="platform" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white">
  <img alt="kotlin" src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white">
  <img alt="compose" src="https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white">
  <img alt="media3" src="https://img.shields.io/badge/Media3-1.11.1-FF6F00">
  <img alt="license" src="https://img.shields.io/badge/license-MIT-green">
</p>

---

## 简介
人话发言：<br>
啊，我要用AI生成一款超绝无敌的播放器，<br>
那必须得是原生安卓Jetpack Compose，<br>
UI用Material 3 Expressive，<br>
配上大厂都不肯适配的预见式返回<br>
（结果改炸了），<br>
播放器用最新版本的Media3（🤓），<br>
ass字幕用libass库解决。<br>
我也不知道是不是屎山代码，<br>
It just works!<br>
面向结果的编程😎<br>

Gemini Pro额度已用完，天才程序员陨落😋<br>

接下来是AI发言：<br>
SolidPlayer 是一款**纯本地**的 Android 番剧播放器：把设备里的视频交给它，它会自动识别「这是哪部番剧的第几集」，再从**弹弹play 开放弹幕网络**拉取对应弹幕，叠加在画面内同步播放。

没有在线片源、没有账号体系、没有视频上传 —— 视频始终留在你的设备上，App 专注做好**自动发现 → 智能识别 → 节流拉弹幕 → 同步渲染**这条核心链路。

> 一个视频文件 ↔ 一个 `episodeId`（番剧集编号），这是识别线与弹幕线之间唯一的耦合点，也是整个项目的架构基石。

---

## 核心特性

### 媒体库、搜索与文件夹管理
- **全机自动发现**：合并文件系统遍历与 MediaStore 索引，按目录聚合为「文件夹」，支持下拉刷新与分级权限适配（API 30+ 使用 `MANAGE_EXTERNAL_STORAGE`，API 29 自动降级 MediaStore）。
- **全库本地搜索**：支持多关键词 AND 跨字段匹配（文件名 / 目录名 / 作品名 / 剧集名）与相关度排序，搜索结果直达播放页。
- **一键续播**：首页右下角悬浮按钮（FAB）追踪最近播放的视频，支持一键继续上次播放进度。
- **NEW 标记**：7 天内新增且未打开过的剧集自动打标，点开即消。
- **置顶区块与拖拽排序**：支持图钉置顶（最多 50 个，构成顶部固定区块）与自研长按拖拽排序；详情页支持二次确认删除原文件。

### 智能识别与 API 节流保护
- **哈希 + 文件名双保险**：前 16MB 流式 MD5 哈希 + 文件名规则解析，并按 `(uri, size, lastModified)` 缓存指纹。
- **六道节流闸门**：DB v4 识别状态机与 7 天无匹配负缓存、关闭弹幕懒加载、本地启发式跳过相机/录屏/短视频自动识别、同哈希复用与 Single-Flight/多候选内存直选、HTTP 429 全局冷却熔断器、分级弹幕缓存（连载 24h / 完结 7 天 / 空弹幕 7 天 + 30 天 Stale 兜底）。
- **保守自动绑定**：仅在匹配唯一明确时自动绑定，多候选不猜测，支持文件夹详情页与播放页侧边栏 0 请求直选。

### 自研位图化弹幕引擎
- **画面内裁剪与位图光栅化**：独立于播放内核（仅依赖 `PlayerClock` 与视频显示矩形），文字先光栅化为不透明位图再整体乘不透明度，彻底消除半透明重影，竖屏播放横屏片时弹幕不越界黑边。
- **自适应默认样式**：540p 画幅 25px 等比字号、2px 等比行距、1.3dp 重墨描边、100% 不透明度、8s 滚动时长，支持显示区域比例、字号、速度、描边、不透明度、屏蔽词与每集时轴偏移实时调节。

### 沉浸式播放与字幕
- **首帧防拉伸门控**：先按视频真实显示比例（含 SAR / 旋转）完成布局再绑定 Surface，消除打开或切集瞬间的画面拉伸。
- **完整手势与系统集成**：单击切显隐、双击暂停/播放、长按 **3 倍速**、横滑快进/快退（满屏 ≈ 90s）；右下角两态全屏切换（「跟随系统 ↔ 横屏全屏」，严格尊重系统旋转锁定）；接入 `MediaSession` 系统媒体控件与退后台自动暂停；支持 Android 13+ 预测性返回并恢复列表滚动位置。
- **横屏截图与分享**：横屏播放右侧提供截图入口，通过 `PixelCopy` 抓取视频帧并叠加合成普通/ASS 字幕与弹幕，保存至系统相册 `Pictures/SolidPlayer`，支持缩略图实时预览（3 秒未点击或从大图返回后自动消失）、点击查看大图、系统分享及删除。
- **Media3 字幕层**：支持 sp 字号（12–40sp，默认 22sp）、描边开关、默认语言自动匹配，覆盖内嵌样式并保持透明背景。

### Material 3 Expressive 视觉与设置
- 完整 48 角色 M3 配色与 M3E 弹簧动效体系，支持浅色 / 深色 / 跟随系统与 Android 12+ 动态取色（Material You）。
- 弹弹play `AppId` / `AppSecret` 由用户手动填写并存放在应用私有 DataStore，绝不打包进 APK；支持弹幕与缩略图缓存统计及一键清理。

---

## 下载

前往 [**Releases**](https://github.com/plane714/SolidPlayer/releases/latest) 下载最新的 `solidplayer-<version>-release.apk`（`arm64-v8a`，Android 7.0+ / `minSdk 24`）。

首次使用：在「设置 → 弹弹play 凭据」填入你在[弹弹play 开放平台](https://www.dandanplay.com/open.html)申请的 `AppId` 与 `AppSecret`；未配置时仍可正常扫描、搜索与播放本地视频。

---

## 技术栈与工程结构

| 维度 | 选型 |
|---|---|
| 语言与构建 | Kotlin `2.2.10` · AGP `9.4.1` · Gradle `9.6.0` · KSP `2.3.12` · `compileSdk/targetSdk 37` · `minSdk 24` |
| UI 与设计系统 | Jetpack Compose（BOM `2026.09.00`）· Material 3 `1.4.0`（M3 & M3E） |
| 播放与字幕 | Media3 / ExoPlayer `1.11.1`（单核）· `media3-session` |
| 弹幕引擎 | 自研位图化 Canvas 引擎（`:core:danmaku`，零 Compose / 播放内核依赖） |
| 数据与网络 | Room `2.8.5`（Schema v4）· DataStore `1.2.1` · Retrofit `3.0` + OkHttp `5.5` + kotlinx.serialization |
| DI 与异步 | Hilt `2.60.1` · Coroutines & Flow（`@ApplicationScope`，不引 WorkManager） |

```text
solidplayer/
├── app/            # :app           Compose 页面、导航、主题、ViewModel、Hilt 装配、MediaSession
├── core/
│   ├── data/       # :core:data     网络/签名/熔断、凭据、哈希、文件名解析、扫描、Room、DataStore、Repository
│   ├── player/     # :core:player   Media3 封装、Media3PlayerClock
│   └── danmaku/    # :core:danmaku  解析、过滤、轨道分配、位图化 Canvas 渲染（无 Compose）
├── docs/           # 统一文档中心（架构、UI 规范、开发指南、维护规划、版本日志）
└── scripts/        # 发布打包脚本与 M3 静态配色生成脚本
```

---

## 文档中心

所有工程文档已统一收口至 [`docs/`](docs/README.md)：

- [**文档中心总览**](docs/README.md) — 文档分工与同步纪律
- [**系统架构设计**](docs/ARCHITECTURE.md) — 模块依赖、弹弹play 协议、Room v4、自研弹幕引擎、播放门控与六道节流
- [**UI 与主题设计规范（M3 & M3E）**](docs/DESIGN_SPEC.md) — 主题令牌、共享组件、`material3 1.4.0` API 边界与 UI 不变量
- [**开发、构建与避坑指南**](docs/DEVELOPMENT.md) — 离线构建命令、固定签名发版与实战踩坑清单
- [**长期维护规划与技术债**](docs/MAINTENANCE.md) — 技术债清理清单、演进触发条件、发版 SOP 与后续路线
- [**版本变更日志**](docs/CHANGELOG.md) — 完整版本记录与早期里程碑

---

## 快速构建

需要 JDK 17 与 Android SDK（`compileSdk 37`），离线构建说明与一键发版脚本见 [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md)：

```bash
# Debug 包
./gradlew :app:assembleDebug --offline

# Release 包（使用本地固定签名配置）
./gradlew :app:assembleRelease --offline
```

---

## 致谢与声明

- 弹幕数据来自 [弹弹play 开放平台](https://doc.dandanplay.com/)。
- 技术思路同源 [xyoye/DanDanPlayForAndroid](https://github.com/xyoye/DanDanPlayForAndroid)，本项目代码独立实现。
- 本项目仅供个人学习与本地媒体播放使用，请勿用于任何商业或侵权用途。

## License

[MIT](LICENSE) © 2026 张三
