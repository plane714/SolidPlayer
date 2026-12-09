# SolidPlayer 文档中心

> 所有工程设计、UI 规范、开发避坑、长期维护规划与版本记录均统一收口于 `docs/` 目录，遵循**单一事实来源（SSOT）**原则。
>
> 当前基线版本：`0.5.20`（`versionCode = 31`）｜ 最后核对：2026-12-09

---

## 文档导航

| 文档 | 职责（唯一事实来源） | 适用场景 |
|---|---|---|
| [`ARCHITECTURE.md`](./ARCHITECTURE.md) | **现行系统架构与核心设计**（保留 `§1`–`§14` 与附录编号，与源码注释一一对应） | 理解模块依赖、弹弹play 协议、DB v4、自研弹幕引擎、播放门控、媒体库扫描与六道节流机制 |
| [`DESIGN_SPEC.md`](./DESIGN_SPEC.md) | **UI 与主题设计规范（M3 & M3E）** | 新增或修改页面/组件、核查 `material3 1.4.0` 公开 API 边界、遵守 UI 性能与视觉不变量 |
| [`DEVELOPMENT.md`](./DEVELOPMENT.md) | **构建、发布、测试与工程避坑指南** | 离线构建命令、固定签名发版、单测回归、查阅经过实测验证的 Compose / Media3 / Room / 手势踩坑清单 |
| [`MAINTENANCE.md`](./MAINTENANCE.md) | **长期维护规划与技术债路线图** | 清理技术债、评估架构拆分与依赖升级、执行发版与文档同步 SOP、规划后续功能迭代 |
| [`CHANGELOG.md`](./CHANGELOG.md) | **完整版本变更日志** | 查看各版本发布记录与早期 P0–P10 演进里程碑 |

仓库根目录保留 AI 永久记忆规则 [`AGENTS.md`](../AGENTS.md)，以及面向外部读者与 Git 首页的 [`README.md`](../README.md) 和 [`LICENSE`](../LICENSE)。

---

## 文档维护纪律（防止文档再度失真）

过去文档的主要问题是**把每次改动流水账持续追加到架构文档末尾**，导致前后章节互相推翻、文档膨胀至 3,000+ 行。长期维护须遵守以下分工：

1. **架构文档只写「当前真实生效」的设计**：新改动推翻旧方案时，**直接原地更新** `ARCHITECTURE.md` 对应章节，不再在文末无限追加编号章节；历史演进记录统一归档到 `CHANGELOG.md`。
2. **源码注释中的 `§1`–`§14` 编号保持稳定**：调整 `ARCHITECTURE.md` 内容时尽量保留 `§1`–`§14` 一级编号，避免大面积注释悬空。
3. **变更联动对照表**：

| 代码变更类型 | 必须同步更新的文档 |
|---|---|
| 模块结构、DB Migration、API 协议、弹幕/识别/播放核心链路变化 | `ARCHITECTURE.md` + `CHANGELOG.md` |
| 主题令牌、共享组件、UI 交互规范或 M3E 依赖变化 | `DESIGN_SPEC.md` + `CHANGELOG.md` |
| 构建参数、Gradle/AGP/JDK 约束、发布脚本或新发现的隐蔽踩坑 | `DEVELOPMENT.md` |
| 清理技术债、引入新待办或调整架构路线 | `MAINTENANCE.md` |
| 每次递增 `versionName` / `versionCode` 发布新版本 | `CHANGELOG.md`（若核心特性变化，同步更新根 `README.md`），**并必须提交一次本地 Git 仓库** |
