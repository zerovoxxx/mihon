# 代码层无损优化：降低安全扫描启发式风险分

> **文档信息**
>
> | 字段 | 值 |
> |---|---|
> | 文档类型 | SPEC |
> | 需求 ID | 261211-wsv |
> | 文档状态 | 开发中 |
> | 发布版本 | 未定 |
> | 创建日期 | 2026-12-11 |
> | 最后更新 | 2026-12-12 |
> | 作者 | zerovoxxx |
> | 关联文档 | 无 |
> | 一句话目标 | 在不影响 Mihon v0.21.3 原有阅读、WebView、备份、日志导出与图源插件功能的前提下，消除四类高危静态/启发式代码特征，降低小米/腾讯安全引擎误报风险。 |

## 目标与非目标

### 目标

基于官方正式发布版本 `v0.21.3`（commit `feadad5e1`）源码，在不破坏现有核心功能的前提下，完成四类代码层无损重构，消除常见静态反病毒引擎（如小米安全中心接入的腾讯 TAV `a.gray.GenericAgent`）的高权重启发式命中特征：

1. **移除 `Application.getPackageName()` 包名伪装**：消除“劫持 `getPackageName()` + 调用栈回溯 + 伪装系统包名”的反检测特征；WebView 的 `X-Requested-With` 请求头恢复为系统默认行为，**会发送应用真实包名**（见决策 D4）。
2. **移除 `Runtime.getRuntime().exec("logcat ...")` 子进程调用**：改用进程内环形缓冲 `LogcatLogger` 收集日志并导出，消除项目内唯一一处外部命令执行调用。
3. **收敛 `AndroidManifest.xml` 与 `network_security_config.xml` 过宽或过时的安全声明**：给旧存储权限限定 `maxSdkVersion`，移除无法获取的系统保护权限声明，恢复 WebView 默认安全浏览，将用户自签 CA 信任收窄至调试构建。
4. **清理或解耦私有系统 API 反射**：移除 `DeviceUtil` 对 `android.os.SystemProperties` 与 `android.miui.AppOpsUtils` 的隐藏 API 反射；通过编译期构建开关或独立变体解耦 Shizuku / Sui 的隐藏 `IPackageManager` 反射安装路径，使安全发行版在保留系统安装器与私有目录插件安装的前提下不打包隐藏提权反射代码。

### 非目标

- **不改变扩展插件核心架构**：不移除基于 `DelegateLastClassLoaderCompat` 的外部扩展动态加载能力，也不在无生态配套的前提下放弃共享扩展安装所需的 `QUERY_ALL_PACKAGES` / `REQUEST_INSTALL_PACKAGES` 权限。
- **不引入第三方加固、加壳或激进混淆**：反病毒引擎对未知壳体与异常混淆更敏感，继续保持标准 R8 构建。
- **不承诺仅靠代码改动 100% 跳过小米澎湃 OS 侧载风控**：小米「开发者未验证（ADV）」提示及云端信誉白名单需在代码减噪之外，配合固定 Release 签名、腾讯安全误报申诉及小米开放平台认证共同解决。
- **不改动无关业务模块与 `gradle/` 目录结构**（除非对应设计决策获确认需新增可选构建开关）。

### 关键假设

- 目标设备均满足当前工程基线：`minSdk = 26`、`targetSdk = 36`、系统 WebView 版本 ≥ `MINIMUM_WEBVIEW_VERSION`（118）。
- 正式发行包默认不依赖用户在生产环境中通过用户级 CA 证书抓包（调试版仍保留 `<debug-overrides>` 支持）。
- 内存环形日志缓冲区覆盖应用自身通过 `logcat {}` 输出的所有诊断日志及未捕获异常栈；不再采集应用进程外的系统原生 `logcat` 输出属于可接受权衡。

## 变更范围

