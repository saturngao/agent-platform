---
name: context:all-tests
description: "单元测试约定、TDD 流程与测试命令 — the tests group entrypoint/router"
keywords: tests, testing, 测试, 单元测试, TDD, JUnit, Mockito, Vitest, 测试命令
related: []
date: 09-12-26
---

# agent-platform - All Tests

Last updated: 2026-12-10 (real scan)

Attach this file first when the task involves testing, verification, or test debugging.

This is the fast operator guide for the testing surface:

- which runner to use
- what command to start with
- how to quickly debug common failures
- which deeper file to read next

Do not load the whole `process/context/tests/` folder by default. Start here, then drill down.

---

## How This File Works

This is the `all-tests.md` entrypoint for the `tests/` context group. It follows the `all-*.md` routing convention:

1. Agents read `all-context.md` first and get routed here for testing tasks
2. This file gives quick decision rules and commands
3. For deeper details, agents follow the routing table below to specific docs

As the project grows, add deeper docs to this group (e.g., `e2e-tests.md`, `debugging-and-pitfalls.md`) and add routing entries below. This file stays the fast-start entrypoint. Today no deeper test docs exist; this file contains the full fast-start map.

---

## What This Covers

- current test-suite status from a real scan
- user-confirmed testing conventions
- backend and frontend unit-test runner selection
- quick commands by package
- backend and frontend unit-test priority targets
- fast debugging procedures and real coupling obstacles
- current testing gaps worth remembering

## Read This When

Use this file when you need to:

- add tests from zero under TDD
- run tests after implementation
- decide between test runners
- debug failing tests
- avoid known environment and mocking traps

## Quick Routing

| If you need... | Read next |
|---|---|
| user conventions and current status | `Project Testing Conventions` and `Current Status` in this file |
| runner decision | `Quick Decision Guide` in this file |
| exact commands and frontend prerequisites | `Commands` in this file |
| backend unit-test targets | `Backend Unit Test Targets` in this file |
| frontend unit-test targets | `Frontend Unit Test Targets` in this file |
| mocking, DB, security, SSE, filesystem, or frontend environment blockers | `Debugging Quick Reference` in this file |
| missing test infrastructure | `Known Gaps` in this file |

No deeper test docs exist yet. Add rows here when `process/context/tests/` gains dedicated docs.

## Project Testing Conventions

- 用户约定：采用 TDD（测试驱动开发）。
- 用户约定：从零补齐前后端单元测试。
- 后端：JUnit 5 + Mockito。
- 前端：Vitest + Vue Test Utils。
- 维护形态：单人维护。
- 当前不设 e2e/浏览器测试路线；先把工具函数、服务逻辑与组件的单元测试补齐。

## Current Status

- 已建立测试基线：`server/src/test/` 下 6 个 Java 测试类，共 27 个 JUnit 5 测试，全部通过。
- 后端首批覆盖 `SimpleConditionEvaluator`、`VectorUtil`、`MiniMarkdown`、`TextSplitter`、`KeywordTokenizer`、`WorkflowContext`；均直接构造或使用 Mockito，不启动 Spring 上下文。
- `web/src` 下 2 个 `*.test.js`，共 15 个 Vitest 测试，全部通过。
- Vitest 配置位于 `web/vitest.config.js`，setup 文件 `web/src/test/setup.js` 在每个用例后清理 localStorage、sessionStorage 与 Cookie。
- `@vue/test-utils` 已安装，但首批前端测试只覆盖工具函数，组件测试尚未新增。
- 无 CI（`.github` / `.circleci` / `.gitlab-ci` 均不存在）。
- 无 `application-test.yml`（当前纯逻辑测试不需要）。
- 后端 `spring-boot-starter-test` 已在 `server/pom.xml:128-132`（`scope=test`，版本由 parent 3.2.5 管理，传递引入 JUnit Jupiter 5 + Mockito 5 + AssertJ + Spring Test）。
- surefire/failsafe 未显式配置但 parent 默认绑定 test 阶段，故 `mvn test` 可直接工作。
- 单模块，无 surefire/failsafe 自定义。

