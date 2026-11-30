# MONITUM 系统架构设计

## 1. 架构总览

MONITUM 采用单模块（`app`）务实 MVVM + 分层架构，避免过度抽象，保持清晰的依赖方向：

```
Presentation (Compose UI + ViewModels + Theme/Terminology)
        ↓
Domain / Use-Case Coordination (Repository + ReminderManager + BackupManager)
        ↓
Data (Room + SQLCipher + DataStore + SAF File I/O)
```

## 2. 包结构划分 (`com.monitum.app`)

- `di/`：`AppContainer` 手动依赖注入容器与 `MonitumViewModelFactory`。
- `data/local/entity/`：Room 实体（`GroupEntity`, `CaseListEntity`, `TaskEntity`, `SubtaskEntity`, `ScheduledReminderEntity`）。
- `data/local/dao/`：各层级 DAO 与跨表统计投影查询。
- `data/local/db/`：`MonitumDatabase`、`Migration`、SQLCipher `DatabaseKeyManager` 与明文转加密迁移器。
- `data/preferences/`：`UserPreferencesRepository`（DataStore 存储主题、术语、语言、默认提醒设置等）。
- `data/repository/`：`MonitumRepository`（原子事务、跨分组移动、软删除与回收站、模板初始化、搜索与智能视图查询）。
- `data/backup/`：`BackupModels`、`BackupManager`（JSON 序列化、SHA-256 校验、引用完整性校验、合并/覆盖恢复）。
- `reminder/`：`ReminderManager`、`AlarmScheduler`、`NotificationHelper`、`ReminderReceiver`、`ReminderActionReceiver`、`SystemEventReceiver`、`ReminderReconcileWorker`、`TrashCleanupWorker`。
- `ui/theme/`：「墨蓝宣纸」品牌色板、排版、动态取色与 `LocalTerminology`。
- `ui/components/`：面包屑栏、优先级徽章、进度条、可拖拽排序列表、空状态、迁移弹窗等通用组件。
- `ui/navigation/`：`MonitumNavGraph` 与深链路由解析。
- `ui/screens/`：各业务界面与对应 `ViewModel`。
- `util/`：`DateTimeUtils`、`MonitumLogger`（脱敏安全日志）。

## 3. 导航架构

- 自适应顶层容器：`WindowWidthSizeClass.Compact` 使用底部 `NavigationBar`；`Medium` / `Expanded` 使用侧边 `NavigationRail`。
- 4 个一级 Tab：`workspace`（工作区）、`my_day`（我的一天）、`views`（视图聚合）、`search`（全局搜索）。
- 钻取路由：
  - `onboarding`
  - `group/{groupId}`
  - `list/{listId}`
  - `task/{taskId}?highlightSubtaskId={subtaskId}`
  - `smart_view/{viewType}`
  - `archive`
  - `trash`
  - `backup`
  - `settings`
- 通知深链格式：`monitum://task/{taskId}?subtaskId={subtaskId}`。

## 4. 提醒调度架构

```
UI / Repository 数据变更
        ↓
   ReminderManager (计算下一次触发时间 & 去重校验)
        ↓
   ScheduledReminderDao (持久化调度状态)  +  AlarmScheduler (AlarmManager)
        ↓
   ReminderReceiver / ReminderActionReceiver
        ↓
   NotificationHelper (展示通知 / 处理完成与 Snooze)
```

当设备重启（`BOOT_COMPLETED`）、时区变更（`TIMEZONE_CHANGED`）、时间调整（`TIME_SET`）或应用升级（`MY_PACKAGE_REPLACED`）时，`SystemEventReceiver` 调度 `ReminderReconcileWorker` 对全量未完成、未归档、未删除的活跃任务与子任务重新核对并注册闹钟。

## 5. 本地安全架构

1. 数据库密钥由 `Android Keystore` 中的对称密钥（AES-GCM）加密包裹并持久化于应用私有存储，运行时解封后传给 `SQLCipher` `SupportOpenHelperFactory`。
2. `MonitumLogger` 严格只记录实体 UUID、操作类型与统计数量，禁止任何标题、描述或备注文本落入 Logcat。