| 模块 / 文件 | 操作 | 职责与变更说明 |
|---|---|---|
| `app/src/main/java/eu/kanade/tachiyomi/App.kt` | 修改 | 删除 `override fun getPackageName()` 包名伪装逻辑；在 `LogcatLogger` 初始化处注册内存环形缓冲 Logger。 |
| `core/common/src/main/kotlin/eu/kanade/tachiyomi/util/system/WebViewUtil.kt` | 修改 | 删除 `spoofedPackageName(context)` 及其关联常量；`WebView.setDefaultSettings()` 不做 `X-Requested-With` 相关处理（决策 D4）。 |
| `app/src/main/java/eu/kanade/tachiyomi/util/InMemoryLogcatLogger.kt` | 新增 | 实现线程安全的固定容量内存环形缓冲 `LogcatLogger`，按优先级过滤并格式化时间戳、级别、Tag、消息，支持按需快照导出。 |
| `app/src/main/java/eu/kanade/tachiyomi/util/CrashLogUtil.kt` | 修改 | 移除 `Runtime.getRuntime().exec("logcat ...")`，改为从 `InMemoryLogcatLogger` 写入日志快照至 `mihon_crash_logs.txt` 并沿用原有分享流程。 |
| `app/src/main/AndroidManifest.xml` | 修改 | 为 `WRITE_EXTERNAL_STORAGE` 添加 `android:maxSdkVersion="29"`；移除 `READ_APP_SPECIFIC_LOCALES`；移除 `android.webkit.WebView.EnableSafeBrowsing = false` 元数据。 |
| `app/src/main/java/eu/kanade/presentation/more/settings/screen/appearance/AppLanguageScreen.kt` | 修改 | 为 `AppCompatDelegate.getApplicationLocales()` 增加 `SecurityException` 兜底捕获，安全替代已移除的 `READ_APP_SPECIFIC_LOCALES` 声明。 |
| `app/src/main/res/xml/network_security_config.xml` | 修改 | 将 `<certificates src="user" />` 从 `<base-config>` 迁移至 `<debug-overrides>`；`<base-config>` 仅信任 `<certificates src="system" />`（保留 `cleartextTrafficPermitted="true"` 以兼容 HTTP 图源）。 |
| `core/common/src/main/kotlin/eu/kanade/tachiyomi/util/system/DeviceUtil.kt` | 修改 | 移除对 `android.os.SystemProperties` 与 `android.miui.AppOpsUtils` 的私有 API 反射；`isMiui` 与 `miuiMajorVersion` 改为仅依赖公开 `android.os.Build` 字段；移除或替换为公开行为检测。 |
| `app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsDataScreen.kt` | 修改 | 调整备份/恢复前对 `DeviceUtil.isMiuiOptimizationDisabled()` 的依赖：改为捕获 SAF 选择器拉起失败（`ActivityNotFoundException`）时弹出提示。 |
| `app/src/main/java/eu/kanade/presentation/more/settings/screen/data/CreateBackupScreen.kt` | 修改 | 同上，取消对私有反射检测的强依赖，保留 MIUI 异常时的用户提示。 |
| `app/src/main/java/eu/kanade/presentation/more/settings/screen/data/RestoreBackupScreen.kt` | 修改 | 同上，取消对私有反射检测的强依赖，保留 MIUI 异常时的用户提示。 |
| `app/src/main/java/mihon/app/shizuku/ShellInterface.kt` 等 Shizuku 链路文件 | 移动 / 条件编译 | 按决策 D1 方案 A：`ShellInterface.kt`、`ShizukuInstaller.kt`、`IShellInterface.aidl` 移至 `app/src/shizuku/`，`ShizukuProvider` 声明移至 `app/src/shizuku/AndroidManifest.xml`；新增 `app/src/shizuku/.../ShizukuSupport.kt`（含 `Sui.isSui()` 检测）与 `app/src/shizukuNoop/.../ShizukuSupport.kt`（no-op）。 |
| `gradle/build-logic/src/main/kotlin/mihon/gradle/BuildConfig.kt` | 修改 | 新增 `includeShizuku`（`-Pinclude-shizuku`，默认 `false`）。 |
| `app/build.gradle.kts` | 修改 | 按 `Config.includeShizuku` 切换 `shizuku` / `shizukuNoop` 源码集、AIDL、`libs.bundles.shizuku` 依赖及 Shizuku Manifest（`variant.sources.manifests.addStaticManifestFile`）。 |
| `app/src/main/java/eu/kanade/tachiyomi/util/system/ContextExtensions.kt`、`app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionInstallService.kt`、`app/src/main/java/eu/kanade/domain/base/ExtensionInstallerPreference.kt` | 修改 | 统一经 `ShizukuSupport` 访问 Shizuku；未包含 Shizuku 时安装器列表隐藏 `SHIZUKU`，历史偏好自动回退默认安装器。 |
| `app/src/main/java/eu/kanade/tachiyomi/crash/GlobalExceptionHandler.kt` | 修改 | 未捕获异常时调用 `CrashLogUtil.saveCrashedProcessLogs()` 将崩溃进程的内存日志快照写入 `cacheDir/mihon_crashed_process_logs.txt`，供运行在独立 `:error_handler` 进程的崩溃页导出。 |
| `app/src/test/java/eu/kanade/tachiyomi/util/InMemoryLogcatLoggerTest.kt` | 新增 | 单元测试覆盖环形缓冲区容量上限、并发写入安全性、优先级过滤及导出格式。 |
| `core/common/src/test/kotlin/eu/kanade/tachiyomi/util/system/DeviceUtilTest.kt` | 新增 | 单元测试覆盖公开字段判定逻辑及版本号解析边界。 |

