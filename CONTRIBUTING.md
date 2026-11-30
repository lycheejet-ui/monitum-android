# 参与贡献与开发规范

## 分支策略

- `main`：稳定主分支，所有里程碑通过构建、单元测试、Lint 及验收测试后合并入 `main`。
- `feature/*`：新功能分支。
- `fix/*`：缺陷修复分支。

## 提交规范

使用 Conventional Commits 格式：

- `feat(scope): ...` — 新功能
- `fix(scope): ...` — 修复问题
- `docs(scope): ...` — 文档更新
- `test(scope): ...` — 测试补充
- `chore(scope): ...` — 构建、依赖或工程配置

## 本地环境要求

- JDK 17（构建项目必须使用 JDK 17，不要使用 Java 8 或不兼容的高版本 JBR）
- Android SDK Platform 35 & Build-Tools 35.0.0
- 最低支持系统：Android 8.0 (API 26)

## 安全红线

- 严禁向仓库提交任何 `*.jks`、`*.keystore`、`keystore.properties`、`local.properties` 或包含个人/案件数据的 `*.db` / `*.json` 备份文件。
- 严禁在 Logcat 日志中输出敏感案件标题、描述、备注或子任务内容。
