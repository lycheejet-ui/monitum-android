# MONITUM 工程决策记录 (ADR)

## ADR-001：手动依赖注入容器 (`AppContainer`)
- **背景**：单模块应用体量清晰，无需引入 Hilt/Dagger 编译开销与注解冲突风险。
- **决策**：使用 `MonitumApplication` 持有 `AppContainer` 懒加载单例图，通过标准 `ViewModelProvider.Factory` 创建 ViewModel，测试时可直接替换内存数据库与 Fake 调度器。

## ADR-002：物理外键 `ON DELETE RESTRICT` + 业务层软删除
- **背景**：法律案件数据严禁因误删分组或清单导致静默级联丢失。
- **决策**：Room 层所有父子外键统一使用 `ON DELETE RESTRICT`；业务层对非空分组强制迁移引导，对清单/任务/子任务采用 `deletedAt` 软删除 + 30 天回收站，彻底清理时自底向上按事务删除。

## ADR-003：整案迁移采用原地外键更新
- **决策**：`moveListToGroup` 在 `@Transaction` 中仅修改 `case_lists.group_id` 与 `sort_order`，保证 `listId`、`taskId`、`subtaskId` 稳定不变，从而使已调度的提醒与深链永不失效。

## ADR-004：双术语模式与「墨蓝宣纸」品牌主题
- **决策**：界面文案在保持核心结构一致的前提下通过 `LocalTerminology` 切换「通用（分组/清单/任务/子任务）」与「律政（阶段/案件/任务/步骤）」；默认启用定制的「墨蓝宣纸」Material 3 配色，并允许在设置中开启 Material You 动态取色。

## ADR-005：「我的一天」按自然日重置，「重要」复用优先级
- **决策**：`TaskEntity.myDayDate` 记录 `yyyy-MM-dd` 本地日期，仅当等于当天时归入「我的一天」，无需后台定时清零；「重要」视图直接映射 `HIGH` 与 `URGENT` 优先级，避免与独立星标概念重叠。

## ADR-006：截止日期默认 09:00 通知与子任务独立提醒
- **决策**：仅设 `dueDate` 时默认于当天本地时间 09:00（可配置/关闭）触发通知；`reminderAt` 触发精准时刻通知；子任务可独立设提醒并深链高亮到所属任务详情，同时「计划内/逾期」视图仍以父任务为卡片单元展示。

## ADR-007：SQLCipher + Android Keystore 默认透明加密
- **决策**：使用 `net.zetetic:sqlcipher-android` 对持久化数据库加密，密钥由 Android Keystore AES-GCM 主密钥包裹保护，并对任何历史明文库提供启动前自动迁移，同时禁止在日志中记录案件文本。

## ADR-008：版本化校验 JSON 备份与交互式冲突解决
- **决策**：导出文件包含 `schemaVersion`、`exportedAt` 与 `checksumSha256`；导入前先完整校验结构、校验和及四层外键连通性，向用户展示摘要后提供「合并导入」或「覆盖恢复（带前置安全回滚保护）」。

## ADR-009：本地 Release 签名密钥不入库
- **决策**：Release 签名密钥存放于仓库外的 `~/.config/monitum/` 并通过被 `.gitignore` 忽略的 `keystore.properties` 引用；CI 环境在无密钥时自动跳过签名仅验证编译、单测与 Lint，确保仓库零凭据泄露。

## ADR-010：`compileSdk = 36` 配合 `targetSdk = 35`
- **背景**：`net.zetetic:sqlcipher-android:4.20.0`（含 Android 15/16 16KB 页对齐原生库与 `androidx.sqlite:2.7.0`）的 AAR 元数据要求使用 API 36 及以上 SDK 编译。
- **决策**：将 `compileSdk` 设为 `36`，保持 `targetSdk = 35` 与 `minSdk = 26`，并在 `app/proguard-rules.pro` 显式保留 Room、SQLCipher、Kotlinx Serialization 与 WorkManager 组件。

## ADR-011：系统收集箱与双向对称拖拽算法
- **决策**：内置受保护系统组 `SYSTEM_INBOX_GROUP_ID` 与系统清单 `SYSTEM_INBOX_LIST_ID`（`is_system = 1`，默认排在工作区底部且不可删除/归档），保障全局任意入口新建的任务必有合法归属；拖拽排序采用稳定键 `itemKey` 绑定列表容器并在 `DragReorderMath` 中依据当前拖动方向 `deltaY` 对称计算跨中点交换及高度差补偿，根除长卡片向上拖动时的回弹。

