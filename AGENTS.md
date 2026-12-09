# SolidPlayer 项目永久记忆与工作约束

> 本文件位于仓库根目录，供 AI 编程助手跨会话自动加载。工程详细设计、UI 规范与避坑清单以 [`docs/`](./docs/README.md) 为单一事实来源（SSOT）。

## 一、版本迭代与 Git 提交硬性约定

1. **每次迭代版本号，必须提交一次本地 Git 仓库**：
   - 凡递增 `app/build.gradle.kts` 中的 `versionName` 或 `versionCode`（包括执行 `scripts/build-release-and-publish.ps1` 自动递增版本号并构建发版），发版完成后**必须完成一次本地 Git 提交**，确保每个版本号在本地 Git 历史中均有明确对应的 commit。
   - 递增版本号时，须同步在 `docs/CHANGELOG.md` 补齐该版本的变更摘要（若核心特性变化，同步更新根目录 `README.md`）。
2. **提交前安全与清洁检查**：
   - 提交前确认工作区无临时文件（`.workbuddy/`、`*.log` 等未污染仓库）。
   - **严禁提交密钥与本机配置文件**：`keystore.properties`、`*.jks`、`*.keystore`、`local.properties` 必须保持未追踪状态（`.gitignore` 已排除）。
3. **Commit Message 与编码规范**：
   - 中文 commit message 采用 `<type>: <简明描述>` 或 `<type>(<scope>): <简明描述>`（常用 type：`feat` / `fix` / `refactor` / `docs` / `chore` / `build` / `test`）。
   - 本机 Windows PowerShell 5.1 下直接传 `-m "中文"` 易出现编码问题或 BOM 污染；提交中文 message 时应先写为 **UTF-8（无 BOM）** 纯文本文件，再通过 `git -c i18n.commitEncoding=utf-8 commit -F "<msg文件>"` 提交。

## 二、本地工具链与构建速查

- **Git 可执行文件**：`E:\study\Git\cmd\git.exe`（系统 `PATH` 未配置 `git` 时直接使用此路径）
- **JDK 17**：`$env:JAVA_HOME = 'E:\study\jdk17'`（路径禁止包含空格）
- **Gradle 离线缓存**：`$env:GRADLE_USER_HOME = 'E:\0files\gradle-home'`，日常构建与单测附带 `--offline`（`.\gradlew.bat test --offline`）
- **发版脚本约束**：`scripts/build-release-and-publish.ps1` **必须保持 UTF-8 with BOM**，否则 Windows PowerShell 5.1 按 ANSI 读取中文注释会报错；除批处理外，其余文本文件保持 **LF** 换行（见 `.gitattributes`）。
- **目标架构锁定 `arm64-v8a`**：因项目已引入原生 `libass`（`ass-media`），`app/build.gradle.kts` 通过 `defaultConfig.ndk.abiFilters` 锁定以后**只打包 `arm64-v8a`**（输出仍为标准 `app-release.apk`）。后续发版、升级依赖或调整构建配置时须保持仅打包 `arm64-v8a`，不再打全架构通用包，也不要叠加 `splits.abi`。

## 三、文档单一事实来源（SSOT）索引

- [`docs/README.md`](./docs/README.md)：文档导航与变更联动对照表
- [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md)：现行系统架构与核心设计（`§1`–`§14`）
- [`docs/DESIGN_SPEC.md`](./docs/DESIGN_SPEC.md)：Material 3 & M3E UI 设计规范
- [`docs/DEVELOPMENT.md`](./docs/DEVELOPMENT.md)：构建、发版流程、单测基线与工程避坑清单
- [`docs/MAINTENANCE.md`](./docs/MAINTENANCE.md)：长期维护规划、技术债清单与发版 SOP
- [`docs/CHANGELOG.md`](./docs/CHANGELOG.md)：完整版本变更日志