> 用户可见能力与对应实现位置：
> - **应用内 WebView 浏览与 Cloudflare 验证**：`WebViewUtil.setDefaultSettings()` 覆盖 `WebViewScreenContent.kt`、`WebViewInterceptor.kt` 与 `SettingsAdvancedScreen.kt` 全部 WebView 入口。
> - **崩溃日志导出**：「更多 → 设置 → 高级 → 导出崩溃日志」（`SettingsAdvancedScreen.kt`）与崩溃页「分享崩溃日志」（`CrashScreen.kt`），均经由 `CrashLogUtil.dumpLogs()`。
> - **应用语言切换**：「更多 → 设置 → 外观 → 应用语言」（`AppLanguageScreen.kt`）。
> - **备份与恢复文件选择**：`SettingsDataScreen.kt`、`CreateBackupScreen.kt`、`RestoreBackupScreen.kt`。
> - **扩展安装方式选择**：「更多 → 设置 → 高级 → 扩展安装程序」（`SettingsAdvancedScreen.kt`、`ExtensionInstallerPreference.kt`）。

## 实现说明

### 1. WebView `X-Requested-With` 治理（消除 `getPackageName()` 劫持）

- **问题根因**：当前 `App.kt` 重写 `Application.getPackageName()` 并在每次调用时抓取 `Thread.currentThread().stackTrace`，命中 `org.chromium.base.buildinfo` / `apkinfo` 时返回 `WebViewUtil.spoofedPackageName()` 伪造的包名（`com.android.chrome` / `com.android.settings` / 随机已安装包）。该模式与恶意软件反分析、伪造调用身份高度重合，且存在遍历调用栈的运行时开销。
- **目标实现**：
  - 删除 `App.kt` 中的 `override fun getPackageName()`。
  - 删除 `WebViewUtil.kt` 中的 `spoofedPackageName()` 及仅供其使用的 `CHROME_PACKAGE`、`YOUTUBE_FOR_TV_PACKAGE`、`SYSTEM_SETTINGS_PACKAGE` 常量。
  - **不再**尝试移除或替换 `X-Requested-With`：上游已取消移除该请求头的计划，`androidx.webkit` 中 `WebSettingsCompat.setRequestedWithHeaderOriginAllowList` / `WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` 已被标记废弃并限制使用（`RestrictedApi`），调用基本无效，因此不引入该调用（决策 D4）。
  - **已知行为变化**：WebView 发起的请求会携带 `X-Requested-With: <应用真实包名>`（如 `app.mihon`、`app.mihon.foss`），而非此前伪装的 `com.android.chrome` 等包名。依赖该请求头识别并拦截 App 内 WebView 的站点可能表现不同。

### 2. 日志采集与导出无子进程化（消除 `Runtime.exec`）

- **问题根因**：`CrashLogUtil.dumpLogs()` 通过 `Runtime.getRuntime().exec("logcat *:$logPriority -d -v year -v zone -f ${file.absolutePath}")` 拉起外部 shell 进程读取日志，属于安全扫描重点标记的高危 API。
- **目标实现**：
  - 新增 `InMemoryLogcatLogger(minPriorityProvider: () -> LogPriority, maxEntries: Int = 2000)` 实现 `logcat.LogcatLogger` 接口，内部使用 `ArrayDeque<String>` + 锁（或并发队列）维护固定条数环形缓冲，单条格式与原 `logcat` 文本风格保持可读一致（ISO 时间戳 + 级别 + Tag + 内容），避免内存无界增长。
  - 在 `App.onCreate()` 安装 `LogcatLogger` 时同时挂载 `AndroidLogcatLogger` 与 `InMemoryLogcatLogger`（两者均遵循 `networkPreferences.verboseLogging` 优先级及 `NetworkHelper` 既有的敏感 Header 脱敏配置）。
  - `CrashLogUtil.dumpLogs(exception)` 直接将 `getDebugInfo()`、`getExtensionsInfo()`、`exception?.stackTraceToString()` 与 `inMemoryLogcatLogger.snapshot()` 写入缓存文件 `mihon_crash_logs.txt` 后触发分享 Intent，不再调用 `Runtime.getRuntime().exec`。

