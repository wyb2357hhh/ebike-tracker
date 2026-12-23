# 弯道记录 · Ebike Tracker

[![Android CI](https://github.com/wyb2357hhh/ebike-tracker/actions/workflows/android.yml/badge.svg)](https://github.com/wyb2357hhh/ebike-tracker/actions/workflows/android.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

一个**本地优先**的 Android 骑行记录与弯道分析应用。它用 GPS 记录速度、轨迹和停留时间，骑完后再分析每一个弯道的进弯、弯心和出弯表现，并把同一地点的多次经过放在一起比较。

> 这是骑行数据工具，不是计量仪器或交通安全评估系统。请遵守交通法规，不要把手机拿在手里边骑边操作。

## 功能

- **后台记录**：前台定位服务约每秒采样一次，熄屏后继续记录，并在通知栏显示状态。
- **实时骑行信息**：当前速度、距离、耗时和采样状态。
- **本地数据库**：Room 保存骑行、定位样本、弯道和分组；不依赖自有服务器。
- **速度着色轨迹**：支持高德地图；未配置 Key 时自动使用内置 Canvas 轨迹渲染。
- **自动弯道识别**：根据航向角速度和持续时间识别左右弯，过滤漂移和低质量定位。
- **弯道指标**：入弯速度、弯心最低速度、出弯恢复、转弯角度、估算半径、减速幅度和顺滑度。
- **评分与建议**：生成弯道评分、单次骑行评分，以及尽量通俗的骑行建议。
- **同弯对比**：将附近、同方向且角度接近的弯道自动归组，对比多次经过的弯心速度。
- **手动补标**：自动识别遗漏时，可在速度曲线上圈选一段区间补充弯道。
- **诊断导出**：导出 ZIP，包含汇总、原始采样 CSV、弯道 CSV、设备元数据和事件日志。

## 界面与流程

```text
首页
 ├─ 开始骑行 → 后台 GPS 记录 → 结束并分析
 ├─ 最近骑行 → 骑行详情
 │                 ├─ 速度曲线 / 轨迹地图
 │                 ├─ 自动识别或手动补标的弯道
 │                 ├─ 弯道评分与骑行建议
 │                 └─ 同弯历史
 └─ 导出日志 → Android 分享面板
```

## 技术栈

- Kotlin 2.0.21
- Jetpack Compose + Material 3
- Navigation Compose
- Room + KSP
- Android LocationManager / 前台定位服务
- 高德地图 Android SDK（可选底图）
- Gradle 8.9 / AGP 8.7.3

## 环境要求

- Android Studio（支持 AGP 8.7.3 的版本）
- JDK 17
- Android SDK Platform 35
- 最低运行版本 Android 10（API 29）

## 构建

```bash
git clone https://github.com/wyb2357hhh/ebike-tracker.git
cd ebike-tracker
cp local.properties.example local.properties
```

编辑 `local.properties`，把 `sdk.dir` 改为本机 Android SDK 路径。Windows PowerShell 示例：

```powershell
Copy-Item local.properties.example local.properties
# 然后编辑 local.properties；例如：
# sdk.dir=D:/Android/sdk
```

运行测试并构建 Debug APK：

```bash
./gradlew testDebugUnitTest assembleDebug
```

Windows：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

产物位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

### 高德地图 Key（可选）

不配置 Key 也能完成记录、分析、地图轨迹自绘和导出；配置后可以使用高德底图。

1. 在高德开放平台创建 Android Key。
2. 包名填写 `com.ebike.tracker`。
3. 使用对应签名证书的 SHA-1 注册 Debug 或 Release Key。
4. 在 `local.properties` 中加入：

```properties
amap.key=你的高德_Android_Key
```

也可以在构建环境中设置 `AMAP_KEY`，环境变量优先级高于 `local.properties`。

> 高德地图 SDK 及其服务受高德开放平台条款约束，不属于本项目 MIT 许可证的授权范围。详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 算法概要

1. 过滤精度差于 30 米的点，按时间排序并去除重复时间戳。
2. 将 WGS-84 坐标投影到局部米制平面，对位置和速度做轻量平滑。
3. 根据平滑后的航向变化率寻找转弯区间，并按方向、角度差和间隔合并。
4. 在每段弯道中计算入弯、弯心和出弯窗口，以及速度恢复和估算半径。
5. 使用固定刻度而非同批次相对排名计算评分，便于跨骑行比较。
6. 根据弯心位置、方向和转角把同一地点的弯道归组，用于历史对比。

更完整的数据流、阈值和评分说明见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 项目结构

```text
app/src/main/java/com/ebike/tracker/
├── analysis/   # 轨迹构建、弯道检测、指标、评分与建议
├── data/       # Room 实体、DAO、仓库和导出快照
├── diag/       # 诊断日志、设备信息和 ZIP 导出
├── location/   # 前台定位服务与共享记录状态
└── ui/         # Compose 导航、页面、图表和地图
```

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `ACCESS_FINE_LOCATION` | 记录速度、位置和轨迹 |
| `ACCESS_COARSE_LOCATION` | 辅助定位能力声明 |
| `FOREGROUND_SERVICE_LOCATION` | 熄屏/切到后台后继续记录骑行 |
| `POST_NOTIFICATIONS` | 显示正在记录的通知 |
| `WAKE_LOCK` | 避免长距离骑行中记录被系统挂起 |
| `INTERNET` / 网络状态 | 仅在高德底图启用时供地图 SDK 使用 |

## 数据与隐私

- 骑行数据默认只保存在本机应用私有目录。
- 项目不包含自有后端、广告 SDK、账号系统或行为分析。
- “导出日志”会把定位轨迹、设备信息和诊断事件打包；分享后的去向由用户决定。
- 卸载应用或清除应用数据会删除本地记录。当前版本没有云端同步。

完整说明见 [PRIVACY.md](PRIVACY.md)。

## 已知限制

- GPS 精度受设备、天气、高楼和桥下环境影响，速度与轨迹只能作为估算。
- 弯道识别和评分是基于常见城市道路的启发式算法，不适合作为事故鉴定或性能测量依据。
- 当前界面以中文为主，尚未完成多语言资源抽取。
- 持续高频定位会增加耗电，长距离骑行前建议确认电量和系统后台限制。
- AMap 底图需要单独申请 Key；没有 Key 时使用简化自绘地图，不显示道路背景。

### Windows 用户名包含非 ASCII 字符

如果 Gradle 8.9 / JDK 17 在启动测试进程时报 `ClassNotFoundException: worker.org.gradle.process.internal.worker.GradleWorkerMain`，可以把 Gradle 用户目录临时指向纯 ASCII 路径后再运行：

```powershell
$env:GRADLE_USER_HOME = 'D:\gradle-user-home'
.\gradlew.bat --no-daemon testDebugUnitTest
```

## 参与贡献
欢迎提交 Issue 和 Pull Request。提交前请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)，并确保测试通过：

```bash
./gradlew testDebugUnitTest lintDebug
```

请勿在 Issue 中上传未经处理的真实 GPS 轨迹、设备标识或其他敏感数据。

## 许可证

本项目代码采用 [MIT License](LICENSE)。第三方依赖、SDK 和商标仍受各自条款约束，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

**English:** Ebike Tracker is a local-first Android app for GPS ride logging and corner-by-corner analysis. It records speed and tracks in the background, detects corners, scores entry/apex/exit behavior, and compares repeated passes through the same corner. All ride data stays on-device unless the user explicitly exports it.