# agent-platform - All Context

Last updated: 2026-12-09

This file is the root context entrypoint for the repo.

Use it for two things:

1. quick routing to the right context pack or root file
2. broad architecture and repository understanding

Start here before loading deeper context files.

---

## Project Positioning and Direction

这是用户个人的项目：把 AI Agent 与软件项目周期管理结合起来，先做到自己用得顺手、把项目做好，将来再考虑产品化。单人维护，通用 Java 命名，以本机调试为主。

接下来的改造方向：

- **完善 RAG**：细节后定。
- **新做类 JIRA 项目管理**：Epic / Story / Task 三级 + Sprint + 看板 + 缺陷/需求区分 + issue 关联；独立于现有 `work_task` / `work_log`。
- **新做类 Confluence 知识库**：项目文档（PRD / 方案 / 会议纪要）+ 代码文档；人工输入 + AST 生成；结构化入库，大文件以附件文件管理；与现有 `kb_*` 知识库分开存储，RAG 后续作为单独输入。
- **外部项目接入**：先预留菜单外链，底层留 API 与 MCP 接口；首个接入是用户自己的前端项目。
- **TDD 驱动补齐前后端单元测试**：后端 JUnit5 + Mockito，前端 Vitest + Vue Test Utils（依赖尚未安装）。
- **Docker**：等主体开发完成后再加。

---

## How This File Works (the `all-*.md` Convention)

Every `process/context/` directory has one `all-*.md` entrypoint that acts as an attachable quick router for that domain. This root file (`all-context.md`) is the top-level router. Context groups each have their own `all-{group}.md` entrypoint.

**The pattern:**

```
process/context/
  all-context.md                      <-- THIS FILE: root router
  planning/
    all-planning.md                   <-- group router for planning
    example-simple-prd.md             <-- deep doc within the group
    example-complex-prd.md            <-- deep doc within the group
  tests/
    all-tests.md                      <-- group router for tests
    debugging-and-pitfalls.md         <-- deep doc within the group
    e2e-tests.md                      <-- deep doc within the group
  database/
    all-database.md                   <-- group router for database
    schema-guide.md                   <-- deep doc within the group
    migration-procedures.md           <-- deep doc within the group
```

**How agents use it:**

1. Agent reads `all-context.md` first (this file)
2. Finds the relevant context group from the routing tables below
3. Reads that group's `all-{group}.md` entrypoint
4. Only then loads the specific deep doc needed

This layered routing keeps context windows small. Never load the whole `process/context/` tree.

**What each `all-{group}.md` must contain:**

