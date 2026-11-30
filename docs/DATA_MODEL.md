# MONITUM 数据模型设计

## 1. 四层实体关系图 (ERD)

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
        INTEGER created_at
        INTEGER updated_at
        INTEGER deleted_at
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
        INTEGER created_at
        INTEGER updated_at
        INTEGER deleted_at
    }

    SCHEDULED_REMINDERS {
        TEXT id PK
        TEXT entity_type
        TEXT entity_id
        TEXT trigger_type
        INTEGER request_code
        INTEGER scheduled_at
        INTEGER last_fired_at
        INTEGER is_active
    }
```

## 2. 完整性约束与索引设计

### 外键约束 (`ON DELETE RESTRICT`)

- `case_lists.group_id -> groups.id (ON DELETE RESTRICT)`
- `tasks.list_id -> case_lists.id (ON DELETE RESTRICT)`
- `subtasks.task_id -> tasks.id (ON DELETE RESTRICT)`

通过 `RESTRICT` 策略从数据库物理层面杜绝意外级联删除整条案件层级。彻底清理回收站数据时，事务内必须严格自底向上执行删除：`subtasks -> tasks -> case_lists`。

### 核心索引

- `groups`: `index_groups_sort_order (sort_order)`
- `case_lists`: `(group_id)`, `(is_archived)`, `(deleted_at)`, `(group_id, sort_order)`
- `tasks`: `(list_id)`, `(is_completed)`, `(due_date)`, `(reminder_at)`, `(priority)`, `(my_day_date)`, `(deleted_at)`, `(list_id, sort_order)`
- `subtasks`: `(task_id)`, `(is_completed)`, `(due_date)`, `(reminder_at)`, `(deleted_at)`, `(task_id, sort_order)`
- `scheduled_reminders`: `(entity_type, entity_id)`, `(is_active, scheduled_at)`, `UNIQUE (request_code)`

## 3. 核心业务操作语义

### 整案跨分组流转 (`moveListToGroup`)

在单一数据库 `@Transaction` 中仅更新 `case_lists.group_id`、`case_lists.sort_order` 与 `case_lists.updated_at`。`case_lists.id`、`tasks.id`、`subtasks.id` 及全部字段保持完全不变，不删除或重建任何记录。

### 软删除与 30 天回收站

- `deleted_at IS NULL` 表示正常数据；`deleted_at IS NOT NULL` 表示已移入回收站。
- 软删除清单时同时标记该清单（业务层统计与查询同时校验所属清单及任务均未软删除），支持独立恢复清单、任务或子任务。
- `TrashCleanupWorker` 定期清理 `deleted_at < now - 30 days` 的过期条目。

## 4. 数据库版本演进计划

- **Version 1 (Milestone 1)**：`groups`、`case_lists`、`tasks`、`subtasks`。
- **Version 2 (Milestone 4)**：新增 `scheduled_reminders` 表与索引，提供 `MIGRATION_1_2` 并使用 `MigrationTestHelper` 验证无损迁移。
