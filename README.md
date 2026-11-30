# MONITUM — Android 个人任务与案件管理系统

> **Remember Every Commitment.**

MONITUM 是一款原生 Android 任务管理、日程提醒与法律案件流程管理应用，采用 **Jetpack Compose + Material Design 3** 构建，基于严格的 **四层任务结构（分组 → 清单 → 任务 → 子任务）**，并坚持 **离线优先（Offline-First）** 与 **本地加密存储**。

## 核心特性

- **四层任务层级**：`分组 (Group)` → `清单/案件 (List)` → `任务 (Task)` → `子任务 (Subtask)`。支持整案跨分组原子化迁移（原地更新外键与排序权重），完整保留所有任务、子任务、截止日期、提醒时间与完成状态。
- **双语与双术语风格**：主界面采用简体中文（内建英文 `values-en` 与应用内语言切换），支持在「通用（分组/清单/任务/子任务）」与「律政（阶段/案件/任务/步骤）」术语之间自由切换。
- **首次启动场景引导**：提供「法律案件工作流（含示例案件可选）」「通用项目管理」「空白开始」三种开箱模板。
- **完整流转与防误删保护**：数据库层 `FOREIGN KEY RESTRICT` 禁止级联误删，禁止直接删除非空分组（强制引导迁移后删除）；清单/任务/子任务支持软删除、即时 Snackbar 撤销与 30 天回收站；归档自动暂停提醒并保留原始完成状态。
- **六大智能视图与全局搜索**：支持「我的一天（每日重置+今日建议）」「计划内（按日期分桶）」「重要」「逾期（含子步骤逾期角标）」「已完成」「所有任务」，以及覆盖全部四层文本与备注的多维度全局搜索筛选。
- **可靠本地提醒引擎**：基于 `AlarmManager` 与 `WorkManager`，支持截止日默认 09:00 通知、精准时刻提醒、子任务独立提醒与深链高亮、通知栏「完成 / 稍后提醒」快捷操作、开机与时区变更自动恢复及权限降级透明提示。
- **数据安全与备份**：`SQLCipher 4.20.0` + `Android Keystore (AES-256-GCM)` 默认透明数据库加密（含历史明文库启动自动迁入）；支持带版本号与 SHA-256 校验的标准 JSON 导出与预览确认式合并/覆盖恢复。

## 技术规格

- **Application ID**：`com.monitum.app`
- **版本**：`1.0.0` (`versionCode = 1`)
- **SDK**：`minSdk = 26` · `targetSdk = 35` · `compileSdk = 36`
- **技术栈**：Kotlin `2.3.0` · Jetpack Compose (Material Design 3) · Room `2.7.0` (KSP) · SQLCipher `4.20.0` · DataStore Preferences · WorkManager · Navigation Compose · Kotlinx Serialization

## 文档索引

- [docs/PRD.md](docs/PRD.md) — 产品需求规格说明书
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 系统架构与模块划分
- [docs/DATA_MODEL.md](docs/DATA_MODEL.md) — 四层实体关系图、SQL Schema 与迁移策略
- [docs/ROADMAP.md](docs/ROADMAP.md) — 里程碑路线图（M0–M7 已全部完成）
- [docs/DECISIONS.md](docs/DECISIONS.md) — 关键工程决策记录（ADR-001 ~ ADR-010）

## 构建、测试与签名发布

### 1. 环境准备

需使用 **JDK 17** 与 Android SDK（含 Platform 36）：

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=$HOME/Library/Android/sdk
```

### 2. 构建 Debug APK 与运行验证

```bash
# 构建 Debug APK
./gradlew assembleDebug

# 运行本地单元测试
./gradlew testDebugUnitTest

# 运行 Android Lint
./gradlew lintDebug

# 在已连接的模拟器/真机上运行全量仪器测试（数据库、迁移、加密、工作流、智能视图、Compose UI）
./gradlew connectedDebugAndroidTest
```

### 3. 构建签名 Release APK

1. 在仓库外生成密钥库（例如 `~/.config/monitum/monitum-release.jks`）：

```bash
keytool -genkeypair -v \
  -keystore ~/.config/monitum/monitum-release.jks \
  -alias monitum_release -keyalg RSA -keysize 2048 -validity 10000
```

2. 在仓库根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，严禁提交）：

```properties
storeFile=/Users/<your-user>/.config/monitum/monitum-release.jks
storePassword=<your-store-password>
keyAlias=monitum_release
keyPassword=<your-key-password>
```

3. 构建 R8 混淆压缩与签名版 Release APK：

```bash
./gradlew assembleRelease
# 产物位于 app/build/outputs/apk/release/app-release.apk
```

### 4. 安装 APK 到设备

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

或从 GitHub Releases 下载 `monitum-v1.0.0-release.apk` 直接侧载安装。

> 详细贡献与安全规范请见 [CONTRIBUTING.md](CONTRIBUTING.md)。
