# MONITUM 开发路线图

## V1.0.0（基础四层任务与案件管理平台）

| 里程碑 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **M0** | 工程基建与文档 | Git/GitHub 仓库、PRD/架构/数据模型/决策文档、Gradle 骨架、GitHub Actions CI | ✅ 已发布 |
| **M1** | 四层数据模型与仓库层 | Room v1 四层实体、RESTRICT 外键约束、DAO、DataStore 配置、`MonitumRepository` | ✅ 已发布 |
| **M2** | 主界面、导航与引导 | Material Design 3 主题、术语切换、首次启动引导、4 入口自适应导航、四层钻取 UI | ✅ 已发布 |
| **M3** | 案件流转工作流 | 整案跨分组迁移、归档/恢复、非空分组迁移删除引导、Snackbar 撤销与 30 天回收站 | ✅ 已发布 |
| **M4** | 提醒与通知引擎 | Room v2 (`MIGRATION_1_2`)、`ReminderManager`、`AlarmManager`、快捷操作与重启/时区重建 | ✅ 已发布 |
| **M5** | 智能视图与全局搜索 | 我的一天、计划内、重要、逾期、已完成、所有任务及多维全局搜索 | ✅ 已发布 |
| **M6** | 本地加密与 JSON 备份 | `SQLCipher + Keystore` 加密、明文自动迁移、SAF 校验 JSON 导出与合并/覆盖导入 | ✅ 已发布 |
| **M7** | 正式验收与 `v1.0.0` 发布 | 全量测试、签名 Release APK、GitHub Release `v1.0.0` | ✅ 已发布 |

## V1.1.0（体验精炼与核心能力升级）

| 模块 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.1-1** | 双向拖拽排序修复 | `DragReorderMath` 纯算法、稳定 Key 与锚点管理、边缘自动滚动与变高卡片对称换位 | ✅ 已完成 |
| **V1.1-2** | 全局快速新建与系统收集箱 | Room v3 (`MIGRATION_2_3`)、受保护系统「收集箱 › 待整理」、两级目的地选择、连续新建与跨清单移动 | ✅ 已完成 |
| **V1.1-3** | 重复提醒引擎 | `RecurrenceCalculator`（8 种模式 + 结束条件 + 防通知泛滥 + 跨时区/DST）、Task/Subtask UI 与 Schema v2 备份 | ✅ 已完成 |
| **V1.1-4** | Sage & Ivory UI 视觉重构 | `DesignTokens`、浅/深双套低疲劳设计体系、全面清除硬编码颜色与卡片边框统一 | ✅ 已完成 |
| **V1.1-5** | 应用图标与品牌识别升级 | 修复 `ic_launcher_monochrome.xml`、1024px 主图标、`ic_stat_monitum` 通知小图标与应用内 `MonitumBrandMark` | ✅ 已完成 |
| **V1.1-6** | Google Drive 加密云端备份 | System Google Account Chooser + GIS `drive.file`、AES-256-GCM + Keystore 缓存、WorkManager 自动备份与事务化恢复 | ✅ 已完成 |
| **V1.1-7** | 回归测试与 `v1.1.0` 发布 | 迁移/收集箱/重复提醒/Drive 端到端测试、文档同步、签名 APK 验收、CI 与 GitHub Release `v1.1.0` | ✅ 已发布 |

## V1.1.1（关键缺陷修复与图标精炼）

| 修复项 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.1.1-1** | Google Drive 授权与访问修复 | `DriveAuthState` 十态细分、`AuthorizationClient` PendingIntent 解析与 Scope 校验、401 单次刷新重试、目录存在性校验 | ✅ 已完成 |
| **V1.1.1-2** | 提醒通知与声音恢复 | `task_reminders_v2` / `due_date_reminders_v2` 显式响铃渠道、清理旧静音渠道、`onTaskScheduleEdited` 清空 `lastFiredAt`、权限横幅与「提醒诊断与测试」页 | ✅ 已完成 |
| **V1.1.1-3** | 应用图标 90% 比例微缩 | 保留 108×108 背景，`monitum_icon.svg`、`ic_launcher_foreground/monochrome` 与全套 PNG 主体图形统一等比缩放至 90% | ✅ 已发布 |

## V1.1.2（Google Drive OAuth 修复与 UI 精炼）

| 修复项 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.1.2-1** | Google Drive OAuth 修复 | GIS 直连免 `AccountManager` 阻塞、单次 `PendingIntent` `Channel`、`ApiException` 透传与诊断、`GET /drive/v3/files` HTTP 200 校验 | ✅ 已完成 |
| **V1.1.2-2** | 术语与语言布局统一 | 共享 `TerminologyCategorySection` 水平卡片 + `FlowRow` 选项行，附带边界测量 UI 测试 | ✅ 已完成 |
| **V1.1.2-3** | 应用桌面名称调整 | `values` & `values-en` `app_name` 改为 `Monitum`，保留 `com.monitum.app` | ✅ 已完成 |

## V1.5.0（智能数据保护、生物识别安全与 Material Design 3 多主题系统，合并原 V1.3 需求）

