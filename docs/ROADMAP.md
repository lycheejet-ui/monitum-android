# MONITUM 开发路线图 (Milestones 0–7)

| 里程碑 | 名称 | 核心交付物 | 验收标准 |
|---|---|---|---|
| **M0** | 工程基建与文档 | Git/GitHub 私有仓库、PRD/架构/数据模型/决策文档、Gradle 工程骨架、GitHub Actions CI | `./gradlew assembleDebug testDebugUnitTest lintDebug` 通过 |
| **M1** | 四层数据模型与仓库层 | Room v1 四层实体、外键 RESTRICT 约束、DAO、DataStore 配置、`MonitumRepository` | CRUD、跨分组移动、非空分组禁删、软删除与重启持久化测试通过 |
| **M2** | 主界面、导航与引导 | 「墨蓝宣纸」MD3 主题、术语切换、首次启动引导、4 入口自适应导航、四层钻取 UI、拖拽排序 | 可无歧义完成四层导航、创建与排序，UI 测试通过 |
| **M3** | 案件流转工作流 | 整案一键跨分组迁移弹窗、归档/恢复、非空分组迁移删除引导、Snackbar 撤销与 30 天回收站 | 案件从 `待排期` 移至 `待开庭` 后所有子任务/提醒/状态完整保留 |
| **M4** | 提醒与通知引擎 | Room v2 (`MIGRATION_1_2`)、`ReminderManager`、`AlarmManager`、快捷操作、开机/时区重调与权限降级 | 精准/兜底提醒、完成/稍后提醒、重启恢复与迁移测试通过 |
| **M5** | 智能视图与全局搜索 | 我的一天（每日重置+建议）、计划内、重要、逾期、已完成、所有任务及多维全局搜索 | 6 大智能视图筛选准确，搜索显示原始层级并直达目标 |
| **M6** | 数据安全与备份恢复 | `SQLCipher + Keystore` 透明加密、明文自动迁移、SAF 版本化校验 JSON 导出与预览式合并/覆盖导入 | 真机/模拟器 DB 文件非明文 SQLite 头；篡改/孤儿 JSON 被拦截 |
| **M7** | 质量验收与正式发布 | 全量测试套件、真机/模拟器端到端回归、R8 签名 Release APK、GitHub Release `v1.0.0` | CI 全绿，签名 Release APK 可安装运行并完成全流程 |
