# 云麓空间（AppManager）

一款完全离线的 Android 应用管理器：枚举与查看已安装应用、管理存储与清理、查看使用周报与隐私评分、提取安装包与归档，并通过自建渠道自更新。无服务端、不采集个人数据，所有规则与判定在本机完成。

- **包名**：`com.yunlu.kongjian`
- **当前版本**：3.1.0.007（versionCode `31007`）
- **市场编号**：7
- **minSdk / targetSdk / compileSdk**：24 / 35 / 35
- **签名主体**：CN=msll（release 自签，证书 SHA-256 `0d16f4a4…2498a05d`）

## 功能清单

| 模块 | 能力 |
|---|---|
| 应用列表 | 用户/系统应用分组、名称/包名/拼音搜索、按名称/大小/安装时间/占用排序、多选批量操作、图标与版本展示 |
| 应用详情 | 签名指纹、权限清单与危险权限高亮、组件信息、APK 提取、`.kaz` 归档、系统页跳转、卸载入口 |
| 存储与清理 | 设备卷总量/已用/可用与分段占比、缓存/残留/重复文件/大文件/空目录/微信 QQ 专清、回收站（7 天可恢复）、白名单排除 |
| 使用周报 | 各应用前台时长、启动次数、近 7 天排行；无使用记录权限时整块隐藏，不兜底为 0 |
| 隐私视图 | 追踪 SDK 家族识别（本地规则库）、权限分级展示、隐私评分与图文报告 |
| 提权通道 | Shizuku 桥接：冻结/停用、强停、清缓存、静默安装/卸载入口；普通模式只读，提权失败自动回退 |
| 提取与归档 | base APK 导出、完整分片集打包、系统分享、另存下载目录、APK 元信息检查 |
| 自更新 | 四候选清单源、分阶段 rollout、版本撤回、忽略版本、仅 Wi-Fi、断点续传、SHA256 校验、30 分钟清单缓存 |
| 体验 | 深浅色/动态取色/紧凑行、快捷磁贴、桌面部件、反馈页（离线生成）、崩溃落盘回显 |

## 技术栈

- Kotlin 2.0.21 + Jetpack Compose（Material 3）+ Navigation Compose
- MVVM：`StateFlow` + `combine` 派生 UI 状态，`collectAsStateWithLifecycle`
- Hilt（KSP）依赖注入；kotlinx.coroutines
- 纯 JVM 规则层：更新渠道、体检评分、急救淘汰、追踪器匹配、崩溃分类、清理规则、能力分层均可脱离 Android 单测
- Shizuku API 13.1.5（可选增强通道）
- JDK 17，Gradle 8.9，AGP 8.7.3

## 目录结构

```
app/src/main/java/com/yunlu/kongjian/
├── AppManagerApplication.kt        # @HiltAndroidApp
├── MainActivity.kt                 # @AndroidEntryPoint + NavHost + 首启模式引导
├── core/
│   ├── model/Models.kt             # AppInfo / AppDetail / PermissionInfo / 过滤排序
│   ├── permission/                 # 能力分层：Capability / Rules / Repository
│   ├── rules/                      # 纯规则：Clean / Crash / Health / PrivacyScore / Rescue / Tracker / Update
│   └── util/                       # 格式化、拼音索引、存储历史、偏好
├── data/
│   ├── AppRepository.kt            # PackageManager 封装、广播监听、使用记录探测
│   ├── ApkExtractor.kt             # 安装包提取与分片集打包
│   ├── ArchiveManager.kt            # .kaz 归档与还原
│   ├── JunkScanner.kt              # 垃圾/残留/重复/大文件扫描
│   ├── StorageGuard.kt            # 增强模式与白名单本地状态
│   ├── Updater.kt                  # 清单拉取、切源、校验、下载调度
│   ├── download/UpdateDownloadService.kt
│   └── shell/ShizukuBridge.kt      # Shizuku 桥接与静默操作
├── feature/
│   ├── applist/  appdetail/  boost/  category/  clean/
│   ├── feedback/  home/  privacy/  profile/  quicktile/
│   ├── settings/  storage/  usage/  widget/
└── ui/theme/  ui/update/
```

