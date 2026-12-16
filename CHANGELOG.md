# 变更日志

本文件记录 MONITUM 的所有重要变更。

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。由于本项目为 Android 应用，每个版本同时标注 `versionCode`（单调递增的整数，用于覆盖安装判定）与 `versionName`（面向用户的语义化版本）。

> **升级提示**：`versionCode` 递增，可直接覆盖安装旧版本；数据库迁移与备份格式均向后兼容，无需手动清理数据。历史备份（v1–v3）仍可正常导入。

---

## [1.7.2] — 2026-12-16

**主题：完成后生成独立重复任务期次**

本版本重构了重复任务的数据模型。在此之前，「重复」只是提醒层的属性，任务记录本身只有一条；本版本将**期次（Occurrence）**提升为一等公民：每一期都是独立记录，完成本期即在同一次事务中生成下一期。

### 新增

- **独立期次任务记录**：完成重复任务时，保留已完成记录（含完成时间），并在同一 Room 事务中创建**新 ID** 的下一期任务。历史完成记录不再被覆盖，可逐期回溯（ADR-023）。
- **子任务随期次复制**：任务内的子任务会复制到下一期，完成状态与提醒状态重置为未完成，其余字段（标题、备注、优先级、排序）保持一致。
- **子任务独立的重复系列**：任务与子任务均支持重复规则，二者互不干扰。
- **系列元数据字段**：`recurrence_series_id`、`recurrence_occurrence_index`、`recurrence_anchor_at`、`occurrence_scheduled_at`，并以复合唯一索引 `(recurrence_series_id, recurrence_occurrence_index)` 从数据库层杜绝重复期次。

### 变更

- **重复周期不再由提醒触发推进**：`ReminderTimeCalculator` 删除 `RECURRING_REMINDER` 自动滚动分支。**期次推进的唯一入口是「完成」操作**（含通过通知的完成动作）。这是一个有意的行为变更——旧方案将「通知周期」与「任务周期」混为一谈，导致未完成的任务被静默跳过。
- **日期计算以原始锚点为准**：月末（如 1 月 31 日 → 2 月 28 日）与闰日（2 月 29 日）按锚点规则回退，不逐期漂移；跨夏令时切换保持壁钟时间不变。
- **错过多个周期只生成下一个有效期次**：若应用长时间未启动导致累积多个周期，仅创建最近一个未过期期次，避免一次性生成大量历史欠账。

### 迁移

- **Room Schema v5 → v6**：为任务与子任务表新增 4 个系列字段与复合唯一索引；`migrateRecurringRows` 将旧版「重复闹钟」状态迁移为当前期次记录，并按 `shiftedDueDate` 校正偏移后的计划时间。
- **Backup Schema v3 → v4**：备份载荷保存系列 ID、期次序号、锚点与计划时间；导入时按「系列 ID + 期次序号」检测冲突，跳过的条目汇总于 `skippedRecurrenceOccurrences` 并在预览中呈现。
- **旧备份校验保持通过**：新增独立的 `computeV3PayloadChecksum`，使 v1–v3 历史备份的 SHA-256 校验结果不受新字段影响。

### 修复

- **幂等性**：完成操作在事务内前置检查 `hasTaskOccurrenceAfter` / `getTaskOccurrence`，配合复合唯一索引，重复点击完成、通知动作与本地点按并发触发均不会产生重复期次。
- **事务回滚安全**：下期生成失败（如唯一约束冲突）时，本期完成状态一并回滚，不出现「已标记完成但无下期」的中间态。

### 发布信息

- `versionCode = 9` · `versionName = 1.7.2`
- Release APK 经 `apksigner verify -v` 校验：APK Signature Scheme **v2 / v3 均为 true**
- `./gradlew testDebugUnitTest` 通过（`RecurrenceCalculatorTest` 新增 6 例覆盖）

---

## [1.7.1] — 2026-12-13

**主题：重复提醒重排修复、稍后提醒隔离与安装兼容性**

### 修复

