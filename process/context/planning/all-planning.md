---
name: context:all-planning
description: "规划形态、OpenSpec 边界与改造方向路由 — the planning group entrypoint/router"
keywords: planning, 规划, plan, OpenSpec, SIMPLE, COMPLEX, Code RAG, TDD, roadmap
related: []
date: 09-12-26
---

# Planning Context

本文件是 agent-platform 的规划上下文入口。

在需要计划形态校准、规划约定、实施计划示例，或需要对照当前 spec 与路线图意向时，请在 `process/context/all-context.md` 之后读取本文件。

---

## Scope

本组保留通用规划说明：

- 覆盖示例计划形态、SIMPLE 与 COMPLEX 计划校准，以及不应放在 `process/context/` 根目录的长期规划参考。
- 不覆盖活跃实施计划、feature 报告或 backlog 条目；这些内容属于 `process/general-plans/` 或 `process/features/`。

结合仓库证据，本组具体覆盖：

- `openspec/config.yaml` 声明 `schema: spec-driven`，没有自定义 `context` 或 `rules`；`openspec/specs/` 有 8 份能力 spec：platform-foundation、identity-access-control、llm-gateway、workflow-engine、agent-runtime、skill-system、knowledge-base、work-management，每份都记录当前能力与边界（标题随能力命名，如“当前执行边界”“已知实现边界”）。
- `openspec/changes/archive/` 只有 `.gitkeep`，当前无活跃变更。
- `docs/code-rag/` 6 篇是规划/任务书而非运行时代码：AST 分块、图谱增强、混合检索，目标存储为独立 PostgreSQL + pgvector，明确禁止写入 `ai_platform` / MariaDB。
- `process/general-plans/{active,backlog,completed}/` 与 `process/features/` 下 10 个业务 feature 目录目前只有 `_GUIDE.md` 占位，没有已落盘的活跃实施计划。
- `README.md:21-57` 的六大模块与 `README.md:143-149` 的 MVP 边界：CodeExecutor 仅三种受控变换、AgentExecutor 复用 LLM 节点、apiKey 明文、工作流同步执行且 `runAsync` 预留。
- 用户侧已知方向，尚未落盘：类 JIRA 项目管理、类 Confluence 知识库、TDD 补齐、未来 Docker、外部项目 `ops-agent` 接入；这些不是仓库已实现的证据，规划时必须显式标注状态。

## Read When

在以下场景读取本入口：

- 使用 `generate-plan` 创建新计划。
- 判断工作应划分为 `SIMPLE` 还是 `COMPLEX`。
- 将活跃计划与仓库的示例计划形态进行对照。
- 需要确认 OpenSpec 当前基线、能力边界或是否已有活跃变更。
- 需要区分规划文档、Code RAG 任务书与运行时实现。
- 需要把用户口头方向转成计划，同时避免把“尚未落盘”写成现状。

## Quick Routing

本组暂无更深文档，入口即全部内容；计划形态校准直接读下列真实参考路径：

- 单会话计划形态参考：`.claude/skills/vc-generate-plan/references/example-simple-prd.md`。
- 复杂或多阶段计划形态参考：`.claude/skills/vc-generate-plan/references/example-complex-prd.md`。
- 规格基线：`openspec/config.yaml` 与 `openspec/specs/*/spec.md`；活跃变更先查 `openspec/changes/archive/`，目前只有 `.gitkeep`。
- Code RAG 规划：`docs/code-rag/README.md` 为总索引，按 `step1` 到 `step4` 顺序读取，附录看 `docs/code-rag/appendix-project-profile.md`。
- 计划落位：`process/general-plans/{active,backlog,completed}/_GUIDE.md` 与 `process/features/*/` 下的 `_GUIDE.md` 只是目录占位，不要当成已批准计划。
- 产品基线与 MVP 边界：`README.md:21-57`、`README.md:143-149`；TDD-first 规则见 `process/development-protocols/vc-system-behavior/07-plan.md:88` 与 `process/development-protocols/vc-system-behavior/09-execute.md:29`。