### 3. Manifest 权限与网络安全配置收敛

- **`WRITE_EXTERNAL_STORAGE`**：在 `app/src/main/AndroidManifest.xml` 中增加 `android:maxSdkVersion="29"`。API 26–29 维持既有读写能力；API 30+ 仅使用 SAF / `MediaStore`，消除高版本系统上多余的外部存储权限声明。
- **`READ_APP_SPECIFIC_LOCALES`**：从 `app/src/main/AndroidManifest.xml` 移除；在 `AppLanguageScreen.kt` 读取 `AppCompatDelegate.getApplicationLocales()` 时增加 `runCatching { ... }.getOrElse { LocaleListCompat.getEmptyLocaleList() }` 防止极少数异常 ROM 抛出 `SecurityException` 导致崩溃。
- **`WebView.EnableSafeBrowsing`**：从 `app/src/main/AndroidManifest.xml` 移除 `<meta-data android:name="android.webkit.WebView.EnableSafeBrowsing" android:value="false" />`，恢复 Android WebView 默认安全浏览保护；保留 `WebView.MetricsOptOut = true`（隐私友好且非风险特征）。
- **`network_security_config.xml`**：
  ```xml
  <?xml version="1.0" encoding="utf-8"?>
  <network-security-config xmlns:tools="http://schemas.android.com/tools">
      <!-- Need to allow cleartext traffic for some legacy sources -->
      <base-config
          cleartextTrafficPermitted="true"
          tools:ignore="InsecureBaseConfiguration">
          <trust-anchors>
              <certificates src="system" />
          </trust-anchors>
      </base-config>
      <debug-overrides>
          <trust-anchors>
              <certificates src="user" />
          </trust-anchors>
      </debug-overrides>
  </network-security-config>
  ```

### 4. 私有系统 API 反射清理与 Shizuku 解耦

- **`DeviceUtil.kt` 去除反射**：
  - 删除 `getSystemProperty()`（反射 `android.os.SystemProperties`）与 `isMiuiOptimizationDisabled()`（反射 `android.miui.AppOpsUtils.isXOptMode()`）。
  - `isMiui` 改为基于公开 API 判定：检查 `Build.MANUFACTURER` / `Build.BRAND`（`xiaomi` / `redmi` / `poco`，忽略大小写）且 `Build.VERSION.INCREMENTAL` 匹配 MIUI/HyperOS 版本前缀（如 `V` 或 `OS` 开头，或保留简洁的厂商 + 版本特征并配单元测试）。
  - `miuiMajorVersion` 继续解析公开字段 `Build.VERSION.INCREMENTAL`，同时兼容 HyperOS（如 `OS1.x` / `OS2.x`）与 MIUI（如 `V14.x`）。
  - 在 `SettingsDataScreen.kt`、`CreateBackupScreen.kt`、`RestoreBackupScreen.kt` 中，不再在打开文件选择器前反射探测 MIUI 优化开关；改为在 `launch` 抛出 `ActivityNotFoundException` 时在 MIUI 设备上展示 `restore_miui_warning` / `create_backup_file_error` 提示，不阻断正常用户的备份与恢复操作。
- **Shizuku 反射安装器（`ShellInterface.kt` / `ShizukuInstaller.kt` / `Sui.isSui()`）解耦**：
  - `ShellInterface.kt` 反射调用 `android.content.pm.IPackageManager$Stub`、`createSession`、`openSession`、`android.os.FileBridge$FileBridgeOutputStream`、`android.os.SystemProperties` 及隐藏标志 `REPLACE_EXISTING_INSTALL_FLAG`，`ContextExtensions.kt` 调用 `rikka.sui.Sui.isSui()`，`AndroidManifest.xml` 导出 `rikka.shizuku.ShizukuProvider`。
  - 通过构建开关隔离（推荐方案 A）或在本定制分支移除（方案 B），使安全发行版完全不包含上述隐藏提权反射代码、AIDL 及 `ShizukuProvider`；用户仍可正常使用「私有目录安装（Private）」「系统安装器（PackageInstaller）」与「传统安装器（Legacy）」。已有偏好若保存了 `SHIZUKU`，由 `ExtensionInstallerPreference` 自动回退到当前设备默认安装器，保证升级后配置无损兼容。

