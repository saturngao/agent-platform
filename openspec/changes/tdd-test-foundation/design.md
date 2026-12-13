# Design

## Context

参见 proposal.md - Why。当前后端已有 `spring-boot-starter-test`（`server/pom.xml`，test scope）但没有测试源码目录；前端 `web/package.json` 只有 `dev/build/preview`，没有测试依赖、配置或脚本。首批测试目标按 `process/context/tests/all-tests.md` 的 P0 清单选择，共同特征是零或低外部依赖，可在单机无数据库、无模型端点、无 SMTP 的环境运行。

## Goals / Non-Goals

**Goals:**

- 后端使用 JUnit 5 + Mockito 建立可执行的单元测试目录与命名约定。
- 前端使用 Vitest + Vue Test Utils + jsdom 建立测试运行器、配置与 npm 脚本。
- 首批测试覆盖核心纯逻辑，形成可重复运行的回归基线。
- 所有测试命令可在项目两个构建单元中独立执行。

**Non-Goals:**

- 不引入 H2、Testcontainers 或测试数据库，不测试依赖真实 MySQL 的服务链路。
- 不发起真实大模型、邮件或外部 HTTP 请求，不执行真实 Python 脚本。
- 不引入 Playwright 等浏览器 E2E 测试。
- 不改动生产代码行为，不为可测性进行大规模重构。

## Decisions

### 后端沿用现有 spring-boot-starter-test

`spring-boot-starter-test` 已由 Spring Boot parent 管理并传递引入 JUnit Jupiter、Mockito、AssertJ 与 Spring Test，无需新增依赖。surefire 由 parent 默认绑定到 `test` 阶段，`mvn test` 可直接工作。备选方案是显式声明 surefire/failsafe 并配置覆盖率插件，但本阶段没有自定义 argLine、includes 或集成测试分层需求，暂不引入。

### 首批测试只选纯逻辑类

按依赖轻重排序，优先直接 `new` 即可测试的类：`SimpleConditionEvaluator`、`VectorUtil`、`MiniMarkdown`、`TextSplitter`、`KeywordTokenizer` 与 `WorkflowContext`。备选方案是先对 Service 写测试，但这些类依赖数据库、SecurityContext 或外部客户端，需要额外 mock 基础设施，会拖慢测试基线的建立。

### 前端选 Vitest 而非 Jest

项目使用 Vite 5 且 package 为 ES module，Vitest 能直接复用 `vite.config.js` 的 `@` 别名与 ESM 配置，减少重复配置。备选方案 Jest 需要额外的 ESM 与别名适配，与现有构建链不一致。DOM 环境选 jsdom，因为通用性更好且足以覆盖工具函数的 localStorage/Cookie 场景。

### 测试目录与命名

后端测试放 `server/src/test/java/com/aip/platform/...`，沿用被测类的包路径，测试类以 `Test` 结尾。前端测试与被测文件同目录，命名 `*.test.js`。这样便于按路径定位，也便于后续按文件缩小测试范围。

## Risks / Trade-offs

- **[风险] 前端新增依赖会改变 lockfile** → 只新增必要 devDependencies，安装后检查 `package-lock.json` 差异，并提交锁文件以保证可复现。
- **[风险] 工具函数模块顶部 import 了 Element Plus 与 request** → 测试中通过 Vitest 的别名解析与 mock 处理，必要时在 setup 文件里清理 localStorage 与 Cookie。
- **[风险] 纯逻辑测试无法覆盖服务层与数据库交互** → 本阶段明确作为 Non-Goal；后续变更可引入 H2 或 Testcontainers 单独处理。
- **[风险] 首批测试暴露既有实现缺陷** → 不在本变更中修改生产代码；发现缺陷时记录为后续变更，除非它直接阻止测试通过且属于明显错误。
- **[权衡] 只做单元测试，不做 E2E** → 反馈快、维护成本低，但无法验证真实浏览器流程；符合当前单人开发与本机调试的实际。

## Migration Plan

无需数据迁移或部署变更。实施顺序：先前端新增依赖与配置并验证空测试集可运行，再后端创建测试目录与首批测试，最后两端各自执行测试命令确认全绿。回滚方式为移除新增的测试文件、前端测试依赖与配置；不影响生产运行时。

## Open Questions

- 覆盖率阈值与 CI 接入留待后续变更，本阶段只提供可选的 coverage 脚本，不设门槛。
