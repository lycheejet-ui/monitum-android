# MONITUM 数据模型设计 (Schema v6)

## 1. 四层与流程模板实体关系图 (ERD)

```mermaid
erDiagram
    GROUPS ||--o{ CASE_LISTS : "contains (ON DELETE RESTRICT)"
    CASE_LISTS ||--o{ TASKS : "contains (ON DELETE RESTRICT)"
    TASKS ||--o{ SUBTASKS : "contains (ON DELETE RESTRICT)"
    TASKS ||--o{ SCHEDULED_REMINDERS : "tracks"
    SUBTASKS ||--o{ SCHEDULED_REMINDERS : "tracks"

    GROUPS {
        TEXT id PK
        TEXT name
        INTEGER color_hex
        TEXT icon_key
        INTEGER sort_order
        INTEGER is_expanded
        INTEGER is_system
        INTEGER created_at
        INTEGER updated_at
    }

    CASE_LISTS {
        TEXT id PK
        TEXT group_id FK
        TEXT title
        TEXT description
        TEXT notes
        INTEGER color_hex
        TEXT icon_key
        INTEGER is_archived
        INTEGER archived_at
        INTEGER sort_order
        INTEGER is_system
        INTEGER created_at
        INTEGER updated_at
        INTEGER deleted_at
        INTEGER is_system
        TEXT source_template_id
        INTEGER source_template_version
    }

    TASKS {
        TEXT id PK
        TEXT list_id FK
        TEXT title
        TEXT description
        TEXT due_date
        INTEGER reminder_at
        INTEGER snoozed_until
        INTEGER priority
        INTEGER is_completed
        INTEGER completed_at
        TEXT my_day_date
        INTEGER sort_order
        TEXT recurrence_type
        INTEGER recurrence_interval
        TEXT recurrence_unit
        TEXT recurrence_weekdays
        TEXT recurrence_end_type
        TEXT recurrence_end_date
        INTEGER recurrence_max_occurrences
        INTEGER recurrence_occurrence_count
        TEXT recurrence_timezone
        TEXT recurrence_series_id
        INTEGER recurrence_occurrence_index
        INTEGER recurrence_anchor_at
        INTEGER occurrence_scheduled_at
        INTEGER created_at
        INTEGER updated_at
        INTEGER deleted_at
    }

    SUBTASKS {
        TEXT id PK
        TEXT task_id FK
        TEXT title
        INTEGER is_completed
        INTEGER completed_at
        TEXT due_date
        INTEGER reminder_at
        INTEGER snoozed_until
        INTEGER sort_order
        TEXT recurrence_type
        INTEGER recurrence_interval
        TEXT recurrence_unit
        TEXT recurrence_weekdays
        TEXT recurrence_end_type
        TEXT recurrence_end_date
        INTEGER recurrence_max_occurrences
        INTEGER recurrence_occurrence_count
        TEXT recurrence_timezone
        TEXT recurrence_series_id
        INTEGER recurrence_occurrence_index
        INTEGER recurrence_anchor_at
        INTEGER occurrence_scheduled_at
        INTEGER created_at
        INTEGER updated_at
        INTEGER deleted_at
    }
```

## 2. 完整性约束与索引设计

- **外键约束 (`ON DELETE RESTRICT`)**：物理层严禁级联误删，确保分组、案件清单、任务和子任务数据安全。
- **系统收集箱保护**：`SYSTEM_INBOX_GROUP_ID ("system_inbox_group")` 与 `SYSTEM_INBOX_LIST_ID ("system_inbox_list")` 标记 `is_system = 1`，业务层禁止删除、移动或归档系统收集箱；支持将收集箱内任务一键迁移至任意案件清单 (`moveTaskToList`)。

## 3. 数据库版本演进

- **Version 1**：核心四层表 `groups`、`case_lists`、`tasks`、`subtasks`。
- **Version 2 (`MIGRATION_1_2`)**：新增 `scheduled_reminders` 调度状态表与索引。
- **Version 3 (`MIGRATION_2_3`)**：
  - 为 `groups` 与 `case_lists` 增加 `is_system INTEGER NOT NULL DEFAULT 0`；
  - 为 `tasks` 与 `subtasks` 增加 9 个重复提醒字段（`recurrence_type`、`recurrence_interval`、`recurrence_unit`、`recurrence_weekdays`、`recurrence_end_type`、`recurrence_end_date`、`recurrence_max_occurrences`、`recurrence_occurrence_count`、`recurrence_timezone`）；
  - 全量 `ALTER TABLE` 无损迁移，经由 `MonitumMigrationV3Test` 验证 `1 → 3` 与 `2 → 3` 数据零丢失。
- **Version 4 (`MIGRATION_3_4`)**：
  - 新增 `backup_sync_state` 单行状态表（跟踪 `current_revision`、`last_backed_up_revision`、`pending_backup`、`sync_state`、`latest_remote_file_id`、`latest_backup_size_bytes`、`consecutive_failures`、`last_failure_notified_at`）；
  - 新增 `backup_outbox` 持久化发件箱表与 `(status, revision)` 索引，记录每一次事务变更意图并在同步完成后修剪历史记录；
  - 经由 `MonitumMigrationV4Test` 验证 `3 → 4` 与 `1 → 4` 全链路无损升级与初始行注入。
- **Version 5 (`MIGRATION_4_5`)**：
  - 为 `case_lists` 新增可空溯源字段 `source_template_id TEXT` 与 `source_template_version INTEGER`（不建立实时外键，删除或修改模板绝不影响已有案件）；
  - 新增 `workflow_templates`、`workflow_template_tasks`（`ON DELETE CASCADE` 至模板）、`workflow_template_subtasks`（`ON DELETE CASCADE` 至模板步骤）及对应查询排序索引；
  - 经由 `MonitumMigrationV5Test` 验证 `4 → 5` 与 `1 → 5` 全链路无损升级。
- **Version 6 (`MIGRATION_5_6`)**：
  - 为 `tasks` 与 `subtasks` 新增系列 ID、期次序号、系列锚点和当前期计划时间，并为 `(recurrence_series_id, recurrence_occurrence_index)` 建立唯一索引；
  - 将旧重复提醒已触发次数和当前排期迁移为当前期状态，保持原有结束次数；
  - 完成操作原子创建下一期记录，备份 Schema v4 保存系列数据并兼容历史 v1–v3。
