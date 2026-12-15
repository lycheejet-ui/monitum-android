# MONITUM 系统架构设计

## 1. 架构总览

MONITUM 采用单模块（`app`）务实 MVVM + 分层架构，保持清晰的依赖方向：

```
Presentation (Compose UI + Sage & Ivory Theme + ViewModels + GlobalQuickAdd)
        ↓
Domain / Use-Case Coordination (Repository + ReminderManager + RecurrenceCalculator + BackupManager + GoogleDriveBackupManager)
        ↓
Data (Room + SQLCipher + DataStore + Keystore + SAF + Google Drive REST API v3)
```

## 2. 包结构划分 (`com.monitum.app`)

- `di/`：`AppContainer` 手动依赖注入容器与 `MonitumViewModelFactory`。
- `domain/`：`WorkflowBatchParser`（多行与 `→` / `->` / `=>` 箭头语法批量步骤解析、前缀智能剥离与重名保留检测）。
- `data/local/entity/`：Room 实体（`GroupEntity`, `CaseListEntity`, `TaskEntity`, `SubtaskEntity`, `WorkflowTemplateEntity`, `WorkflowTemplateTaskEntity`, `WorkflowTemplateSubtaskEntity`, `ScheduledReminderEntity`, `BackupSyncStateEntity`, `BackupOutboxEntity`）。
- `data/local/dao/`：各层级 DAO、`WorkflowTemplateDao`（含模板步骤/子任务计数汇总视图）、调度器 DAO、`BackupSyncDao`（事务递增修订号、并发竞争安全完成与发件箱状态维护）。
- `data/local/db/`：`MonitumDatabase` (v6)、`MonitumMigrations` (`1->2->3->4->5->6`)、SQLCipher `DatabaseKeyManager` 与明文转加密迁移器。
- `data/preferences/`：`UserPreferencesRepository`（DataStore 存储主题、配色板、术语、语言、默认提醒、Google Drive 状态、一次性预置标记 `hasSeededDefaultWorkflowTemplate`、以及严格本机隔离的 `appLock*` 应用锁与隐私开关）。
- `data/repository/`：`MonitumRepository`（原子事务 + 同事务 `recordMutationInTx`、系统收集箱保护与初始化、流程模板应用与反刍提取、整案跨容器迁移与复制、软删除与回收站）。
- `data/backup/`：`BackupModels` (Schema v4，保存独立重复任务期次并向后兼容 v1–v3 历史备份)、`BackupManager`（含事务一致性快照 `exportConsistentSnapshot`）、`BackupCrypto`（PBKDF2-HMAC-SHA256 + AES-256-GCM）与 `BackupPasswordStore`。
- `data/drive/`：`GoogleDriveAuthManager`、`GoogleDriveApiClient` (`verifyUploadedFile` 上传后远端核验)、`GoogleDriveBackupManager`、`BackupRetentionPolicy`（14 天每日快照 + 手动/安全快照分层留存）与 `CloudBackupCoordinator` / `DriveAutoBackupWorker`。
- `security/`：`AppLockManager`（`ProcessLifecycleOwner` 生命周期、冷启动内存门禁、最近任务遮罩、有界外部活动豁免）与 `BiometricAuthController`（AndroidX `BiometricPrompt` `BIOMETRIC_STRONG | DEVICE_CREDENTIAL`）。
- `reminder/`：`RecurrenceRule`、`RecurrenceCalculator`、`ReminderTimeCalculator`、`ReminderManager`、`AndroidAlarmScheduler`、`NotificationHelper`（支持主题强调色、备份关注限频通知、及可配置锁屏隐私占位 `VISIBILITY_PRIVATE`）。
- `ui/theme/`：`MonitumColorPalettes`（五套精选低饱和色板浅/深双色系）、`DesignTokens`（含 `pending`/`synchronized` 状态语义令牌）与 `MonitumTheme` / `LocalTerminology`。
- `ui/components/`：对称拖拽重排（`DragReorderMath` + `DragReorderable`）、`CreateCaseSheet`（从流程模板创建 / 空白新建 / 复制现有案件）、`SaveAsTemplateDialog`、`DuplicateCaseDialog`、`GlobalQuickAddTaskSheet`、`RecurrencePickerSheet`、`MonitumBrandMark`、面包屑栏、优先级徽章、任务卡片等。
- `ui/navigation/`：`MonitumApp` 自适应导航容器、`NavHost`（含 `TEMPLATES` 与 `TEMPLATE_DETAIL` 路由）与全球快速新建协调层。
- `ui/screens/`：各业务界面（含 `WorkflowTemplatesScreen` 与 `WorkflowTemplateDetailScreen`）与对应 `ViewModel`。

## 3. 提醒与重复调度架构

```
UI / Repository 数据变更
        ↓
   ReminderManager (同步任务与子任务调度)
        ↓
   ReminderTimeCalculator Priority:
     1. SNOOZE (独立于任务期次计划)
     2. EXACT_REMINDER / DUE_DATE (当前期的单次提醒)
        ↓
   ScheduledReminderDao + AlarmManager (精准闹钟 + 无权限时透明非精准降级)
        ↓
   NotificationHelper (`ic_stat_monitum` + 完成 / 稍后提醒 / 深链高亮)
```

重复规则在完成操作时由 `MonitumRepository` 计算下一个有效期次。当前任务完成、下一期任务/子任务插入和单次备份 revision 在同一个 Room transaction 中提交；事务成功后为当前期与新期分别同步提醒。进程重启后，`ReminderManager.reconcileAll` 根据持久化任务状态恢复调度。

## 4. 本地与云端端到端安全架构

1. **本地数据库**：`SQLCipher 4.20.0` 密钥由 Android Keystore AES-GCM 主密钥包裹保护；`MonitumLogger` 严格脱敏，不输出标题、笔记、密码或令牌。
2. **Google Drive 云端备份**：仅申请 `https://www.googleapis.com/auth/drive.file` 范围并存储于可见目录 `My Drive/MONITUM Backups/`；数据上传前全量经由 `PBKDF2WithHmacSHA256 (600,000 iters) + AES-256-GCM` 客户端加密，且恢复前先生成本地安全快照并执行密码校验、SHA-256 校验和与外键连通性检查。