- **重复提醒系列中断**：`RecurrenceCalculator` 的锚点从「用户最初设定日」改为「实际对齐后的首次触发日」，修复 `WEEKLY` / `BIWEEKLY` / `MONTHLY` 在起始日与目标星期不一致时整周期偏移的问题。
- **稍后提醒污染主周期**：触发计算拆分为 `computePrimaryTrigger`（周期与到期提醒）与 `computeSnoozeTrigger`（稍后提醒）两条独立路径，再经 `computeNextTrigger` 组合；稍后提醒触发后，原始重复周期仍按原锚点继续调度（ADR-022）。
- **调度记录互相覆盖**：新增 `snoozeReminderKey`（`<TYPE>:<id>:SNOOZE`）作为独立调度记录；`distinctSnoozeRequestCode` 保证主闹钟与稍后闹钟的 `PendingIntent` 不冲突。
- **取消错闹钟 / 闹钟残留**：`AlarmPlatformScheduler.cancelAlarm(requestCode, reminderId)` 以 `monitum://alarm/<reminderId>` 作为 `Intent.data` 精确匹配取消，并额外清理历史无 data URI 的遗留注册。
- **进程回收丢失后续周期**：`ReminderManager` 改为在发送通知**之前**完成「递增出现次数 → 计算下一触发 → 写库 → 注册下一次闹钟」；`reconcileAll` 改为「先重建再清理」的差集模式，仅取消本轮未命中的记录，消除全量取消后的闹钟空窗。
- **后台调度永久停滞**：`ReminderReconcileWorker` / `ReminderAlarmWorker` 异常时按 `runAttemptCount < 3` 执行 `Result.retry()` 指数退避，并对 `applicationContext` 做安全转型。
- **Pixel 与新版 Android「应用未安装」**：Release 签名显式启用 `enableV2Signing` / `enableV3Signing`。

### 发布信息

- `versionCode = 8` · `versionName = 1.7.1`，可直接覆盖安装 `v1.6.x`

---

## [1.6.1] — 2026-12-01

**主题：安全与可靠性加固**

### 修复

- **存储与加密**：强化 SQLCipher 明文库迁移路径与备份信封 V2 的 AAD 绑定，确保历史数据库与云端备份在异常中断下仍可安全恢复。
- **Drive 传输与 AppLock 边界收紧**：Drive HTTP 请求增加超时与错误分类处理；外部活动豁免票据改为严格有界单次消费，避免误锁循环与授权泄漏。

---

## [1.6.0] — 2026-12-01

**主题：案件流程模板库与标准法律工作流**

### 新增

- **标准案件流程模板系统（`WorkflowTemplate`）**：独立可复用的三表结构（`workflow_templates`、`workflow_template_tasks`、`workflow_template_subtasks`），支持将常规办案流程沉淀为标准模板、多行文本或 `→` / `->` / `=>` 箭头语法批量解析录入（默认清理 `1.`、`1、`、`-` 等前缀并温和提示重名步骤）、拖拽排序，以及步骤级操作指引 / 优先级 / 可选相对截止天数配置。
- **首次安装预置模板**：一次性预置 7 步「常规民事诉讼代理流程」（签合同 → 交合同 → 交代理费 → 交发票 → 准备起诉材料 → 立案 → 交诉讼费）；用户删除后绝不重新生成。
- **三合一建案**：统一 `CreateCaseSheet`（从流程模板创建并实时预览相对截止日期 / 空白新建 / 复制现有案件）；案件菜单支持一键「保存为流程模板」（自动过滤软删除任务、重置完成状态与个人截止日期/提醒）与「复制当前案件」（独立新 ID，不触发历史闹钟泄露）。

### 变更

- **模板与个案解耦**：生成的案件与源模板无物理外键级联耦合，编辑或删除模板绝不影响既有个案；创建过程以单次事务与单次备份修订号原子落盘。
- **备份格式升级至 Schema v3**：全量同步模板库及案件模板溯源字段，完全向后兼容 v1 / v2。

---

## [1.5.0] — 2026-11-30

**主题：事件驱动自动云端备份、生物识别应用锁与多主题体系**

### 新增