## 外部参照与设计取舍

- **外部参照**：
  - AndroidX WebKit 官方文档：`WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` 与 `WebSettingsCompat.setRequestedWithHeaderOriginAllowList` 曾是控制该请求头的官方途径，现已随上游取消移除 `X-Requested-With` 而被废弃，故不采用（决策 D4）。
  - Android 官方 Network Security Configuration 与 Scoped Storage 指南：`maxSdkVersion="29"` 约束旧存储权限、用户 CA 证书仅放 `<debug-overrides>`。
  - Android Hidden API Restrictions 规范：避免反射调用 `SystemProperties`、`IPackageManager$Stub`、`AppOpsUtils` 等非 SDK 接口。
- **可借鉴点**：使用平台官方 API 达成相同业务目标，既能兼容未来 Android 版本对非 SDK 接口的封禁，又能降低杀毒引擎基于反射特征与权限组合的启发式打分。
- **不采用点**：
  - 不采用“动态字符串拼接 / 加密反射类名”来规避静态扫描——此类对抗写法会显著提高恶意行为评分，且违背代码透明与可维护原则。
  - 不强行关闭 `cleartextTrafficPermitted="true"`——部分老旧第三方图源仍仅提供 HTTP 访问，直接关闭会破坏既有阅读功能。

### 决策记录

以下为「难以回退或取舍明显」的决策清单，需在进入 `ak-dev` 实施前确认：

| 决策 | 方案与推荐 | 结论 | 确认方式 |
|---|---|---|---|
| D1：Shizuku 隐藏 API 反射安装器的处理方式 | **方案 A（长期最优，推荐）**：在 `app/build.gradle.kts` 增加构建开关（如 `-Pinclude-shizuku=false`）并通过源码集隔离 Shizuku 实现与 `no-op` 占位，安全发行包默认关闭（完全不含 `ShellInterface`、`ShizukuProvider`、`rikka.shizuku`/`Sui` 依赖），需 Shizuku 时可按需编出完整包；**方案 B（最小可行）**：在 `feat_custom_safe` 分支直接移除 Shizuku 依赖与 `ShellInterface` 代码，仅保留 Private / PackageInstaller / Legacy 三种安装器（实现简单、无多变体维护成本，但本分支不再支持 Shizuku 免确认共享安装）。推荐 A。 | 方案 A（`-Pinclude-shizuku` 默认关闭，显式传 `-Pinclude-shizuku` / `=true` 编出完整包） | 已确认（2026-12-12 用户要求按本 SPEC 开发落地，采纳推荐方案） |
| D2：`network_security_config.xml` 明文 HTTP 策略 | **方案 A（推荐）**：仅移除 `<base-config>` 中的 `<certificates src="user" />`（移至 `<debug-overrides>`），保留 `cleartextTrafficPermitted="true"` 以 100% 兼容仍使用 HTTP 的旧图源；**方案 B**：同时将 `cleartextTrafficPermitted` 改为 `false`，彻底消除明文流量告警，但会导致纯 HTTP 图源失效。推荐 A。 | 方案 A | 已确认（同 D1） |
| D3：`InMemoryLogcatLogger` 是否仅替代应用内日志 | **方案 A（推荐）**：用 `InMemoryLogcatLogger`（上限 2000 条）完全替代 `Runtime.exec("logcat ...")`，日志覆盖 Mihon 全部 `logcat {}` 输出与崩溃栈，零子进程调用；**方案 B**：保留 `Runtime.exec` 仅在 Debug 构建启用，Release 构建改用内存缓冲。推荐 A（简单一致，且消除源码中的 `Runtime.exec` 特征）。 | 方案 A | 已确认（同 D1） |
| D4：`X-Requested-With` 请求头处理 | **方案 A（采纳）**：接受现状，删除基于已废弃 `setRequestedWithHeaderOriginAllowList` 的无效调用及 `RestrictedApi` / `DEPRECATION` 抑制，WebView 发送应用真实包名；**方案 B**：通过 `loadUrl(url, headers)` 覆盖主框架请求的该请求头，子资源请求仍携带真实包名，效果需真机验证。 | 方案 A（WebView 会发送真实包名） | 已确认（2026-12-12 用户 Review 后决定） |

