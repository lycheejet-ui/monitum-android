# MONITUM — Android 个人任务与案件管理系统

> **Remember Every Commitment.**

MONITUM 是一款原生 Android 任务管理、日程提醒与法律案件流程管理应用，采用 **Jetpack Compose + Material Design 3（Sage & Ivory 鼠尾草暖白设计系统）** 构建，基于严格的 **四层任务结构（分组 → 清单 → 任务 → 子任务）**，并坚持 **离线优先（Offline-First）** 与 **端到端加密保护**。

## V1.1 核心特性

- **四层任务层级与全局快速新建**：`分组 (Group)` → `清单/案件 (List)` → `任务 (Task)` → `子任务 (Subtask)`。内置受保护系统「收集箱 › 待整理」，在工作区、我的一天、智能视图、全局搜索、分组页等任意界面均可一键新建任务，支持两级归属选择、记住上次目标、连续保存及跨清单移动。
- **对称双向拖拽排序**：长按拖拽手柄支持长/短卡片上下顺畅拖动换位，带边缘自动滚动、视觉隔离缩放与实时数据库事务持久化。
- **完整重复提醒引擎**：任务与步骤（子任务）均支持独立重复规则（每天 / 工作日 / 每周指定星期 / 每两周 / 每月月末自动对齐 / 每年闰日处理 / 自定义 N 天或 N 周，以及永不结束 / 截止日期 / 次数上限）。触发时在原记录上重复通知而不复制任务；与「稍后提醒 (Snooze)」完全独立；内置防离线积压通知泛滥及跨时区/夏令时本地壁钟时间保持。
- **Google Drive 客户端加密云端备份**：采用系统 Google 账号选择器与 Google Identity Services (`AuthorizationClient`)，仅申请最小 `drive.file` 权限（`My Drive/MONITUM Backups/`），零接触、零存储 Google 密码；上传前使用 **PBKDF2-HMAC-SHA256 (600,000 次) + AES-256-GCM** 加密，Android Keystore 本地安全缓存自动备份密码，支持 WorkManager 定期/按需备份、Wi-Fi 限制、保留份数策略（默认 10 份）及带前置安全快照的事务化恢复。
- **完整流转与防误删保护**：数据库层 `FOREIGN KEY RESTRICT` 禁止级联误删，支持整案跨分组原地迁移、归档/恢复、30 天回收站与撤销操作。
- **安全本地底座**：`SQLCipher 4.20.0` + `Android Keystore (AES-256-GCM)` 默认透明数据库加密，以及版本化（Schema v2）带 SHA-256 校验的本地 JSON 导出/导入。

## 技术规格

- **Application ID**：`com.monitum.app`
- **桌面应用显示名**：`Monitum`
- **版本**：`1.1.2` (`versionCode = 4`)
- **SDK**：`minSdk = 26` · `targetSdk = 35` · `compileSdk = 36`
- **技术栈**：Kotlin `2.3.0` · Jetpack Compose (Material Design 3) · Room `2.7.0` (Schema v3) · SQLCipher `4.20.0` · DataStore Preferences · WorkManager · Navigation Compose · Kotlinx Serialization · Google Identity Services (`play-services-auth:21.3.0`)

## 文档索引

- [docs/PRD.md](docs/PRD.md) — 产品需求规格说明书
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 系统架构与模块划分
- [docs/DATA_MODEL.md](docs/DATA_MODEL.md) — 四层实体关系图、SQL Schema 与迁移策略（v1 → v2 → v3）
- [docs/ROADMAP.md](docs/ROADMAP.md) — 里程碑路线图（V1.0.0 ~ V1.1.2）
- [docs/DECISIONS.md](docs/DECISIONS.md) — 关键工程决策记录（ADR-001 ~ ADR-017）

## V1.1.2 关键修复与 UI 精炼

- **Google Drive OAuth 授权链路修复**：主「连接并授权」入口直连 Google Identity Services `AuthorizationClient`（Path A `hasResolution()==false` 即刻取证 + Path B `Channel` 单次 `PendingIntent` 消费），单一 `AuthorizationClient` 会话实例、`ApiException` 状态码/消息透传避免误归类为取消，且必须完成 `GET /drive/v3/files` HTTP 200 实测验证后才进入 `AUTHORIZED`；备份页新增「OAuth 与 Drive API 诊断详情」面板（含包名、APK SHA-1 与 HTTP 状态）。
- **术语与语言水平布局统一**：抽取共享组件 `TerminologyCategorySection` 统一渲染「通用」与「律政」水平卡片，选项行升级为 `FlowRow` 消除窄屏与大字号下竖向换行。
- **Android 桌面名称调整**：将 `strings.xml`（默认与 `en`）中的 `app_name` 调整为 `Monitum`（保留 `applicationId = com.monitum.app`）。

## V1.1.1 关键修复与精炼

- **Google Drive 授权状态机修复**：严格区分账号选择与 Drive OAuth 授权，优先处理 `AuthorizationResult.hasResolution()`、验证 `drive.file` 授权范围、`Mutex` 令牌缓存配合 401 单次刷新重试、验证云端备份目录可达性；仅在主动断开连接时调用撤销。
- **提醒通知与声音渠道修复**：引入版本化高重要性渠道 `task_reminders_v2` / `due_date_reminders_v2`（强制绑定默认通知提示音与 `USAGE_NOTIFICATION`）、修复编辑已触发任务时间后 `lastFiredAt` 阻塞问题、日期时间选择器默认对齐当前时间 +5 分钟，并在设置中新增「提醒诊断与测试」页面。
- **应用图标视觉微调**：保持 108×108 自适应背景不变，将中央案卷与沙漏主体图形统一微缩至 90%（`pivot=(54,54), scale=0.9`）。
- [docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md) — Google Drive 加密备份架构与 OAuth 客户端配置指南

## 构建、测试与签名发布

### 1. 环境准备

需使用 **JDK 17** 与 Android SDK（含 Platform 36）：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=$HOME/Library/Android/sdk
```

### 2. 构建 Debug APK 与运行验证

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew connectedDebugAndroidTest
```

### 3. 构建签名 Release APK

```bash
# 需先在仓库根目录配置被 .gitignore 忽略的 keystore.properties
./gradlew assembleRelease
# 产物位于 app/build/outputs/apk/release/app-release.apk
```

### 4. 安装 APK 到设备

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

> 详细贡献与安全规范请见 [CONTRIBUTING.md](CONTRIBUTING.md)。