## Source Paths

- `.claude/skills/vc-generate-plan/references/example-simple-prd.md`：SIMPLE / 单会话计划形态参考。
- `.claude/skills/vc-generate-plan/references/example-complex-prd.md`：COMPLEX / 多阶段计划形态参考。
- `openspec/config.yaml`：仅声明 `schema: spec-driven`，自定义 context/rules 未启用。
- `openspec/specs/platform-foundation/spec.md`、`openspec/specs/identity-access-control/spec.md`、`openspec/specs/llm-gateway/spec.md`、`openspec/specs/workflow-engine/spec.md`、`openspec/specs/agent-runtime/spec.md`、`openspec/specs/skill-system/spec.md`、`openspec/specs/knowledge-base/spec.md`、`openspec/specs/work-management/spec.md`：8 份能力 spec，均记录当前行为与边界。
- `openspec/changes/archive/.gitkeep`：归档目录占位，无活跃变更。
- `docs/code-rag/README.md`：AST 分块 + 图谱增强 + 混合检索的总索引，明确运行时产物与 `ai_platform` / MariaDB 隔离。
- `docs/code-rag/step1-ast-chunking.md`、`docs/code-rag/step2-embedding.md`、`docs/code-rag/step3-vector-store.md`、`docs/code-rag/step4-hybrid-retrieval.md`、`docs/code-rag/appendix-project-profile.md`：Code RAG 分步任务书；`step3-vector-store.md` 仅局部提议 Docker + pgvector 端口 55432，尚未实现。
- `process/general-plans/active/_GUIDE.md`、`process/general-plans/backlog/_GUIDE.md`、`process/general-plans/completed/_GUIDE.md`：通用计划目录占位。
- `process/features/agent/_GUIDE.md`、`process/features/integrations/_GUIDE.md`、`process/features/knowledge/_GUIDE.md`、`process/features/llm-config/_GUIDE.md`、`process/features/project-management/_GUIDE.md`、`process/features/skill/_GUIDE.md`、`process/features/system-management/_GUIDE.md`、`process/features/wiki-docs/_GUIDE.md`、`process/features/work-management/_GUIDE.md`、`process/features/workflow/_GUIDE.md`：10 个业务 feature 目录的占位。
- `README.md:21-57`：系统管理、大模型配置中心、工作流编排、智能体、工作日志、AI 总结 + 邮件推送六大模块。
- `README.md:143-149`：MVP 边界，包含受控 CodeExecutor、AgentExecutor 复用 LLM、apiKey 明文、工作流同步执行与 `runAsync` 预留。
- `README.md:6`：与 `ops-agent` 相互独立、后续可通过 API 接入的意向。
- `process/development-protocols/vc-system-behavior/07-plan.md:88`：`vc-test-coverage-plan` 在起草阶段 REQUIRED，TDD-first。
- `process/development-protocols/vc-system-behavior/09-execute.md:29`：EXECUTE 阶段逐段按 TDD-first 执行。
- 用户侧已知方向，尚未落盘：类 JIRA 项目管理、类 Confluence 知识库、TDD 补齐、未来 Docker、`ops-agent` 外部项目接入；其中 Docker 仅见于 `docs/code-rag/step3-vector-store.md` 的局部提议，不能据此宣称平台已容器化。

## Update Triggers

Update this group when:

- the plan artifact contract changes
- `generate-plan` expects different plan sections or statuses
- the example plan shapes move, split, or become stale
- `openspec/config.yaml` 启用自定义 context/rules，或 spec 数量、能力边界、活跃变更状态变化
- Code RAG 任务书从规划变成运行时实现，或目标存储/隔离红线变化
- `process/general-plans/` 或 `process/features/` 从 `_GUIDE.md` 占位出现真实计划
- `README.md` 的模块清单或 MVP 边界变化
- 用户侧方向落盘为 spec、plan 或代码，需要从“尚未落盘”改写为已落盘事实
- 本组内容增长到需要拆分为更深文档时
