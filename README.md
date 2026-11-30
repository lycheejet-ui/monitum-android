# MONITUM — Android 个人任务与案件管理系统

> **Remember Every Commitment.**

MONITUM 是一款原生 Android 任务管理、日程提醒与法律案件流程管理应用，采用 **Jetpack Compose + Material Design 3** 构建，基于严格的 **四层任务结构（分组 → 清单 → 任务 → 子任务）**，并坚持 **离线优先（Offline-First）** 与 **本地加密存储**。

## 核心特性

- **四层任务层级**：`分组 (Group)` → `清单/案件 (List)` → `任务 (Task)` → `子任务 (Subtask)`，支持整案跨分组流转而完整保留所有子任务、截止日期、提醒与完成状态。
- **双语与双术语风格**：主界面采用简体中文（内建英文就绪架构），支持在「通用（分组/清单/任务/子任务）」与「律政（阶段/案件/任务/步骤）」术语之间自由切换。
- **完整流转与防误删保护**：数据库层 `FOREIGN KEY RESTRICT` 禁止级联清空，禁止直接删除非空分组；清单/任务/子任务支持软删除、即时 Snackbar 撤销与 30 天回收站；归档自动暂停提醒并保留原始状态。
- **高效生产力工具**：提供「我的一天」「计划内」「重要」「逾期」「已完成」「所有任务」六大智能视图与多维度全局搜索过滤。
- **可靠本地提醒引擎**：基于 `AlarmManager` 与 `WorkManager`，支持截止日默认 09:00 通知、精准时刻提醒、子任务独立提醒、完成/稍后提醒快捷操作、重启及跨时区自动恢复，权限缺失时透明降级提示。
- **数据安全与备份**：`SQLCipher` + `Android Keystore` 默认透明数据库加密；支持带版本号与 SHA-256 校验的标准 JSON 导出与预览确认式合并/覆盖恢复。

## 技术栈

- **语言与构建**：Kotlin, Gradle Kotlin DSL, Version Catalog (`libs.versions.toml`)
- **UI**：Jetpack Compose, Material Design 3 (「墨蓝宣纸」品牌主题 + 可选 Material You 动态取色), Navigation Compose, Adaptive `NavigationBar` / `NavigationRail`
- **数据与异步**：Room (KSP), SQLCipher for Android, DataStore Preferences, Kotlin Coroutines & Flow, Kotlinx Serialization
- **后台与提醒**：AlarmManager, WorkManager, NotificationManager

## 目录结构

- `app/` — Android 单模块应用源码、Compose UI、Room 数据库、提醒引擎与测试
- `docs/PRD.md` — 产品需求规格说明书
- `docs/ARCHITECTURE.md` — 系统架构与模块划分
- `docs/DATA_MODEL.md` — 四层实体关系图、SQL Schema 与迁移策略
- `docs/ROADMAP.md` — 里程碑路线图（Milestone 0–7）
- `docs/DECISIONS.md` — 关键工程决策记录（ADR）

## 构建与运行

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=$HOME/Library/Android/sdk

# 构建 Debug APK
./gradlew assembleDebug

# 运行单元测试与 Lint
./gradlew testDebugUnitTest lintDebug
```

> 详细贡献指南请见 [CONTRIBUTING.md](CONTRIBUTING.md)。