## 构建与运行

**本机已验证环境**：JDK 17（`E:\tool\java`）、Gradle 8.9（`E:\tool\gradle-8.9\bin\gradle.bat`）、Android SDK 35（`D:\Android\Sdk`）。

```powershell
# 编译 release（必须在源码原目录执行；签名相对路径依赖目录层级）
$env:JAVA_HOME = "E:\tool\java"
$env:PATH = "E:\tool\java\bin;$env:PATH"
& "E:\tool\gradle-8.9\bin\gradle.bat" :app:assembleRelease --console=plain

# 全量单测（中文工程路径下 TestWorker classpath 解析失败，须走 ASCII junction 旁路）
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run_tests_ascii.ps1
```

- 签名配置在未入库的本地 `keystore.properties`；缺失时 release 回退 debug 签名，保证本地/CI 仍可编译。
- 产物：`app/build/outputs/apk/release/云麓空间-v<versionName>-release.apk`。

## 权限说明

| 权限 | 用途 |
|---|---|
| `QUERY_ALL_PACKAGES` | Android 11+ 列出全部已安装应用（普通权限，安装即授） |
| `PACKAGE_USAGE_STATS` | 使用时长/启动次数/周报；特殊权限，首启引导与设置页可跳转授予，未授则隐藏使用 UI |
| `REQUEST_INSTALL_PACKAGES` | 调起系统安装器安装更新包 |
| 所有文件访问（特殊权限） | 增强模式下扫描公共存储与清理；基础模式不申请 |

- **无网络采集**：除更新检查与下载外不联网；规则库本地内置，不上传个人数据。
- 卸载一律走系统卸载界面由用户确认；静默卸载/停用仅在 Shizuku 通道下提供。
- 提取安装包只读取系统分区，不修改系统文件；提取结果经 FileProvider 授权给分享目标。

## 文档索引

| 文档 | 说明 |
|---|---|
| [`docs/DEVELOPMENT_LOG.md`](docs/DEVELOPMENT_LOG.md) | 开发记录：三代演进、版本里程碑、关键决策与遗留债 |
| [`docs/ROADMAP.md`](docs/ROADMAP.md) | 后期方向展望：P0–P3 路线、同类参照、风险边界 |
| [`docs/AI_DEV_LOG.md`](docs/AI_DEV_LOG.md) | AI 协作开发总结：分工、证据分级、固化旁路与踩坑清单 |
| [`docs/三代方案-V3.0.0.md`](docs/三代方案-V3.0.0.md) | 三代产品与技术方案（当前有效规划） |
| [`docs/初版方案-V1.0.0.md`](docs/初版方案-V1.0.0.md) | 第一版方案（已落地） |
| [`docs/二代方案-V2.0.0.md`](docs/二代方案-V2.0.0.md) | 二代方案（未实施，已归档） |
| [`docs/复盘记录.md`](docs/复盘记录.md) | 每版三行复盘：改了什么、卡在哪、留下什么债 |
| [`docs/回归清单.md`](docs/回归清单.md) | 发版前逐项回归清单 |
| [`docs/worknotes/`](docs/worknotes/) | 过程台账、静态建档、方向调研等原始工作记录 |
| [`scripts/`](scripts/) | 投递/测试/索引生成脚本与 ASCII 旁路单测脚本 |

## 分发渠道

更新清单与安装包通过自建多源分发，任一源不可用时横向切源：

- 阿里云更新器市场 inbox（主源）
- 浪浪云 `/yunlu/`、`/yunlu2/` 双路径
- GitHub Release 资产 + GitHub Pages / raw 清单
- Gitee `yunshen-ota`（按版本 tag）与 `yunshen-apks`（归档集合）
