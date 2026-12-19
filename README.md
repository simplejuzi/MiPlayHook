# MiPlayHook

在 ColorOS 的系统「媒体输出」面板里直接使用小米妙播（MiPlay）音箱/电视的 LSPosed 模块 + 宿主 App。

本仓库：<https://github.com/simplejuzi/MiPlayHook> · 更新日志与安装包见 Releases。

## 二改说明与原作者鸣谢

> 本项目由酷安作者「再多吃一口饭」（酷安主页：<https://www.coolapk.com/u/2456761>）基于 CozyTing（窝爱听，原作者 JasirVoriya，仓库 https://github.com/JasirVoriya/cozyting）进行二改开发，遵循 AGPL-3.0-only 许可。

## 原作者与来源（必须保留）

- **原作者**：JasirVoriya（GitHub）
- **原仓库**：<https://github.com/JasirVoriya/cozyting>
- **原项目**：窝爱听 / CozyTing
- **原项目许可**：GNU AGPL-3.0-only

本项目**内置并复用**了 CozyTing 的以下部分，所有协议核心与采集 helper 都来自上游，不是本仓库原创：

- `lib/arm64-v8a/libcozyting_core.so` —— MiPlay 协议核心
- `assets/helper.jar` —— 上游 `com.cozyting.app.capture.shell.ShellAudioHelperMain` 等采集 helper 类（从 CozyTing APK 的 `classes.dex` 提取）
- 协议调用、发现 JSON 解析、AAC 采集流程参考其源码

上游源码：<https://github.com/JasirVoriya/cozyting>  
本项目自身代码同样以 **AGPL-3.0-only** 发布，详见 `LICENSE`、`NOTICE.md`。

## 适用系统环境

| 项 | 要求 |
|---|---|
| 手机系统 | **ColorOS 17**（OPPO / 一加 / realme），已在 OnePlus 设备实测 |
| 架构 | arm64-v8a |
| Android | 10+（minSdk 29） |
| Root | Magisk 或 KernelSU，需能 `su` |
| 框架 | LSPosed，需支持 libxposed API 101/102（如 LSPosed 2.x） |
| 作用域 | `com.android.systemui` |
| 网络 | 手机与接收端在同一 Wi-Fi / 局域网 |
| 接收端 | 支持 MiPlay 的小米/Redmi 音箱、声明 MiPlay 的小米电视 |

**当前不支持**：小米 HyperOS/MIUI、vivo OriginOS、华为 EMUI、三星 One UI、Pixel AOSP 等其它 ROM（hook 依赖 ColorOS 的 SystemUI 类）；其它 ColorOS 版本未验证；32 位设备不支持。

接收端兼容性参考 CozyTing 的 `docs/COMPATIBILITY.md`（例如小米音箱 L17A 单台可用，小爱音箱 Pro LX06 部分可用/多台存在已知问题，其它型号待社区实测）。本项目不实现 DLNA / AirPlay / Google Cast。

## 功能（v0.14.1）