- **事件驱动自动云端备份**：Room 同事务修订号（`BackupSyncStateEntity`）与事务发件箱（`BackupOutboxEntity`）原子记录每一次业务数据与可见偏好变更；前台 **2.5 秒防抖 + 15 秒最大等待上限** 自动收敛合并高频编辑，WorkManager + 指数退避为杀进程、断网与重启提供持久化补传保底；上传并发竞争防护配合上传后远端校验、**14 天**每日历史恢复点智能分层留存、主工作台顶栏极简状态微标。
- **系统生物识别应用锁**：集成 AndroidX `BiometricPrompt`（`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`），冷启动拦截并在门禁验证前不加载私密工作区；支持切后台超时锁定（立即 / 1 / 5 [默认] / 15 / 30 分钟）、切后台/最近任务瞬间隐私遮罩、可选 `FLAG_SECURE` 防截屏与锁屏通知详情隐藏（保留到期提醒准时触发）；对 Google Drive OAuth / SAF 选择器 / 系统设置赋予有界单次外部活动豁免，防止误锁循环。
- **五套 Material Design 3 主题体系**：**Sage Focus（苔影）** [默认]、**Mist Slate（雾岩）**、**Mineral Stone（石陶）**、**Dusty Mauve（灰紫）**、**Graphite（墨灰）**，均配备完整浅/深 34 色阶并通过 WCAG AA 对比度验证；支持独立明暗模式切换与「设置 → 外观与主题 → 配色主题」实时预览与确认工作流，可随云端加密备份迁移至新设备。

### 变更

- 应用锁配置严格仅存本机，绝不上云；锁屏状态下后台自动备份仍独立运行。

---

## [1.1.2] — 2026-11-30

**主题：Drive OAuth 授权链路修复与 UI 精炼**

### 修复

- **Google Drive OAuth 授权**：主入口直连 Google Identity Services `AuthorizationClient`（Path A `hasResolution()==false` 即刻取证 + Path B `Channel` 单次 `PendingIntent` 消费），单一 `AuthorizationClient` 会话实例，`ApiException` 状态码/消息透传避免误归类为取消；必须完成 `GET /drive/v3/files` HTTP 200 实测验证后才进入 `AUTHORIZED`。
- **诊断能力**：备份页新增「OAuth 与 Drive API 诊断详情」面板（含包名、APK SHA-1 与 HTTP 状态）。

### 变更

- **术语与语言水平布局统一**：抽取共享组件 `TerminologyCategorySection` 渲染「通用」与「律政」水平卡片，选项行升级为 `FlowRow` 消除窄屏与大字号下的竖向换行。
- **桌面名称调整**：`strings.xml`（默认与 `en`）中 `app_name` 调整为 `Monitum`（保留 `applicationId = com.monitum.app`）。

---

## [1.1.1] — 2026-11-30

**主题：授权状态机、通知渠道与图标精修**

### 修复

- **Google Drive 授权状态机**：严格区分账号选择与 Drive OAuth 授权，优先处理 `AuthorizationResult.hasResolution()`、校验 `drive.file` 授权范围，`Mutex` 令牌缓存配合 401 单次刷新重试，验证云端备份目录可达性；仅在主动断开时调用撤销。
- **提醒通知与声音渠道**：引入版本化高重要性渠道 `task_reminders_v2` / `due_date_reminders_v2`（强制绑定默认提示音与 `USAGE_NOTIFICATION`），修复编辑已触发任务时间后 `lastFiredAt` 阻塞问题，日期时间选择器默认对齐当前时间 +5 分钟。
- **诊断页面**：设置中新增「提醒诊断与测试」。

### 变更

- **应用图标微调**：保持 108×108 自适应背景不变，中央案卷与沙漏主体统一微缩至 90%（`pivot=(54,54), scale=0.9`）。

---

## [1.1.0] — 2026-11-30

四层任务结构（分组 → 清单 → 任务 → 子任务）、对称双向拖拽排序、重复任务与稍后提醒调度、Google Drive `drive.file` 加密备份（PBKDF2 600,000 次 + AES-256-GCM）、SQLCipher 本地数据库透明加密。

---

## [1.0.0] — 2026-11-30

首个正式版本：任务与子任务管理、清单与分组、到期提醒、Material Design 3 基础主题。

---

[1.7.2]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.7.2
[1.7.1]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.7.1
[1.6.1]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.6.1
[1.6.0]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.6.0
[1.5.0]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.5.0
[1.1.2]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.1.2
[1.1.1]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.1.1
[1.1.0]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.1.0
[1.0.0]: https://github.com/lycheejet-ui/monitum-android/releases/tag/v1.0.0
