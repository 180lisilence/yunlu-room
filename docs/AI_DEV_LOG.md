# AI 开发对话总结记录 · 云麓空间

> 本文汇总本工程在 AI 协作开发过程中的需求演变、分工模式、证据口径、固化旁路与典型踩坑，便于后续会话快速接续。事实来源为 `docs/复盘记录.md`、`docs/DEVELOPMENT_LOG.md`、`docs/worknotes/` 台账与 git 提交历史；不替代代码本身。

## 一、协作模式

工程在用户指定的 E 盘目录内闭环，AI 按固定链路推进，每个阶段产出可核验结果：

1. **摸底**：读 Manifest / `build.gradle.kts` / 源码树 / 现有文档，确认包名、版本、模块清单与可构建状态。
2. **筛查分级**：静态梳理逻辑、UI、数据缺口，按可落地性与风险分级（A/B/C/D 或 P0–P3）。
3. **检索对照**：检索同类商业软件与开源包管理器、Shizuku 能力边界，提炼高价值方向，不照搬通用方案。
4. **实现**：在现有骨架上改/补模块，复用既有规则层、Repository、扫描器与批量选择骨架。
5. **验证**：编译 0 错误 → 纯 JVM 单测 → 静态核对；设备回归按用户指示执行或显式标注「未验证」。
6. **发版归档**：递增 versionCode/versionName → 签名打包 → 多源投递 → 提交并推送 main。

## 二、需求演变（按会话阶段）

| 阶段 | 用户诉求 | AI 产出 |
|---|---|---|
| 静态建档 | 对旧版样本做只读身份识别与初步 triage | 身份/资产/smali 计数/壳网络签名判定台账（`docs/worknotes/`） |
| V1 重写 | 列出已装应用、查看详情、卸载、提取安装包 | Compose 单 Activity 工程骨架、列表/详情/卸载/提取/刷新 |
| V3 编排 | 以真实交付物为基线，重排存储、清理、更新、管控、隐私能力 | 存储统计、清理闭环、回收站、多源更新、Shizuku 桥接、隐私页 |
| 规则层抽取 | 决策逻辑可脱离 Android 测试，权限按能力分层 | 7 类纯规则对象 + 能力分层枚举/规则/仓库 + 规则单测 |
| 3.1.x 补全 | 补 OTA 链路、磁贴/部件、隐私评分、使用记录引导，收口工程 | 31002 → 31007 迭代；归档脚本与文档入 `scripts/`、`docs/worknotes/` |
| 文档凝结 | 把散落文档凝结为 README、开发记录、方向展望、AI 总结 | 本目录四份文档，提交推送远程仓库 |

## 三、证据与口径约定

- **结论分级标注**：事实（命令/文件实读）、推断（由代码模式推导）、缺口（未执行/未验证）；每条结论尽量附来源命令或文件路径。
- **验证边界如实写**：编译与单测覆盖的路径不等于设备实测；缺真机/Shizuku/Root 环境的操作（静默卸载、批量停用、静默安装、组件级管控）一律标 ⏸「未验证」，不写成已通过。
- **不虚构产物**：哈希、版本号、HTTP 状态、提交号、偏移均以真实命令输出为准；未执行的步骤写「未执行」并给出可复现命令。
- **阶段不混淆**：早期静态建档的 smali 定位对应旧样本，不写进现行 Kotlin 源码结构；现行源码以 `app/src/main/java/com/yunlu/kongjian/` 为准。

## 四、AI 落地过的典型工作

- **规则层**：更新渠道/灰度/回滚（`UpdateRules`）、体检评分（`HealthRules`）、急救淘汰（`RescueRules`）、追踪器匹配（`TrackerRules`）、崩溃分类（`CrashRules`）、清理规则（`CleanRules`）、隐私评分（`PrivacyScoreRules`）、能力分层（`CapabilityRules`）。
- **数据与扫描**：`AppRepository`（PackageManager 封装、广播监听、使用记录探测）、`JunkScanner`、`StorageGuard`、`ArchiveManager`、`ApkExtractor`、`ApkFileInspector`、`Updater`、`ShizukuBridge`。
- **界面模块**：列表、详情、清理、存储、使用周报、隐私、加速、分类、反馈、我的、设置、部件、磁贴、更新弹窗。
- **工程化**：外部签名配置、ASCII junction 单测旁路、投递/测试/索引脚本入库、Pages 清单与官网页面。

## 五、固化旁路与环境事实（接续会话直接复用）

- **单测必须走 ASCII junction**：工程目录含非 ASCII 字符，TestWorker fork JVM 时中文路径 classpath 解析失败，测试类报 `ClassNotFoundException`（`.class` 已正常输出，非代码缺陷）。旁路：junction `E:\new-address\yl_ascii` → `src_ascii`，从 junction 跑 `:app:testReleaseUnitTest`，脚本 `scripts/run_tests_ascii.ps1`（缺 junction 自动重建）。
- **打包在原目录**：`assembleRelease` 必须在 `src_ascii` 原目录执行；签名相对路径在 junction（少一层）会越到盘符根导致 keystore 未找到。
- **工具链**：JDK 17 `E:\tool\java`；Gradle 8.9 `E:\tool\gradle-8.9\bin\gradle.bat`；Android SDK 35；本机无 `gradlew`。
- **签名不入库**：`keystore.properties` 未跟踪，密钥文件在仓库外；缺配置时 release 回退 debug 签名保证可编译。
- **推送凭据**：SSH 22 被拒、443 publickey 未授权；走内嵌 PAT 的 HTTPS 一次性 URL 推送 `HEAD:main`；令牌与用户名取自本地凭据环境文件。
- **Release 资产延迟**：GitHub 资产刚建好下载 404，等 45–60 秒复验。
- **本机网络**：直连 github.com 易 SSL 证书校验错、直连部分站点长挂；哈希复核优先 PowerShell `Get-FileHash`，不依赖本机 Python 直连。
- **模拟器网关**：MuMu 实例缺默认网关时域名解析失败，补 `ip route add default via 10.0.2.2 dev wlan0`，重启实例即复现；属环境问题，不当应用缺陷。

## 六、典型踩坑与处置

| 现象 | 根因 | 处置 |
|---|---|---|
| 编译报 `Unresolved reference`，定义明明存在 | Gradle daemon 增量缓存误判 | `gradle --stop` 后重编；先停 daemon 再查代码 |
| 推送报 Everything up-to-date，但 `.github/` 丢失 | `cp -rf src/* .` 不含隐藏目录 | 显式补拷 `.github`，`.git` 加入打包排除 |
| 撤销使用记录权限后数字仍非零 | Android 15 返回少量残缺值 | 按权限授予状态判定，不可读即估算口径并归零缓存 |
| 单测扫描不到类/报 ClassNotFoundException | 中文路径 classpath 解析失败 | ASCII junction 旁路（见上） |
| Release 链接 404 | 资产传播延迟 | 延时复验，不判发布失败 |
| 切源拼出 404 apk 路径 | Pages/raw 源无对应目录 | 命中源为 Pages/raw 时 APK 改走 Release 资产 |

## 七、当前断点与接续入口

- **最新版本**：3.1.0.007（versionCode 31007）；本地 HEAD 与远端 main 一致。
- **未闭环**：见 `docs/DEVELOPMENT_LOG.md` 第五节遗留债与缺设备证据回归项；后续方向见 `docs/ROADMAP.md`。
- **接续先核对**：当前执行环境 → 工程目录 `E:\new-address\9-云麓空间\src_ascii` → `git log` 最新提交 → 版本号与未提交改动，再按需求进入对应模块。