1. **系统媒体输出面板注入**：本机 + 真实 MiPlay 设备与原生「扬声器」在同一个可滚动列表；图标按类型自动区分（手机/音箱/电视）
2. **播放控制条**：上一首 / 播放暂停 / 下一首（走系统活跃媒体会话的 `MediaController`，透明背景）
3. **设备发现**：后台调用 `discoverJsonEx`（mDNS）；面板打开时立即刷新，空闲时降低频率；结果缓存
4. **投送**：选择设备 → root 采集 helper（AudioPolicy 全局媒体或单 App）→ AAC-LC 256kbps → 协议核心推流；采集时静音本机
5. **本机切换**：投送中显示「切回本机」行；点原生扬声器/蓝牙/耳机行或接入耳机时也会停止投送并恢复手机输出
6. **采集范围**：默认全局媒体采集（所有 App 都投送）；可在「设置」里切换为按发起投送的 App 隔离采集
7. **页面内音量控制**：投送时在输出面板选中设备行内点击/拖动音量条调节音箱音量；系统音量键/音量条不再控制妙播设备（两者解耦）
8. **多设备**：长按设备行加入/移出组合（核心支持多接收端）
9. **断线重连**：helper 心跳/PCM 中断后 30 秒内最多重连 2 次
10. **省电**：面板关闭且未投送时延长发现间隔（20 秒）；投送时持有 WifiLock；状态变化用广播即时推送，轮询放宽到 6 秒
11. **播放状态联动**：媒体暂停时停止推流并暂停设备，恢复播放时自动续流
12. **首次设置引导**：通知权限 → 忽略电池优化 → Root 权限 → LSPosed 模块检测 → 启动服务；前 4 步全过前第 5 步禁用
13. **自动启动**：完成引导后 `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` 自动启动前台服务；App 打开或 Provider 被调用时也会按需拉起
14. **安全**：Provider 校验调用方 UID（只允许自身 / system / SystemUI / root）
15. **完全内置**：不需要安装窝爱听，也不依赖外部 cozyting.apk（helper 已打进 assets）
16. **重启系统界面**：App 内一键 `kill $(pidof com.android.systemui)`，用于更新模块后重载
17. **自动更新**：设置页可开关自动检查更新；启动时从 GitHub Releases 检查新版本，可在 App 内下载并调起系统安装
18. **状态卡片与日志**：首页显示服务、模块、发现设备、采集范围、当前真实输出；日志与检测页支持运行检测、复制/清空日志；跟随系统明暗主题
19. **设备行音量**：选中的妙播设备行支持点击跳音量、按住拖动调音量；系统音量与妙播音量互相独立
20. **统一设置页**：底部导航为 首页 / 设置 / 介绍 / 关于；功能开关集中放在「设置」页
21. **后台保活与恢复**：投送时前台服务 + 60 秒守护 Alarm；划掉最近任务后 `onTaskRemoved` 重启服务；服务重建后自动恢复上次投送（15 分钟内）；通知栏提供「停止投送」；开机不会自动恢复上次投送

## 界面结构

底部导航四个入口：

- **首页**：运行状态卡片（后台服务 / 模块注入 / 发现设备 / 采集范围 / 当前输出 / 最近错误）、首次设置与权限引导（通知权限 / 电池优化 / Root / LSPosed / 后台服务 / 精确闹钟 / 后台运行与自启动 / 最近任务锁定）、快捷操作（日志与检测 / 重启系统界面 / 停止投送）
- **设置**：功能开关 / 后台保活（ColorOS）说明
  - **全局媒体采集**：开 = 手机所有 App 的媒体声音都投送；关 = 只投送发起投送的那个 App
  - **检测日志**：开启后把详细诊断日志写入应用私有文件
  - **自动检查更新**：启动时从 GitHub Releases 检查新版本
  - 工具入口：日志与检测
- **介绍**：项目说明、工作原理、使用步骤、设置说明、适用环境、已知限制、二改与致谢
- **关于**：二改作者 / 原作者 / 上游仓库 / 本模块仓库 / 软件更新（检查、下载、安装）
- **日志与检测**：从首页或设置进入；运行检测、复制日志、清空、查看运行日志

## 安装 / 使用

1. 安装构建好的 APK（或 Releases 中的 APK）
2. LSPosed 中启用 **MiPlayHook**，作用域勾选 `com.android.systemui`
3. 打开 App，按顺序完成 5 步引导；前 4 步通过后会自动启动后台服务
4. 重启手机或点 App 内「重启系统界面」让模块生效（更新模块后必须重载 SystemUI）
5. 在任意音乐 App 播放歌曲 → 下拉控制中心 → 媒体卡片 → 输出设备

首次投送时会弹出 Magisk root 授权，允许即可。

## 后台保活与自动恢复