## ADR-012：在原记录上调度的重复提醒架构
- **决策**：重复提醒直接绑定并触发原任务或原步骤本身（递增 `recurrence_occurrence_count` 并计算下一次触发时间），绝不克隆出多条重复的任务记录；`SNOOZE` 触发后清除 `snoozed_until` 并按原有周期继续调度，实现稍后提醒与重复周期完全正交。
- **状态**：**部分被 [ADR-023](#adr-023重复任务按期次生成独立记录) 取代**。ADR-012 描述的「在单条记录上循环调度提醒」在 V1.7.2 被替换为「每完成一期即在事务内生成下一期独立记录」——因为通知周期不等于任务周期，原方案使后续待办无法出现在所属清单中，也无法保留各期完成历史。ADR-012 中仍然有效的部分为：`SNOOZE` 与系列计划完全正交（稍后提醒只作用于当前期，不推进期次）。

## ADR-013：Sage & Ivory 低疲劳视觉系统与统一设计令牌
- **决策**：采用低对比刺眼度的「鼠尾草暖白 / 深林浅暗」配色与集中式 `DesignTokens`（`LocalMonitumExtendedColors`、`MonitumShapes`、`MonitumSpacing`），严禁业务界面出现硬编码色值，配合 `1.dp outlineVariant` 卡片边框营造持久专注的文档级可读性。

## ADR-014：Google Drive 最小权限 (`drive.file`) + 客户端 AES-256-GCM 零知识加密
- **决策**：使用系统账号选择器与 Google Identity Services `AuthorizationClient` 仅申请 `https://www.googleapis.com/auth/drive.file`，通过轻量 `HttpURLConnection` 对接 Drive REST v3 `My Drive/MONITUM Backups/` 目录；上传前全部经由 `PBKDF2WithHmacSHA256 (600,000 iters) + AES-256-GCM` 客户端加密，自动备份密码经 Android Keystore 本地加密缓存，实现跨设备可恢复与云端零明文暴露。

## ADR-015：分离 Google 账号身份与 Drive 授权状态机
- **背景**：V1.1 中部分用户在完成选号或授权回调时，由于 `PendingIntent` 回调解析顺序、`hasResolution()` 未优先检查、以及取消/错误直接映射为 `AUTH_REVOKED`，导致无法区分未完成授权与授权被撤销。
- **决策**：将授权状态细分为 `ACCOUNT_NOT_SELECTED` / `AUTH_CANCELED` / `DRIVE_AUTH_PENDING` / `DRIVE_AUTH_CANCELED` / `DRIVE_AUTH_DENIED` / `AUTHORIZED` / `TOKEN_EXPIRED` / `AUTH_REVOKED` / `NETWORK_UNAVAILABLE` / `DRIVE_API_UNAVAILABLE`；仅在用户显式点击「断开连接」或服务端返回 401 时清零失效令牌并执行单次重取。

## ADR-016：版本化通知渠道 (`_v2`) 与「提醒诊断与测试」机制
- **背景**：Android 一旦以较低重要性或静音参数创建 `NotificationChannel`，后续应用代码无法修改其系统属性，必须升级渠道 ID。同时，任务提醒被重设到新时间时，旧 `lastFiredAt` 可能触发去重逻辑而丢弃新提醒。
- **决策**：升级渠道为 `task_reminders_v2` 与 `due_date_reminders_v2`（`IMPORTANCE_HIGH` + 默认通知铃声 + `USAGE_NOTIFICATION`）并删除历史 v1 渠道；在编辑调度字段时通过 `onTaskScheduleEdited` / `onSubtaskScheduleEdited` 清除旧 `lastFiredAt`；在设置页提供包含 11 项系统状态诊断与即时 / 10 秒延迟测试的 `ReminderDiagnosticsScreen`。

## ADR-017：GIS OAuth 单一会话 + HTTP 200 实证门控、共享术语卡片与 `Monitum` 桌面名称
- **决策**：移除 `AccountManager` 作为 Connect 的前置阻塞，直接发起 `AuthorizationClient.authorize` 并通过共享单例解析结果与单次 `Channel` 下发 `PendingIntent`，在通过 `GET /drive/v3/files` HTTP 200 验证后方标记 `AUTHORIZED`；设置页「术语与语言」抽离 `TerminologyCategorySection` 保证「通用」与「律政」全宽水平对齐；Android 桌面显示名 `app_name`（`values` & `values-en`）改为 `Monitum`，包名 `com.monitum.app` 与数据库标识保持不变。

## ADR-018：同事务修订号 + 发件箱驱动自动备份与并发竞争防护
- **背景**：定时轮询无法避免突发修改到意外丢失手机之间的数据风险，而上传期间产生新编辑若直接覆盖 `pendingBackup = false` 则会遗漏最新修订。
- **决策**：Room 升级至 v4，所有业务写入与可见偏好修改都在 `database.withTransaction` 内原子递增 `current_revision` 并写入 `backup_outbox`。`CloudBackupCoordinator` 在前台采用 2.5s 防抖与 15s 最大上限将防抖定时器与执行周期彻底解耦，并即时派发 WorkManager 指数退避保底任务。上传完成回写 `markUploadSucceeded(uploadedRevision)` 时仅当 `current_revision <= uploadedRevision` 才清除待同步标记，否则立刻衔接下一轮上传；`BackupRetentionPolicy` 保留最新已验证文件、最近 14 天每日最新快照与最近 10 份手动/安全快照。

## ADR-019：内存态应用锁门禁、有界外部豁免与本机严格隔离
- **决策**：将 `AppLockManager` 的已解锁态严格保留于进程内存（永不落盘），冷启动在读取应用锁开启后直接拦截并避免挂载 `NavHost`；通过 `ProcessLifecycleOwner` 判定切后台超时（默认 5 分钟）及立即 `PrivacyCoverOverlay` 遮罩；在拉起 Google OAuth、SAF 文件选择器或系统设置前发放带 TTL 的单次 `ExemptionTicket` 避免返回循环锁定；`appLock*` 配置显式排除出 `BackupPreferencesSnapshot` 使其不随云端备份污染其他设备；默认开放标准提醒与可选 `FLAG_SECURE` / 锁屏隐私占位。

## ADR-020：五套精选 Material Design 3 主题体系与实时预览工作流
- **决策**：在保留 `Sage Focus / 苔影` 作为默认体系基础上新增 `Mist Slate / 雾岩`、`Mineral Stone / 石陶`、`Dusty Mauve / 灰紫`、`Graphite / 墨灰`，五套色板均通过浅/深双色 WCAG AA 对比度测试（最低对比度 4.5:1 以上），独立于明暗模式并支持在「设置 → 配色主题」交互式预览、取消或应用（确认应用时原子关闭系统 Material You 动态取色）；`BackupManager` 通过兼容兜底同时保持对历史无 `colorTheme` 备份的 SHA-256 校验与无损导入。

## ADR-021：解耦的案件流程模板复制、单事务批量生成与无级联溯源
- **决策**：流程模板采用独立三表结构（模板子表之间启用 `ON DELETE CASCADE`），但生成后的 `CaseListEntity` 仅记录可空 `sourceTemplateId` 与 `sourceTemplateVersion` 且不加物理外键，保证「一次定义、生成后彼此独立」；通过 `applyWorkflowTemplateToNewCase` 与 `duplicateCaseList` 在单个 `runTrackedMutationWithRevision` 事务内原子写入全部清单、任务与子任务并仅递增 1 次备份修订号；默认不产生截止日期或闹钟提醒（除非模板任务显式配置 `defaultDueDateOffsetDays`）；同步将备份格式升至 Schema v3 并保留 Schema v2/v1 独立校验路径。

## ADR-022：重复提醒锚点校正与「主周期 / 稍后提醒」双记录隔离
- **背景**：V1.7.0 前的 `RecurrenceCalculator` 以用户最初输入的 `reminderAt` 日期作为周期锚点，而 `alignFirstOccurrence` 会按 `BYDAY` 规则将首次触发对齐到下一目标星期。当起始日与目标星期不一致时（例如周四设定「每周一」，首次实际对齐到下周一共 4 天偏移），锚点与实际首发日相差一周，导致后续每次 `MONTHLY` / 跨月 `WEEKLY` 计算整体漂移。同时，稍后提醒（`SNOOZE`）与重复提醒共用同一条 `ScheduledReminderEntity` 与同一 `requestCode`，稍后触发会覆盖主周期记录，使重复系列在稍后提醒后永久丢失下一次排期。
- **决策**：将周期锚点改为「实际对齐后的首次触发日」`current.toLocalDate()`（而非原始 `initialDate`），保证 `anchorMonday`、`anchorDayOfMonth`、`anchorMonthDay` 全部与真实首次触发对齐；将触发计算拆分为 `computePrimaryTrigger`（重复周期与到期提醒）与 `computeSnoozeTrigger`（稍后提醒），由 `computeNextTrigger` 按「稍后优先」组合，二者永不共享状态。调度记录层面引入 `snoozeReminderKey(type, id) = "<TYPE>:<id>:SNOOZE"` 与 `distinctSnoozeRequestCode`，使主记录与稍后记录各自独立 `upsert`、独立 `requestCode`、独立 `PendingIntent`（`monitum://alarm/<reminderId>` 精确 data URI），并在 `cancelAlarm(requestCode, reminderId)` 中同时清理历史无 data URI 的遗留注册。
- **权衡**：多一条稍后提醒记录会略微增加 `scheduled_reminders` 行数与重排成本，但换取「稍后提醒与重复周期完全正交」的可预测语义；`reconcileAll` 由「全量取消再重建」改为「差集清理」（先重建、后仅取消未命中记录），在重建窗口期内不再出现闹钟真空，代价是单次重排需额外持有内存中的 `activeIds` 集合。

## ADR-023：重复任务按期次生成独立记录
- **背景**：V1.7.1 修复的是同一任务记录上的重复闹钟重排。任务完成时提醒同步会取消该任务的调度，因此没有持久化下一期任务；把通知周期当成任务周期会让后续待办无法出现在所属清单，也无法保留每期各自的完成历史。
- **决策**：重复规则属于系列，每个 Task/Subtask 期次有独立 ID 和序号。完成当前期时，在同一 Room transaction 更新完成状态、插入下一期及其子任务，并只记录一次备份 revision；事务提交后为当前期和新期分别同步提醒。系列锚点与期次计划时间随本地库和 Backup Schema v4 持久化；恢复时重建本机 AlarmManager 状态，不沿用其他设备的旧闹钟。
- **权衡**：每个期次都保留一条记录，因此完成历史会逐步增长；复合唯一索引与已存在期次检查阻止快速重复完成或重新打开旧期造成重复生成。Snooze 只更改当前期提醒，不推进系列。