### 实施偏差与补充（2026-12-12，`ak-dev`）

- **`X-Requested-With` 官方 API 已被上游废弃（已按 D4 处理）**：`androidx.webkit` 1.18.0 中 `WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST` 与 `WebSettingsCompat.setRequestedWithHeaderOriginAllowList` 已标记 `@Deprecated` + `@RestrictTo(LIBRARY_GROUP)`（上游取消了移除该请求头的计划），调用基本无效。初版实现以 `@SuppressLint("RestrictedApi")` / `@Suppress("DEPRECATION")` 保留该调用，Review 确认其无实际效果后已删除；**WebView 会发送应用真实包名**（如 `app.mihon`、`app.mihon.foss`），验收标准 1 已相应调整。
- **崩溃页日志跨进程**：`CrashActivity` 运行于独立 `:error_handler` 进程，其内存缓冲不含崩溃进程日志；为满足验收标准 2，`GlobalExceptionHandler` 在崩溃时将快照落盘至私有 `cacheDir`，`dumpLogs(exception)` 以 `Logs before crash:` 段写入导出文件。
- **异常文本**：`dumpLogs` 沿用原 `"$exception"` 写法（崩溃页传入的 Throwable 由反序列化得到，其 message 已是完整原始栈），未改为 `stackTraceToString()`，避免混入反序列化栈帧。
- **内存上限**：`InMemoryLogcatLogger` 在 2000 条上限外增加 100 万字符总量预算与单条 16000 字符截断，防止超长消息导致内存膨胀。
- **备份提示**：`CreateBackupScreen` 的常驻 MIUI 横幅改为文件选择器 `ActivityNotFoundException` 时在 MIUI 上提示 `restore_miui_warning`（非 MIUI 仍为 `file_picker_error`）；`RestoreBackupScreen` 仅在 MIUI 且读取备份失败（`InvalidRestore`）时显示横幅；`SettingsDataScreen` 恢复入口同创建入口。
- **`miuiMajorVersion`**：HyperOS 设备现返回 HyperOS 主版本号（如 `2`），此前为 `null`；「调试信息」页仍以 “MIUI version” 标签展示。
- **第三方库残留**：FOSS 产物 dex 中仍有 `android.os.SystemProperties` 字符串，来自 Jetpack Compose UI（`getIsShowingLayoutBounds`）等依赖库，不属于本 SPEC 代码范围。

## 验收标准

1. **WebView 请求头与浏览无回归**
   - 静态特征：`App.kt` 中不再存在 `override fun getPackageName()`，`WebViewUtil.kt` 中不再存在 `spoofedPackageName`。
   - 呈现层与功能验收：在「浏览 → 任意在线图源 → 打开 WebView」以及触发 Cloudflare 校验时，页面可正常加载并完成 Cookie 回写；已知并接受 WebView 请求携带 `X-Requested-With: <应用真实包名>`（决策 D4），不再要求移除该请求头。
2. **崩溃日志导出无子进程调用**
   - 静态特征：仓库 `app/` 与 `core/` 主源码中 `Runtime.getRuntime().exec` 零命中。
   - 呈现层与功能验收：在「更多 → 设置 → 高级 → 导出崩溃日志」点击触发导出（以及在 `CrashScreen` 点击分享日志），弹出系统分享面板，生成的 `mihon_crash_logs.txt` 包含设备调试信息、扩展状态和近期应用内 `logcat` 记录，且敏感 Header（`Authorization` / `Auth`）在开启脱敏时保持脱敏。
3. **Manifest 权限与网络安全配置收敛**
   - 合并后的 Release Manifest 中：`WRITE_EXTERNAL_STORAGE` 带 `android:maxSdkVersion="29"`；不包含 `READ_APP_SPECIFIC_LOCALES`；不包含 `android.webkit.WebView.EnableSafeBrowsing = false`。
   - 合并后的 Release `network_security_config.xml` 中 `<base-config>` 不含 `<certificates src="user" />`，Debug 构建仍允许用户 CA。
   - 呈现层与功能验收：在「更多 → 设置 → 外观 → 应用语言」切换语言正常生效且不崩溃；在 Android 10 及以下与 Android 11+ 设备上保存图片与读写下载目录正常。