- `HostService` 是前台服务：常驻通知、`START_STICKY`、`android:stopWithTask="false"`
- 投送期间每 60 秒通过 AlarmManager 做一次守护唤醒；划掉最近任务时 `onTaskRemoved()` 也会立即安排重启
- 投送目标会持久化（IP、目标包名、暂停状态）；如果进程被重建，服务在 15 分钟内会自动重连上次设备
- `onDestroy()` 在投送中不会主动关闭投送，只安排重启
- 开机广播会清掉上次投送状态，不会开机自动投送
- 通知栏可以一键「停止投送」
- **权限引导**：首页首次设置中可直接授权精确闹钟，打开应用设置开启后台运行/自启动，并查看最近任务锁定说明；设置页也有完整后台保活步骤
- **限制**：系统「强行停止」、深度清理、应用被卸载时仍会中断；ColorOS 还需要在设置中允许后台运行/自启动，并建议锁定最近任务

## 发布与自动更新

App 通过 GitHub API 读取本仓库最新的 Release：

`https://api.github.com/repos/simplejuzi/MiPlayHook/releases/latest`

发新版本的步骤：

1. 更新 `AndroidManifest.xml` 的 `versionCode` / `versionName`
2. 构建并签名 APK
3. 在 GitHub 新建 Release，tag 使用 `vX.Y.Z`（例如 `v0.14.1`），并上传 `.apk` 附件

App 会取 tag 去掉前导 `v` 与当前版本比较，选择 Release 里第一个 `.apk` 附件在应用内下载，再通过 `PackageInstaller` 调起系统安装。首次使用需要允许「安装未知应用」。

## 构建

需要：

- JDK 17
- Android platform `android.jar`（本项目使用 API 30）
- libxposed API 101 的 `classes.jar`（来自 `io.github.libxposed:api:101.0.1` 的 AAR）
- androidx `recyclerview`、`core`、`customview` 的 classes.jar（本项目用 recyclerview 1.3.2、core 1.12.0、customview 1.0.0）
- R8 / D8 jar
- Android build-tools 的 `aapt`、`zipalign`、`apksigner`

```bash
export ANDROID_JAR=/path/to/android.jar
export LIBXPOSED_JAR=/path/to/libxposed-api-classes.jar
export RV_JAR=/path/to/recyclerview-classes.jar
export CORE_JAR=/path/to/core-classes.jar
export CUSTOMVIEW_JAR=/path/to/customview-classes.jar
export R8_JAR=/path/to/r8.jar
export KEYSTORE=/path/to/release.keystore KEY_ALIAS=hook KEYSTORE_PASS=yourpass
bash scripts/build.sh
```

`assets/helper.jar` 重新生成方法见 `scripts/make-helper.sh`（需要上游 CozyTing APK）。
`lib/arm64-v8a/libcozyting_core.so` 来自上游 CozyTing APK 的 `lib/arm64-v8a/`。

## 已知限制

- 仅适配 ColorOS 17；其它系统/其它 ColorOS 版本需要另写适配，升级可能失效
- 采集依赖 root
- 妙播音量只在输出面板选中的设备行内调节；系统音量键/音量条已与妙播音量解耦
- 后台保活并不能绕过系统强行停止；ColorOS 的"允许后台运行/自启动"和最近任务锁定仍建议开启
- 自动恢复依赖 AlarmManager；未授予精确闹钟权限时重启可能延迟
- 单 App 采集依赖面板能提供 MediaController；开启「全局媒体采集」时不受此限制
- 小爱音箱 Play 系列不支持妙播，无法加入投送或多设备组合
- 多设备同步、真实音箱全流程尚未在本仓库内做完整真机验证
- 目标 targetSdk 为 30；升级到 Android 14+ 需要补前台服务类型等规则
- 依赖的 CozyTing core/helper 为 AGPL-3.0，对外分发需遵守 AGPL 的开源义务

## 许可

GNU Affero General Public License v3.0 only —— 见 `LICENSE`。  
由于本项目包含/依赖 CozyTing（AGPL-3.0-only）的代码与二进制，分发时必须提供完整的对应源代码并保留原作者署名与许可声明。