| 模块 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.5-1** | 事务化修订追踪底座 | Room v4 (`MIGRATION_3_4`)、`backup_sync_state` 与 `backup_outbox`、全写入链路同事务 `recordMutationInTx`、可备份偏好非递归回调 | ✅ 已完成 |
| **V1.5-2** | 事件驱动自动云端备份 | `CloudBackupCoordinator`（2.5s 防抖 / 15s 最大上限 / `Mutex` 单飞 / 并发修订竞争保护）、上传后远端核验、`14` 天每日历史智能留存、WorkManager 补传保底、数据保护总览与顶栏状态微标 | ✅ 已完成 |
| **V1.5-3** | 系统生物识别应用锁与隐私 | `AppLockManager` & `BiometricAuthController`、冷启动门禁 `AppLockOverlay`、切后台超时与 `PrivacyCoverOverlay`、有界单次外部豁免、可选 `FLAG_SECURE` 与锁屏通知细节隐藏、本机隔离 | ✅ 已完成 |
| **V1.5-4** | 五套精选 M3 主题体系 | `MonitumColorPalettes`（苔影/雾岩/石陶/灰紫/墨灰，浅深 10 组合 WCAG AA ≥ 4.5:1）、主题跟随状态徽标/通知色调、`ColorThemeScreen` 实时预览与取消/应用栏 | ✅ 已完成 |
| **V1.5-5** | 回归测试、视觉评估与发布 | 37 项单测 + 34 项模拟器仪器测试（含 `v1.1.2 → v1.5.0` 原地升级）、10 组合实机截屏评审、文档同步、签名发布 `v1.5.0` | ✅ 已完成 |

## V1.6.0（标准案件流程模板与整案复制）

| 模块 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.6-1** | 模板底座与 Room v5 | `workflow_templates`/`workflow_template_tasks`/`workflow_template_subtasks`、`MIGRATION_4_5`、`case_lists` 无耦合模板溯源字段、一次性 7 步默认模板初始化 | ✅ 已完成 |
| **V1.6-2** | 批量解析与原子生成引擎 | `WorkflowBatchParser`（多行/`→` 箭头解析、前缀清理、重名提示）、`applyWorkflowTemplateToNewCase` / `saveCaseAsWorkflowTemplate` / `duplicateCaseList` 单事务 + 单修订提交 | ✅ 已完成 |
| **V1.6-3** | Backup Schema v3 & UI | 模板全量云端同步与 v1/v2 向后兼容恢复；模板库与步骤拖拽编辑器、`CreateCaseSheet` 三合一建案面板与清单页反刍/复制菜单 | ✅ 已完成 |
| **V1.6-4** | 全量验证与 `v1.6.0` 发布 | `WorkflowBatchParserTest`、`MonitumMigrationV5Test`、Tests A–I 完整性测试、Compose UI 测试、`v1.5.0 → v1.6.0` 就地升级、签名发布 `v1.6.0` | ✅ 已完成 |

## V1.6.1（安全与可靠性加固）

| 修复项 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.6.1-1** | 存储与备份加密加固 | SQLCipher 明文库迁移路径收紧、备份信封 V2 AAD 绑定、异常中断下的可恢复性 | ✅ 已发布 |
| **V1.6.1-2** | Drive 与 AppLock 边界收口 | Drive HTTP 超时与错误分类、外部活动豁免票据严格有界单次消费、深链修复 | ✅ 已发布 |
| **V1.6.1-3** | Worker 闹钟派发 | 后台 Worker 补充闹钟派发路径、隐私默认值收紧、回归测试补齐 | ✅ 已发布 |

## V1.7.1（重复提醒重排修复与安装兼容性）

| 修复项 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.7.1-1** | 重复提醒锚点校正 | `RecurrenceCalculator` 锚点改为「实际对齐后的首次触发日」，修复 `WEEKLY` / `BIWEEKLY` / `MONTHLY` 起始日与目标星期不一致时的整周期偏移 | ✅ 已发布 |
| **V1.7.1-2** | 主周期与稍后提醒隔离 | `computePrimaryTrigger` / `computeSnoozeTrigger` 拆分、`snoozeReminderKey` 独立记录与 `distinctSnoozeRequestCode`、`cancelAlarm(requestCode, reminderId)` 精确 URI 取消 | ✅ 已发布 |
| **V1.7.1-3** | 落盘优先与差集重排 | 通知前先注册下一次闹钟、`reconcileAll` 差集清理避免空窗、`ReminderReconcileWorker` / `ReminderAlarmWorker` 三次指数退避重试 | ✅ 已发布 |
| **V1.7.1-4** | APK 安装兼容性与发布 | Release 显式启用 V2/V3 签名、`versionCode = 8` / `versionName = 1.7.1`、`RecurrenceCalculatorTest` 与 `RecurringReminderIntegrationTest` 增强、签名发布 `v1.7.1` | ✅ 已发布 |

## V1.7.2（完成后生成独立重复任务）

| 特性 | 名称 | 核心交付物 | 状态 |
|---|---|---|---|
| **V1.7.2-1** | 独立期次与原子完成 | 完成本期时在 Room 事务内创建新 ID 的下期任务/子任务，保留历史完成记录并幂等处理重复点击 | ✅ 已发布 |
| **V1.7.2-2** | 日期计算与提醒恢复 | 支持现有重复规则及结束条件；区分 Snooze 与系列计划；提交后落盘单期提醒并由 reconcile 恢复 | ✅ 已发布 |
| **V1.7.2-3** | Room 与备份迁移 | Room Schema v6 迁移旧重复闹钟状态；Backup Schema v4 保存系列字段并兼容历史 v1–v3 | ✅ 已发布 |
| **V1.7.2-4** | 验证与 Release | 覆盖真实数据库期次、子任务复制、通知完成、幂等性、事务回滚、迁移与 Release APK | ✅ 已发布 |

**发布记录（2026-12-16）**：`versionCode = 9` / `versionName = 1.7.2`，Release APK 经 `apksigner` 校验 V2/V3 签名均为 `true`，单元测试 `testDebugUnitTest` 通过，标签 `v1.7.2` 与 GitHub Release 已发布。
