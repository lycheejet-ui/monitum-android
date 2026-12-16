# MONITUM — Android 个人任务与案件管理系统

> **Remember Every Commitment.**

[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Release](https://img.shields.io/badge/release-v1.7.2-success.svg)](https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.7.2)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-brightgreen.svg)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.0-7F52FF.svg)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![minSdk](https://img.shields.io/badge/minSdk-26-informational.svg)](https://developer.android.com)
[![targetSdk](https://img.shields.io/badge/targetSdk-35-informational.svg)](https://developer.android.com)

MONITUM 是一款原生 Android 任务管理、日程提醒与法律案件流程管理应用，采用 **Jetpack Compose + Material Design 3（五套精选低疲劳配色体系）** 构建，基于严格的 **四层任务结构（分组 → 清单 → 任务 → 子任务）**，并坚持 **离线优先（Offline-First）**、**事件驱动加密云端同步** 与 **端到端生物识别隐私保护**。

> **下载**：[最新版本 v1.7.2 Release APK](https://github.com/lycheejet-ui/monitum-android/releases/latest) · 完整变更见 [CHANGELOG.md](CHANGELOG.md)

## V1.7.2 核心特性（完成后生成下一期任务）

- **每一期重复任务独立保存**：完成当前任务后，在同一 Room 事务中保留已完成记录并创建新 ID 的下一期任务；任务完成状态、系列序号和一次备份修订号原子提交。任务内的子任务也会复制到下一期并重置为未完成。
- **任务与子任务均支持重复系列**：下一期按原规则计算日期与本地提醒时间，支持每日、工作日、多星期、双周、每月、每年、自定义间隔以及结束日期/次数。错过多个周期时只创建下一个有效期次；稍后提醒仍只影响当前期。
- **恢复与备份**：Room Schema v6 将旧版重复闹钟数据迁移为当前期次；Backup Schema v4 保存系列 ID、期次、锚点和计划时间，并继续验证导入历史 v1–v3 备份。
- **版本**：`1.7.2` (`versionCode = 9`)

## V1.7.1 核心修复（重复提醒重排、稍后提醒隔离与安装兼容性）

- **重复提醒系列不再中断（`RecurrenceCalculator` / `ReminderTimeCalculator`）**：将下一周期锚点从「用户最初设定日」改为「实际首次对齐后的触发日」，修复 `WEEKLY` / `BIWEEKLY` / `MONTHLY` 等模式在起始日与目标星期不一致时整体偏移一周的缺陷；同时把触发计算拆分为 `computePrimaryTrigger`（周期与到期提醒）与 `computeSnoozeTrigger`（稍后提醒）两条互不干扰的路径，再经 `computeNextTrigger` 组合，确保稍后提醒触发后原始重复周期仍按原锚点继续调度（ADR-022）。
- **稍后提醒独立记录与专属请求码**：新增 `snoozeReminderKey`（`<TYPE>:<id>:SNOOZE`）作为独立调度记录，`syncTaskInternal` / `syncSubtaskInternal` 分别维护主记录与稍后记录，避免二者在同一 `ScheduledReminderEntity` 上互相覆盖；`distinctSnoozeRequestCode` 保证主闹钟与稍后闹钟的 `PendingIntent` 不冲突。
- **闹钟取消的 URI 精确匹配**：`AlarmPlatformScheduler.cancelAlarm(requestCode, reminderId)` 以 `monitum://alarm/<reminderId>` 作为 `Intent.data` 精确取消对应 `PendingIntent`，并额外取消历史无 data URI 的遗留注册，根除「取消错闹钟」或「闹钟残留」类问题。
- **通知前先落盘下一次闹钟**：`ReminderManager` 现在在发送通知之前完成「递增出现次数 → 计算下一触发 → 写入数据库 → 注册下一次 `AlarmManager`」，即使通知阶段进程被回收也不会丢失后续重复周期；`reconcileAll` 改为「先重建再清理」的差集模式，仅取消本轮未再命中的记录，避免全量取消后重建期间的闹钟空窗。
- **后台任务失败重试与容错**：`ReminderReconcileWorker` 与 `ReminderAlarmWorker` 在异常时按 `runAttemptCount < 3` 执行 `Result.retry()` 指数退避重试，并对 `applicationContext` 做安全转型，避免后台调度因单次失败永久停滞。
- **APK 安装兼容性修复**：Release 签名配置显式启用 `enableV2Signing` / `enableV3Signing`，解决部分 Pixel 与较新 Android 版本上因缺少 V2/V3 签名方案导致的「应用未安装」失败；`versionCode = 8` / `versionName = 1.7.1`，可直接覆盖安装 `v1.6.x`。

## V1.6.1 安全与可靠性加固

- **存储与加密加固**：强化 SQLCipher 明文库迁移路径与备份信封 V2 AAD 绑定，确保历史数据库与云端备份在异常中断下仍可安全恢复。
- **Drive 传输与 AppLock 边界收紧**：Drive HTTP 请求增加超时与错误分类处理，外部活动豁免票据改为严格有界单次消费，避免误锁循环与授权泄漏。

## V1.6.0 核心升级（案件流程模板库与标准法律工作流）

- **标准案件流程模板系统 (`WorkflowTemplate`)**：引入独立可复用的三表模板结构（`workflow_templates`、`workflow_template_tasks`、`workflow_template_subtasks`），支持将常规办案流程沉淀为标准模板、多行文本或 `→` / `->` / `=>` 箭头语法批量解析录入（默认自动清理 `1.`、`1、`、`-` 等前缀并温和提示重名步骤）、拖拽排序及步骤级操作指引/优先级/可选相对截止天数配置；首次安装或升级后一次性预置 7 步「常规民事诉讼代理流程」（签合同 → 交合同 → 交代理费 → 交发票 → 准备起诉材料 → 立案 → 交诉讼费），用户删除后绝不重新生成。
- **三合一建案与双向沉淀**：统一升级 `CreateCaseSheet`（从流程模板创建并实时预览相对截止日期 / 空白新建 / 复制现有案件），并在案件菜单中支持一键「保存为流程模板」（自动过滤软删除任务、重置完成状态与个人截止日期/提醒）与「复制当前案件」（独立新 ID 生成且不触发历史闹钟泄露）；生成后的案件与源模板无物理外键级联耦合，编辑或删除模板绝不影响既有个案，同时以单次事务与单次备份修订号原子落盘。

## V1.5.0 核心特性（合并 V1.3 多主题与 V1.5 数据保护/应用锁）

- **事件驱动自动云端备份与数据保护**：Room 同事务修订号（`BackupSyncStateEntity`）与事务发件箱（`BackupOutboxEntity`）原子记录每一次业务数据与可见偏好变更；前台 **2.5 秒防抖 + 15 秒最大等待上限** 自动收敛合并高频编辑，WorkManager + 指数退避为杀进程、断网与重启提供持久化补传保底；上传并发竞争防护配合上传后远端校验、`14` 天每日历史恢复点智能分层留存、主工作台顶栏极简状态微标；V1.6.0 将加密备份格式升级至 **Schema v3**（全量同步模板库及案件模板溯源字段，同时完全向后兼容 v1 / v2 历史备份）。
- **系统生物识别应用锁与本地隐私保护**：集成 AndroidX `BiometricPrompt`（`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`），冷启动拦截并在门禁验证前不加载私密工作区，支持切后台超时锁定（立即 / 1 / 5 [默认] / 15 / 30 分钟）、切后台/最近任务瞬间隐私遮罩、可选 `FLAG_SECURE` 防截屏开关与锁屏通知详情隐藏（保留到期提醒准时触发），并对 Google Drive OAuth / SAF 选择器 / 系统设置赋予有界单次外部活动豁免防误锁循环；所有应用锁配置严格仅存本机，绝不上云；锁屏下后台自动备份仍独立运行。
- **五套精选 Material Design 3 主题体系**：内置 **Sage Focus（苔影）** [默认]、**Mist Slate（雾岩）**、**Mineral Stone（石陶）**、**Dusty Mauve（灰紫）** 与 **Graphite（墨灰）**，均配备全套浅/深 34 色阶与 WCAG AA 对比度验证，支持独立明暗模式切换与「设置 → 外观与主题 → 配色主题」交互式实时预览与确认工作流；同时可随云端加密备份迁移至新设备。
- **既有核心能力完整延续**：四层任务层级与受保护系统「收集箱 › 待整理」、对称双向拖拽排序、重复任务与稍后提醒独立调度（含 `task_reminders_v2` 响铃渠道与诊断测试）、Google Drive `drive.file` 客户端 **PBKDF2 (600,000 次) + AES-256-GCM** 加密备份与 SQLCipher 本地数据库透明加密（`Room v6` 无损迁移）。

## V1.1.2 关键修复与 UI 精炼

- **Google Drive OAuth 授权链路修复**：主「连接并授权」入口直连 Google Identity Services `AuthorizationClient`（Path A `hasResolution()==false` 即刻取证 + Path B `Channel` 单次 `PendingIntent` 消费），单一 `AuthorizationClient` 会话实例、`ApiException` 状态码/消息透传避免误归类为取消，且必须完成 `GET /drive/v3/files` HTTP 200 实测验证后才进入 `AUTHORIZED`；备份页新增「OAuth 与 Drive API 诊断详情」面板（含包名、APK SHA-1 与 HTTP 状态）。
- **术语与语言水平布局统一**：抽取共享组件 `TerminologyCategorySection` 统一渲染「通用」与「律政」水平卡片，选项行升级为 `FlowRow` 消除窄屏与大字号下竖向换行。
- **Android 桌面名称调整**：将 `strings.xml`（默认与 `en`）中的 `app_name` 调整为 `Monitum`（保留 `applicationId = com.monitum.app`）。

## V1.1.1 关键修复与精炼

- **Google Drive 授权状态机修复**：严格区分账号选择与 Drive OAuth 授权，优先处理 `AuthorizationResult.hasResolution()`、验证 `drive.file` 授权范围、`Mutex` 令牌缓存配合 401 单次刷新重试、验证云端备份目录可达性；仅在主动断开连接时调用撤销。
- **提醒通知与声音渠道修复**：引入版本化高重要性渠道 `task_reminders_v2` / `due_date_reminders_v2`（强制绑定默认通知提示音与 `USAGE_NOTIFICATION`）、修复编辑已触发任务时间后 `lastFiredAt` 阻塞问题、日期时间选择器默认对齐当前时间 +5 分钟，并在设置中新增「提醒诊断与测试」页面。
- **应用图标视觉微调**：保持 108×108 自适应背景不变，将中央案卷与沙漏主体图形统一微缩至 90%（`pivot=(54,54), scale=0.9`）。

## 技术规格

- **Application ID**：`com.monitum.app`
- **桌面应用显示名**：`Monitum`
- **版本**：`1.7.2` (`versionCode = 9`)
- **SDK**：`minSdk = 26` · `targetSdk = 35` · `compileSdk = 36`
- **技术栈**：Kotlin `2.3.0` · Jetpack Compose (Material Design 3) · Room `2.7.0` (Schema v6) · SQLCipher `4.20.0` · DataStore Preferences · WorkManager · Biometric `1.1.0` · Lifecycle Process · Navigation Compose · Kotlinx Serialization · Google Identity Services (`play-services-auth:21.3.0`)
- **数据格式**：Room Schema **v6** · Backup Schema **v4**（兼容导入 v1–v3）
- **签名**：APK Signature Scheme **v2 + v3**

## 文档索引

- [CHANGELOG.md](CHANGELOG.md) — 完整版本变更日志（按语义化版本倒序，含迁移与签名说明）
- [docs/PRD.md](docs/PRD.md) — 产品需求规格说明书
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 系统架构与模块划分
- [docs/DATA_MODEL.md](docs/DATA_MODEL.md) — 四层与流程模板实体关系图、SQL Schema 与迁移策略（v1 → v2 → v3 → v4 → v5 → v6）
- [docs/ROADMAP.md](docs/ROADMAP.md) — 里程碑路线图（V1.0.0 ~ V1.7.2）
- [docs/DECISIONS.md](docs/DECISIONS.md) — 关键工程决策记录（ADR-001 ~ ADR-023）
- [docs/GOOGLE_DRIVE_SETUP.md](docs/GOOGLE_DRIVE_SETUP.md) — Google Drive 加密备份架构与 OAuth 客户端配置指南
- [CONTRIBUTING.md](CONTRIBUTING.md) — 贡献流程、代码规范与安全报告方式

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

## 许可证

本项目以 **Apache License 2.0** 授权发布，全文见 [LICENSE](LICENSE)。

你可以自由使用、修改与分发本项目（含商业用途），但需保留版权与许可声明，并明确标注所修改的文件。Apache-2.0 同时提供专利授权条款，并对「AS IS」免责作出约定。

```
Copyright 2026 The MONITUM Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0
```