4. **私有系统 API 反射清理与安装器兼容**
   - 静态特征：`DeviceUtil.kt` 中 `android.os.SystemProperties` 与 `android.miui.AppOpsUtils` 零命中；当按决策 D1 构建安全包时，产物中不包含 `ShellInterface`、`rikka.shizuku.ShizukuProvider` 及 `rikka.sui.Sui`。
   - 呈现层与功能验收：在「更多 → 设置 → 数据和存储」执行创建/恢复备份，SAF 文件选择器正常工作；在「更多 → 设置 → 高级 → 扩展安装程序」中可正常选择并使用「私有」「系统安装程序」「传统安装程序」完成插件安装/更新/卸载，历史曾选 `SHIZUKU` 的配置升级后自动平滑回退不崩溃。
5. **工程质量门全通过**
   - 代码格式检查、单元测试、SQLDelight 迁移校验与 Release/FOSS APK 构建全部通过，无新增 lint error 或回归失败。

## 验证计划

### 自动化命令

| 阶段 | 命令 | 预期信号 |
|---|---|---|
| 文档规范校验 | `bash .claude/skills/ak-spec/scripts/spec-lint.sh docs/astack/version/261211-wsv_LosslessSecurityHeuristicOptimization_SPEC.md` | 退出码 `0`，输出 `Spec Lint PASS` 且 `warnings: 0` |
| 静态特征零命中检查 | `git grep -n -E "override fun getPackageName|spoofedPackageName|Runtime\.getRuntime\(\)\.exec|android\.miui\.AppOpsUtils|android\.os\.SystemProperties|READ_APP_SPECIFIC_LOCALES|EnableSafeBrowsing" -- app/src/main core/` | 退出码 `1`（零命中） |
| 代码格式检查 | `./gradlew spotlessCheck`（需 JDK 21） | 退出码 `0`，`BUILD SUCCESSFUL` |
| 单元测试 | `./gradlew testDebugUnitTest`（需 JDK 21） | 退出码 `0`，含 `InMemoryLogcatLoggerTest`、`DeviceUtilTest` 全部通过 |
| 数据库迁移校验 | `./gradlew verifySqlDelightMigration`（需 JDK 21） | 退出码 `0`，`BUILD SUCCESSFUL` |
| 模块 Lint 检查 | `./gradlew :app:lintDebug :core:common:lintDebug`（注：`v0.21.3` 基线中 `:presentation-core:lintDebug` 存在上游既有 `MissingDefaultResource` 错误，非本次改动引入） | 退出码 `0`，本次改动模块无新增 lint error |
| 安全发行包构建 | `./gradlew assembleFoss -Pdist=foss`（如决策 D1 选方案 A，追加 `-Pinclude-shizuku=false`） | 退出码 `0`，生成可安装 APK，且 `aapt2 dump badging` / `apkanalyzer` 确认 Manifest 与类清单符合验收标准 3、4 |
| 文档尾随空白检查 | `git diff --check` | 退出码 `0`，无空白或冲突标记错误 |

### 真机 / 模拟器验收（按 `AGENTS.md` 行为与 UI 验证要求）

在真机（优先小米 HyperOS / MIUI 机型）安装构建产物并手工核验：
1. 打开内置 WebView 访问需要过 Cloudflare 的图源页，确认能正常加载。
2. 点击「导出崩溃日志」，打开分享出的 `mihon_crash_logs.txt` 确认包含近期运行日志。
3. 在「外观 → 应用语言」切换语言，确认 UI 立即切换且无崩溃。
4. 在「数据和存储」创建与恢复一次备份。
5. 在「高级 → 扩展安装程序」切换并安装一个图源扩展，确认安装与加载正常。
6. 将 Release/FOSS 正式签名包上传 VirusTotal 并于小米设备实测安装拦截变化，记录前后对比结果。

### 独立 Code Review 要求

**需要独立 Review（使用 `ak-code-review`）**。理由：本方案命中 `ak-spec` 独立评审条件中的「跨模块改动（`app` + `core/common`）」及「涉及权限、网络安全配置与包安装等高风险逻辑」。在 `ak-dev` 实现并通过全部质量门后、`ak-ship` 提交推送前，须由未参与实现的独立子 Agent 完成代码审查并将结论写入下方 `验证记录`。

