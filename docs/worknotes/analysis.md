# 21 云麓空间（com.yunlu.kongjian · 1.0.0.001）

## 头部身份区

| 字段 | 实读值 | 证据 |
|---|---|---|
| 包名 | com.yunlu.kongjian | AndroidManifest.xml package 属性【事实】 |
| versionName / versionCode | 1.0.0.001 / 10001（0x2711） | BuildConfig.smali、badging【事实】 |
| app_name | 云麓空间（res/values/strings.xml） | 资源实读【事实】 |
| minSdk / targetSdk / compileSdk | 24 / 35 / 35 | badging、Manifest【事实】 |
| 入口 Activity | com.yunlu.kongjian.MainActivity（exported=true，Hilt_MainActivity 子类） | Manifest + MainActivity.smali【事实】 |
| Application | com.yunlu.kongjian.AppManagerApplication（Hilt 代理） | Manifest【事实】 |
| 体积 / SHA256 | 7,084,873 B / 3C703F54CEE2ED270F809AC937AAF8DC77EFBDE179A69AEE554C6EFB6C03E91A | Get-FileHash【事实】 |
| dex / APK 条目 | 2 个 dex，139 条目 | zipfile 实读【事实】 |
| ABI | arm64-v8a / armeabi-v7a / x86 / x86_64（仅 androidx 图形库） | badging + lib 清单【事实】 |
| 构建类型 | release，DEBUG=false | BuildConfig.smali【事实】 |
| 签名 | CN=msll, OU=msll, O=msll, C=CN；SHA-256 0d16f4a40dd0c65320124f5341ecae6084c50cc60e9811c96aa8ff532498a05d | apksigner verify --print-certs【事实】 |

## 一句话用途

一个完全离线的安卓「应用管理器」工具：枚举已装应用（用户应用/系统应用两个 Tab）、查看应用详情与权限授予状态、调起系统卸载、把目标应用的安装包（含 split 分片集）提取到下载目录或分享。无网络权限，隐私说明明示「不采集、不上传，所有操作均在本地完成」。【事实】

## 核心功能

1. 应用列表与筛选：AppRepository（data/AppRepository.smali）+ ModelsKt.applyFilter，支持按名称/安装时间/大小排序（SortMode）【事实】
2. 应用详情与权限：AppDetailScreenKt（feature/appdetail，94 个 smali）+ core/model/PermissionInfo，展示包名、版本、SDK 要求、安装来源、首装/更新时间、APK 大小与路径、权限危险等级与授予状态【事实】
3. 卸载链路：单条/批量卸载，逐项弹系统确认框（REQUEST_DELETE_PACKAGES），明确禁止卸载自身，系统应用仅提示【事实】
4. 安装包提取：ApkExtractor（data/ApkExtractor.smali）支持「仅主包」与「完整分片集」两种模式，写应用私有目录后可保存到「下载/云麓空间」或经 FileProvider 分享【事实】
5. 设置页：已提取安装包列表/清理、打开提取目录、权限说明、隐私说明、版本号【事实】

## 使用方法

安装后直接启动，首个界面即应用列表（Compose 单 Activity，EdgeToEdge）；点条目进详情页 →「提取安装包」选择模式 → 保存到下载或分享；长按进入多选批量卸载。整套流程无需登录、无付费、无联网。【事实，交互细节未装机实测】

## 技术栈

- **框架**：Kotlin + Jetpack Compose（Material3）+ Hilt/Dagger 注入 + kotlinx.coroutines；单 Activity + Navigation Compose。证据：smali_classes2 中 androidx 1455、kotlinx 1133、kotlin 1001、dagger 236 个 smali；MainActivity 继承 Hilt_MainActivity 并调用 ComposableSingletons【事实】
- **加固/保护**：无。无代理 Application、无壳 so、无 libjiagu/mobisec 痕迹；DIE 关键词「娜迦/阿里 Guard」命中经复核为误报（实际命中 res/values-uz 文案单词 "namunaga"）【事实】
- **Native .so**：仅 libandroidx.graphics.path.so 四架构（arm64 10096B / armv7 7252B / x86 9284B / x86_64 10760B），属 Compose 图形路径库，无业务逻辑【事实】
- **三方 SDK**：无统计/广告/推送/登录 SDK；META-INF 只有 androidx/kotlinx/hilt 版本文件【事实】

## 后端网络

- **scheme / 域名**：无。Manifest 未申请 INTERNET 权限；应用自身 324 个 smali 中无 http/https 常量（Grep 仅命中 Compose 内联字符串）：【事实】
- **网络安全配置**：未声明 network_security_config；allowBackup=true，extractNativeLibs=false【事实】
- **红线声明**：本报告不含任何对后端域名/IP 的主动探测或请求；该样本本身不存在服务端判定链路，C 级为空【事实】

## 关键发现

1. 这是纯本地工具，不存在授权/卡密/服务端校验，因此「破解授权」类需求在本样本上无对应对象；可改点全部落在展示层与本地链路【事实】
2. 导出目录硬编码在 ApkExtractor.smali:416 `const-string v1, "/云麓空间"`，配合 primary: 拼成 Download/云麓空间；缓存目录为 "apk_extract"（:259）【事实】
3. FileProvider authority 固定为 com.yunlu.kongjian.fileprovider（:377），分享走 SEND_MULTIPLE + application/vnd.android.package-archive【事实】
4. Manifest 仅 4 个应用权限：QUERY_ALL_PACKAGES、REQUEST_DELETE_PACKAGES、WRITE_EXTERNAL_STORAGE(maxSdk=28)、READ_EXTERNAL_STORAGE(隐含于 badging)，另有自定义 signature 级 DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION【事实】
5. 系统应用卸载在 UI 文案中标注「需 Shizuku/Root（V1.0 支持）」，实际 smali 未见 Shizuku 调用，属未实现能力（功能扩展点而非可改常量）【事实 + 推断】

## 分析深度

**静态扫描 + apktool smali 抽样复核（未全量 jadx）**

本轮已做：身份识别（badging/Manifest）、apktool 解包（smali 8806 个、res 完整、values 已解码）、字符串分组扫描（494 命中）、壳/UPX 判定、apksigner 证书提取、包内 zip 结构统计、应用自身 324 个 smali 的包结构梳理。

未执行：
- 全量 jadx 反编译（jadx 1.5.6 启动即卡在 Checking for updates，无输出，已放弃；不影响 smali 层结论）
- apktool 完整收尾（res 解码后进程被环境切换清理，apktool.yml 未生成；smali/Manifest/res values 均已完整落地）
- 任何 native 反汇编（无业务 so，不需要）
- 动态运行/装机/抓包/脱壳/patch
- 未对 APK 做任何修改；未访问任何域名