## Quick Decision Guide

### Use JUnit 5 + Mockito when

- the change is in backend pure logic, service logic, or classes that can be constructed directly
- the test needs Mockito static mock for static security/context helpers
- the target is a plain POJO utility that does not require a Spring context

### Use Vitest + Vue Test Utils when

- the change is in frontend utility functions or Vue components
- the test needs jsdom-like DOM APIs, Cookie/localStorage setup, or Vue ref reactivity
- the target is frontend-side pure logic with mocked API/router/Element Plus dependencies

### Do not add e2e/browser tests for now

- 无 e2e/浏览器测试
- do not introduce Playwright or browser automation unless the user explicitly changes the convention

## Default Verification Order

Unless the task clearly needs a different path:

1. follow TDD: write the failing unit test first, then implement the smallest change to make it pass
2. run the narrowest automated test first
3. use backend JUnit 5 tests for server logic; avoid Spring context unless explicitly required
4. use frontend Vitest tests for utilities and components
5. do not rely on browser or e2e tests because none exist in this project

## Commands

Backend commands run from `server/`:

| Package | Runner | Command | Notes |
|---|---|---|---|
| `server` | Maven Surefire / JUnit 5 | `mvn test` | full backend unit-test suite |
| `server` | Maven Surefire / JUnit 5 | `mvn -Dtest=SimpleConditionEvaluatorTest test` | single backend test class |
| `server` | Maven Surefire / JUnit 5 | `mvn -Dtest=SimpleConditionEvaluatorTest#matches test` | single backend test method |

Frontend devDependencies are installed and `web/package-lock.json` is updated:

- `vitest@2.1.9`
- `@vue/test-utils@2.6.0`
- `jsdom@25.0.1`

Actual `web/package.json` scripts:

```json
{
  "test": "vitest run",
  "test:watch": "vitest",
  "test:coverage": "vitest run --coverage"
}
```

`test:coverage` is declared but `@vitest/coverage-v8` is not installed yet; install it before first use.

Actual `web/vitest.config.js`:

- `@vitejs/plugin-vue`
- reuse the `@` alias to `./src`
- `environment: 'jsdom'`
- `setupFiles: ['./src/test/setup.js']`
- `passWithNoTests: true`

## Backend Unit Test Targets

### P0 zero/low-dependency targets: construct directly with `new`

- `server/src/main/java/com/aip/platform/workflow/engine/SimpleConditionEvaluator.java`：条件求值，null/空、`== != > < >= <=`、`&&/||`、异常返回 false
- `server/src/main/java/com/aip/platform/knowledge/search/VectorUtil.java`：`cosine` 空/维度不一致/正交/相同/零向量，`toJson`/`fromJson` 往返与非法 JSON
- `server/src/main/java/com/aip/platform/work/util/MiniMarkdown.java`：标题/列表/代码块/行内代码/粗体/链接/引用/分隔线、HTML 转义防 XSS
- `server/src/main/java/com/aip/platform/knowledge/parser/TextSplitter.java`：空输入、段落/句子边界、overlap、超长硬切、碎片合并
- `server/src/main/java/com/aip/platform/knowledge/search/KeywordTokenizer.java`：英文词、中文 2-gram、停用词、长词优先、`MAX_TERMS=24`

### P1 targets: lightweight construction or Mockito static mock

- `WorkflowContext.java`：`{{var}}` 渲染、`a.b.c` 路径、List 下标、缺失占位保留
- `ConditionExecutor.java`：分支命中/默认分支/branches List 与 JSON 两种形态
- `common/SecurityUtils.java`：`hasPermission` / `isSuperAdmin` 需 `SecurityContextHolder`，BCrypt 纯逻辑
- `system/controller/PermissionChecker.java`：Mockito static mock
- `security/JwtTokenProvider.java`：`ReflectionTestUtils.setField` 注入 secret，无需 Spring 上下文

### P2 targets: extract first