- Scope (what the group covers and does NOT cover)
- Read-when rules (when an agent should load this group)
- Quick procedures or decision rules
- Source paths (list of deeper docs in the group)
- Update triggers (when to refresh this group's content)
- Routing to deeper docs within the group

---

## Quick Start

For most substantial tasks:

1. read this file first
2. choose the smallest relevant root file or context group from the tables below
3. only then load deeper files

---

## Current Root Entry Points

<!-- The two tables below (Root Entry Points + Context Groups) are GENERATED from each
     context doc's frontmatter by `discover-context.mjs --emit-routing`. Do NOT hand-edit
     between the GENERATED markers — your edits will be overwritten on the next rebuild.
     To change a row, edit the owning doc's frontmatter (description / keywords) and re-emit.
     `--check-routing` fails lint if this block drifts from the frontmatter on disk. -->

<!-- GENERATED:routing -->
| File | Read when |
|---|---|
| `process/context/all-context.md` | any substantial planning, research, review, or implementation task |
| `process/context/auth/all-auth.md` | 登录、JWT 鉴权、按钮权限与前端令牌处理 — the auth group entrypoint/router |
| `process/context/database/all-database.md` | 数据库连接、SQL 迁移与查询约定 — the database group entrypoint/router |
| `process/context/planning/all-planning.md` | 规划形态、OpenSpec 边界与改造方向路由 — the planning group entrypoint/router |
| `process/context/tests/all-tests.md` | 单元测试约定、TDD 流程与测试命令 — the tests group entrypoint/router |
| `process/context/uxui/all-uxui.md` | 前端依赖、页面布局、动态路由与渲染约定 — the uxui group entrypoint/router |

## Current Context Groups

| Group | Entry point | Scope |
|---|---|---|
| `auth/` | `process/context/auth/all-auth.md` | 登录、JWT 鉴权、按钮权限与前端令牌处理 — the auth group entrypoint/router |
| `database/` | `process/context/database/all-database.md` | 数据库连接、SQL 迁移与查询约定 — the database group entrypoint/router |
| `planning/` | `process/context/planning/all-planning.md` | 规划形态、OpenSpec 边界与改造方向路由 — the planning group entrypoint/router |
| `tests/` | `process/context/tests/all-tests.md` | 单元测试约定、TDD 流程与测试命令 — the tests group entrypoint/router |
| `uxui/` | `process/context/uxui/all-uxui.md` | 前端依赖、页面布局、动态路由与渲染约定 — the uxui group entrypoint/router |
<!-- /GENERATED:routing -->

## Context Groups on Disk

The GENERATED table above is emitted by script from frontmatter. The groups that actually exist under `process/context/` are:

- `planning/` — `all-planning.md` — planning / PRD conventions.
- `tests/` — `all-tests.md` — 已填入真实测试现状、TDD 约定与前后端命令；测试代码本身仍待从零补齐。
- `database/` — `all-database.md` — schema and database conventions.
- `auth/` — `all-auth.md` — authentication and authorization conventions.
- `uxui/` — `all-uxui.md` — UI/UX conventions.

---

## Task Routing Table

The "Load first" column always starts with `all-context.md`. The "Then load" column points to the group entrypoint, then optionally a deep doc.

| If the task involves... | Start with |
|---|---|
| architecture or stack questions | this file (`process/context/all-context.md`) |
| testing or verification | `process/context/all-context.md`, then `process/context/tests/all-tests.md` |
| creating a new plan | `process/context/all-context.md`, then `process/context/planning/all-planning.md` |
| database / schema / migration work | `process/context/all-context.md`, then `process/context/database/all-database.md` |
| auth / permission / JWT work | `process/context/all-context.md`, then `process/context/auth/all-auth.md` |
| UI / UX / frontend work | `process/context/all-context.md`, then `process/context/uxui/all-uxui.md` |
| context maintenance | `process/context/all-context.md`, then run `audit-context` after edits |

## Context Group Lifecycle

Context groups are durable knowledge domains, not feature folders.

Create a group when:

- a topic has 3+ durable docs
- a single doc exceeds roughly 800 lines with separable subtopics
- multiple agents repeatedly need only one slice of a large context file
- the topic maps to a stable operational domain (tests, infra, database, auth, UI, workflows, etc.)

Do not create a group when:

- the content is a temporary report
- the content is a plan or execution artifact
- the topic is feature-specific and belongs in `process/features/...`

Move or split one group at a time. Use `all-{group}.md` entrypoints. Run the `audit-context` skill after every context organization change.

## Naming Convention

There are no `README.md` files inside `process/context/`.

Canonical entrypoints use `all-*.md`:

- root: `process/context/all-context.md`
- group: `process/context/{group}/all-{group}.md`

Each `all-{group}.md` file should act as the attachable quick router for that domain:

- tell the agent what the group covers
- give quick procedures and decision rules
- route to smaller deeper files

## Context Update Protocol

When durable project knowledge changes:

1. update the smallest relevant context file
2. update this file if routing, ownership, naming, or groups changed
3. update the owning `all-{group}.md` entrypoint when a group exists
4. run `audit-context`

---

## Repository Structure

```
agent-platform/
  server/                 Maven 单模块
    pom.xml
    src/main/java/com/aip/platform/
      PlatformApplication.java
      common/ config/ security/ system/ llm/ workflow/ agent/ knowledge/ skill/ work/
    src/main/resources/
      application.yml     唯一配置文件（spring.profiles.active=dev）
    src/test/             空
    data/
      knowledge/ skills/  本地文件存储
  web/                    npm 构建单元
    package.json package-lock.json vite.config.js index.html jsconfig.json
    .env.development .env.production
    src/
      api/ router/ stores/ utils/ layout/ views/ styles/
      main.js App.vue permission.js settings.js
  sql/                    8 个脚本
    schema.sql            27 张基础表 + 演示数据
    init-permissions.sql
    knowledge.sql
    skill-module.sql
    skill-script.sql
    skill-file.sql
    fix-menu-20260930.sql
    fix-audit-columns-20261007.sql
  docs/
    README 风格文档
    code-rag/             6 篇：README、step1-ast-chunking、step2-embedding、step3-vector-store、
                          step4-hybrid-retrieval、appendix-project-profile
    images/
  openspec/
    config.yaml           schema: spec-driven
    specs/                8 份能力 spec
    changes/archive/
  process/
    context/              this context system
    development-protocols/
    features/             10 个 feature 目录
    general-plans/
  data/                   仅 .DS_Store
```

## Technology Stack

**后端**

- Spring Boot 3.2.5, Java 17
- MyBatis-Plus 3.5.7
- jjwt 0.12.6
- Hutool 5.8.27
- Apache POI 5.2.5, PDFBox 2.0.30
- MySQL connector-j（runtime）
- MySQL 5.7+ / MariaDB 10.6+（已在 MariaDB 11.8 验证）

**前端**

- Vue ~3.4.38, Vue Router ~4.4.5, Pinia ~2.1.7, Element Plus ~2.7.8
- Vite ^5.4.0, @vitejs/plugin-vue ^5.1.0, sass 1.77.8, axios ^1.7.0
- @vue-flow/core ^1.41.0, echarts ^5.5.0
- markdown-it ^14.1.0, highlight.js ^11.9.0, dayjs ^1.11.11, js-cookie ^3.0.5
- Node >=18（本机 v24.22.3）

**构建与集成**

- 包管理器：npm。无 npm workspaces：`server/` 与 `web/` 是两个独立构建单元。
- LLM：OpenAI 兼容协议。

## Key Patterns and Conventions

**后端分层**：根包 `com.aip.platform.*`，10 个业务域包 `common` / `config` / `security` / `system` / `llm` / `workflow` / `agent` / `knowledge` / `skill` / `work`。每域按 `entity` / `dto|vo` / `mapper` / `service` / `impl` / `controller` 分层；接口 `I*Service`、实现 `*ServiceImpl`、映射器 `*Mapper`、控制器 `*Controller`；实体用 `@TableName("snake_case")`。无 mapper XML，复杂 SQL 用 `@Select("<script>")` 注解。

**统一响应与分页**：`R<T>{code,msg,data}`（200 / 500 / 401 / 403）；`PageQuery` / `PageResult`，`pageNum` / `pageSize` ≤ 0 表示不分页，返回 `rows` / `total` / `pageNum` / `pageSize` / `totalPages`。

**异常**：`BusinessException` + `GlobalExceptionHandler`。

**权限**：写操作 `@PreAuthorize("@permissionChecker.has('域:资源:动作')")`，超管放行。数据权限五种 `data_scope`（1 ALL / 2 CUSTOM / 3 DEPT / 4 DEPT_AND_CHILD / 5 SELF）由 `SysUserServiceImpl.buildDataScope()` 回填，Mapper SQL 片段过滤。逻辑删除 0 / 2，`BaseEntity` 审计字段自动填充。

**前端分层**：`api` / `router` / `stores` / `utils` / `layout` / `views` / `styles`；`@` → `./src`；页面统一 `xxx/index.vue`；Pinia 三个 store；`axios` 的 `request.js` 注入 Bearer token 并统一处理 401；`permission.js` 路由守卫 + 后端 `/api/auth/routers` 动态注入路由（`import.meta.glob` 映射 component 字符串）。写操作权限在后端，前端未做按钮级指令；Markdown 渲染统一 `markdown-it` + `html:false` + `escapeHtml`。

**测试约定**：TDD；后端 JUnit5 + Mockito，前端 Vitest + Vue Test Utils（依赖尚未安装）。

## Environment and Configuration

**配置文件**：唯一配置文件 `server/src/main/resources/application.yml`（`spring.profiles.active=dev`）。

**配置项（仅名称，禁止口令/密钥值）**

- 服务：`server.port`
- 数据源：`spring.datasource.{url,username,password,driver-class-name}`、`spring.datasource.hikari.*`
- 邮件：`spring.mail.{host,port,username,password,protocol}`（MAIL_USERNAME / MAIL_PASSWORD 占位符）
- JWT：`platform.jwt.{secret,expire-minutes,header}`
- 安全：`platform.security.permit-paths`
- 上传：`platform.upload.path`
- 技能：`platform.skill.dir`、`platform.skill.python.{enabled,command,default-timeout-sec,max-timeout-sec,max-output-chars,work-dir,max-tool-rounds}`
- 知识：`platform.knowledge.{dir,recall-limit,rerank-limit,keyword-weight,vector-weight,embed-batch-max}`

**前端环境变量名**：`VITE_PROXY_TARGET`、`VITE_PORT`、`VITE_APP_BASE_API`。

**本地存储路径**：`./uploads`、`./data/skills`、`./data/knowledge`。

## Integration Points

- **LLM**：`LlmClient` 基于 JDK HttpClient，同步 `chat` + SSE `stream`，自动补 `/chat/completions`，调用写 `llm_call_log`；`EmbeddingClient` 调用 `/embeddings`。
- **知识库检索**：`KnowledgeSearchServiceImpl` — LIKE 粗召回 200 → 内存打分 → 向量重排 40 → 阈值过滤。
- **工作流**：`WorkflowEngine` 支持 DAG、环路保护（`maxSteps` = 节点数 × 3 + 20）、`runAsync` 预留；`workflow/engine/executor/` 下有 8 类节点执行器。
- **Python 脚本执行**：`PythonScriptExecutor` 通过 `ProcessBuilder` 调 `python3`，注入 `SKILL_PARAMS` / `SKILL_DIR` 环境变量，超时强杀、输出截断、路径穿越校验。
- **邮件**：`MailService`，`sys.mail.*` 优先；465 走 SMTPS，否则 STARTTLS。
- **HTTP 执行器**：`HttpExecutor` 支持任意 URL + 变量渲染 + 跟随重定向，30s 超时。

## Known Technical Debt

- **巨型类**：`AgentServiceImpl` 905 行、`SkillFileService` 647、`SummaryServiceImpl` 642、`SkillScriptServiceImpl` 629、`SkillController` 495、`SkillImportServiceImpl` 484、`WorkflowEngine` 459、`LlmClient` 400。
- `AgentExecutor` 为 MVP 占位，未真正按 `agentId` 装配；`CodeExecutor` 仅支持 template / jsonPath / join。
- **密钥明文**：JWT secret、DB password、LLM apiKey、`sys.mail.password`。
- 向量检索在内存完成（JSON float 数组存 MySQL）。
- `spring-boot-starter-webflux` 已声明，但 `LlmClient` 用 JDK HttpClient，`llmWebClient` Bean 无人使用。
- 零测试。
- 放行路径两处不一致：`SecurityConfig` 的 `PERMIT_URLS` 含 `/api/ping`，`application.yml` 的 `permit-paths` 含 `/api/auth/register` 且未被读取。
- `platform.upload.path` 对应的 `./uploads` 目录当前不存在。
- README 称 `KnowledgeExecutor` 静态注入已过时（代码已接入检索）。

## Source References

- `README.md` — 项目定位、功能清单、目录结构、接口约定与 MVP 边界。
- `server/pom.xml`、`server/src/main/resources/application.yml` — 后端依赖版本与全部运行时配置。
- `server/src/main/java/com/aip/platform/` — 10 个业务域的源码事实来源。
- `web/package.json`、`web/vite.config.js`、`web/src/` — 前端依赖、代理与源码事实来源。
- `sql/` — 建表、权限初始化与增量迁移脚本。
- `openspec/specs/` — 8 份能力基线规格，含明确的当前边界章节。
- `docs/code-rag/` — 规划中的独立代码 RAG 系统任务书。
- `process/context/{auth,database,uxui,planning,tests}/all-*.md` — 各上下文组的深入入口。

## Open Questions

- RAG 完善的具体范围与依赖尚未确定，用户明确表示后续再详聊。
- 类 JIRA 的 Epic/Story/Task、Sprint、看板等具体数据模型与接口形态尚未落盘。
- 类 Confluence 的 AST 生成链路与大文件附件存储方案尚未选型。
- 外部项目接入的 API/MCP 接口契约与首个前端项目的接入细节尚未定义。
- Docker 部署配置约定在主体开发基本完成后再补。

## Scan Metadata

- Generated: 2026-12-09
- Repo HEAD (git rev-parse HEAD): 48529e22dc4d4127be936907d619cdf94585d6d5
- Mode: fresh
- Package manager: npm
