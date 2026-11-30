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
- `data/local/entity/`：Room 实体（`GroupEntity`, `CaseListEntity`, `TaskEntity`, `SubtaskEntity`, `ScheduledReminderEntity`）。
- `data/local/dao/`：各层级 DAO、统计投影与跨清单/跨分组移动操作。
- `data/local/db/`：`MonitumDatabase` (v3)、`MonitumMigrations` (`1->2->3`)、SQLCipher `DatabaseKeyManager` 与明文转加密迁移器。
- `data/preferences/`：`UserPreferencesRepository`（DataStore 存储主题、术语、语言、默认提醒、上次快速新建位置、Google Drive 状态与自动备份策略）。
- `data/repository/`：`MonitumRepository`（原子事务、系统收集箱保护与初始化、整案/任务跨容器迁移、软删除与回收站）。
- `data/backup/`：`BackupModels` (Schema v2，向后兼容 v1)、`BackupManager`、`BackupCrypto`（PBKDF2-HMAC-SHA256 + AES-256-GCM）与 `BackupPasswordStore`（Android Keystore）。
- `data/drive/`：`GoogleDriveAuthManager`（System Google Account Chooser + GIS `AuthorizationClient`）、`GoogleDriveApiClient` (`DriveRemoteStorage` / Drive v3 HTTP 客户端)、`GoogleDriveBackupManager` 与 `DriveAutoBackupWorker` / `DriveBackupScheduler`。
- `reminder/`：`RecurrenceRule`、`RecurrenceCalculator`、`ReminderTimeCalculator`、`ReminderManager`、`AndroidAlarmScheduler`、`NotificationHelper` 与广播/WorkManager 恢复链。
- `ui/theme/`：`DesignTokens`（`MonitumExtendedColors`、`MonitumShapes`、`MonitumSpacing`）与「Sage & Ivory / Deep Forest Slate」Material 3 主题及 `LocalTerminology`。
- `ui/components/`：对称拖拽重排（`DragReorderMath` + `DragReorderable`）、`GlobalQuickAddTaskSheet`、`RecurrencePickerSheet`、`MonitumBrandMark`、面包屑栏、优先级徽章、任务卡片等。
- `ui/navigation/`：`MonitumApp` 自适应导航容器、`NavHost` 与全球快速新建协调层。
- `ui/screens/`：各业务界面与对应 `ViewModel`。

## 3. 提醒与重复调度架构

```
UI / Repository 数据变更
        ↓
   ReminderManager (同步任务与子任务调度)
        ↓
   ReminderTimeCalculator Priority:
     1. SNOOZE (独立于重复规则与次数统计)
     2. RECURRING_REMINDER (RecurrenceCalculator：防离线积压泛滥 + 跨时区/DST 壁钟保持)
     3. EXACT_REMINDER / DUE_DATE
        ↓
   ScheduledReminderDao + AlarmManager (精准闹钟 + 无权限时透明非精准降级)
        ↓
   NotificationHelper (`ic_stat_monitum` + 完成 / 稍后提醒 / 深链高亮)
```

## 4. 本地与云端端到端安全架构

1. **本地数据库**：`SQLCipher 4.20.0` 密钥由 Android Keystore AES-GCM 主密钥包裹保护；`MonitumLogger` 严格脱敏，不输出标题、笔记、密码或令牌。
2. **Google Drive 云端备份**：仅申请 `https://www.googleapis.com/auth/drive.file` 范围并存储于可见目录 `My Drive/MONITUM Backups/`；数据上传前全量经由 `PBKDF2WithHmacSHA256 (600,000 iters) + AES-256-GCM` 客户端加密，且恢复前先生成本地安全快照并执行密码校验、SHA-256 校验和与外键连通性检查。