- `AgentServiceImpl.java:594-637` 的 `parseToolCall`/`parseToolJson` 私有方法建议抽为 `ToolCallParser`
- `SkillController.java:57-62,140-158` 的 `SKILL.md` frontmatter 解析内联
- `WorkflowEngine.java:108-120` 的 `parseGraph`/`validate` 私有方法
- `workflow/dto/` 的 `GraphDef`/`GraphNode`/`GraphEdge` 可先测 Jackson 反序列化

## Frontend Unit Test Targets

### P0 targets

- `web/src/utils/index.js`：`buildTree`/`handleTree`、`deepClone`、`parseTime`/`formatDate`/`addDateRange`、`selectDictLabel`、`resetObject`、`uuid`；注意顶部 import dayjs/Element Plus/request
- `web/src/utils/auth.js`：`getToken`/`setToken`/`removeToken` Cookie+localStorage 双写、`getRemember`/`setRemember`、`getLocalUser`/`setLocalUser`；需 jsdom + mock js-cookie

### P1 targets

- `web/src/utils/request.js`：请求/响应拦截器，需 `vi.mock('axios')`、mock ElMessage/ElMessageBox、`@/utils/auth`、处理 `import.meta.env` 与动态 `import('@/router')`
- `web/src/utils/dict.js`：`loadDict`/`useDict`/`clearDictCache`，需 mock `@/api/system` 与 Vue `ref`

### P2 targets

- 三处内联的 `renderMd`：`web/src/views/work/summary/index.vue:245-262`、`web/src/views/agent/chat/index.vue:87-105`、`web/src/views/skill/list/index.vue:647-662`；建议抽为 `web/src/utils/markdown.js` 后单测
- `web/src/permission.js` 路由守卫耦合重

## Debugging Quick Reference

- **数据库：** `application.yml:14-24` 指向 `127.0.0.1:3306` MySQL，pom 无 H2；`@SpringBootTest` 会连真库，优先纯 POJO 单测；若需上下文测试须加 H2 或 Testcontainers。
- **测试 profile 缺失：** 仅 `application.yml`（`active: dev`），无 `application-test.yml`，需 `@TestPropertySource` 或手工构造。
- **SecurityContextHolder：** `SecurityUtils.java` 用静态上下文；`WorkflowEngine.java:92-93` 注释说异步线程取不到上下文；`@PreAuthorize` 遍布 controller；需手动 `setAuthentication` 或 Mockito static mock，异步路径需显式传 userId/username。
- **SSE/WebClient：** `AgentController.java:155-156` 返回 `Flux<ServerSentEvent<String>>`，`LlmClient` 用 JDK HttpClient（另一处 WebClient Bean 未被使用）；不能直连大模型，需 mock 或 StepVerifier。
- **文件系统：** `application.yml` 的 `./uploads`、`./data/skills`、`./data/knowledge`；`KnowledgeFileStore.java:27`、`SkillFileService.java:49` 用 `@Value` 注入；单测需指向临时目录或 mock 文件服务。
- **@Value 注入：** `JwtTokenProvider`、`PythonScriptExecutor`、`KnowledgeSearchServiceImpl`、`KnowledgeFileStore`；纯工具类可直接 `new`，其余用 `ReflectionTestUtils`。
- **外部进程：** `PythonScriptExecutor` 默认 `enabled:true` `command:python3`；单测禁止真实执行 python，需 mock 进程执行层。
- **前端：** `import.meta.env`、`@` 别名、jsdom、Blob/window.URL.createObjectURL、localStorage/Cookie 需 `setupFiles` 清理。

## Known Gaps

- 后端首批纯逻辑已覆盖；服务层、数据库链路尚未覆盖
- 前端首批工具函数已覆盖；组件测试尚未新增（`@vue/test-utils` 已安装）
- 无 surefire/failsafe 显式配置（但 starter-test 已存在，`mvn test` 可用）
- 无 CI
- 无测试环境配置（`application-test.yml` 仍缺失）
- `test:coverage` 脚本已声明，但 `@vitest/coverage-v8` 尚未安装
- 零 e2e
- tests 组已从“待补齐约定”升级为首批基线；后续继续补服务层与组件测试