## 验证记录

| 日期 | 命令 | 结果 | 备注 |
|---|---|---|---|
| 待执行 | 待执行 | 待执行 | SPEC 起草阶段，待决策确认并进入 `ak-dev` 实施后追加 |
| 2026-12-12 | `git grep -n -E "override fun getPackageName\|spoofedPackageName\|Runtime\.getRuntime\(\)\.exec\|android\.miui\.AppOpsUtils\|android\.os\.SystemProperties\|READ_APP_SPECIFIC_LOCALES\|EnableSafeBrowsing" -- app/src/main core/` | PASS | 退出码 1，零命中 |
| 2026-12-12 | `./gradlew spotlessCheck`（JDK 21） | PASS | 首轮发现 2 处格式问题已修复后重跑通过；末轮与 lint 同次执行覆盖最终文件 |
| 2026-12-12 | `./gradlew testDebugUnitTest`（JDK 21） | PASS | 67 个用例 0 失败：`InMemoryLogcatLoggerTest` 9、`DeviceUtilTest` 28、既有 `BackupStreamTest`/`DownloadProviderTest`/`MigratorTest`；默认无 Shizuku 变体编译通过 |
| 2026-12-12 | `./gradlew :app:compileDebugKotlin :app:processDebugMainManifest -Pinclude-shizuku` | PASS | 含 Shizuku 变体编译通过，合并 Manifest 含 `rikka.shizuku.ShizukuProvider` |
| 2026-12-12 | `./gradlew verifySqlDelightMigration assembleFoss -Pdist=foss -Pinclude-shizuku=false` | PASS | 生成 universal/arm64/armv7/x86/x86_64 FOSS APK |
| 2026-12-12 | `aapt2 dump xmltree --file AndroidManifest.xml app-universal-foss.apk` + dex `strings` 扫描 | PASS | `WRITE_EXTERNAL_STORAGE` 带 `maxSdkVersion=29`；无 `READ_APP_SPECIFIC_LOCALES` / `EnableSafeBrowsing` / `shizuku` / `rikka`；dex 无 `ShellInterface`、`rikka/shizuku`、`rikka/sui`、`IPackageManager`、`FileBridge`、`android.miui.AppOpsUtils`、`logcat *:`；`android.os.SystemProperties` 仅来自第三方库 |
| 2026-12-12 | `./gradlew :app:lintDebug :core:common:lintDebug spotlessCheck` | PASS | 首轮 `:core:common` 报 `RestrictedApi`（见实施偏差），处理后通过；`:app` 仅余 3 个既有 `NonObservableLocale`（`feature/upcoming` 日历组件，非本次改动） |
| 2026-12-12 | `git diff --check` | PASS | 退出码 0；新增未跟踪文件另行检查无尾随空白 |
| 2026-12-12 | 真机 / 模拟器验收、独立 Code Review | 未执行 | 需设备人工核验与 `ak-code-review` 独立阶段 |
| 2026-12-12 | `ak-code-review` 独立 Review | 发现 1 个 bug | `X-Requested-With` 处理调用已废弃且基本无效，已按 D4 删除并接受发送真实包名；恢复 Safe Browsing 对 `CloudflareInterceptor` 的影响待真机验证 |
| 2026-12-12 | `./gradlew :core:common:compileDebugKotlin :core:common:lintDebug spotlessCheck --offline`（JDK 21） | PASS | D4 修复后复验，`:core:common` 无 `RestrictedApi` 报错 |

## 变更日志

- 2026-12-11：基于 `v0.21.3`（`feadad5e1`）源码审计结果起草技术方案 SPEC，涵盖四类代码层无损优化范围、实现方案、决策取舍、验收标准与验证计划。
- 2026-12-12：`ak-dev` 按方案 A 完成四类改动并通过自动化质量门；补充变更范围（Shizuku 源码集、build-logic 开关、`GlobalExceptionHandler`）与「实施偏差与补充」；待真机验收与独立 Review。
- 2026-12-12：根据 Review 结论新增决策 D4，删除 `WebView.setDefaultSettings()` 中无效的 `setRequestedWithHeaderOriginAllowList` 调用及相关抑制，明确 WebView 会发送真实包名，并调整目标 1 与验收标准 1。
