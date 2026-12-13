# Proposal

## Why

仓库当前没有任何自动化测试：后端 `server/src/test/` 为空，前端没有 test 脚本、测试依赖或测试配置，也没有 CI。用户已确定采用 TDD 开发方式并要求从零补齐前后端单元测试，没有可运行的测试基线就无法支撑后续的类 JIRA、类 Confluence 与 RAG 改造。

## What Changes

- 前端新增测试基础设施：安装 Vitest、`@vue/test-utils`、`jsdom`（以及可选覆盖率插件），新增 `web/vitest.config.js` 与 `test` / `test:watch` / `test:coverage` 脚本。
- 后端启用现有测试依赖：`spring-boot-starter-test` 已在 `server/pom.xml`，补齐测试目录与首批 JUnit 5 + Mockito 单元测试；不引入 H2/Testcontainers，首批只覆盖无需数据库的纯逻辑类。
- 新增首批单元测试：后端覆盖条件求值、向量计算、Markdown 渲染、文本分片、关键词分词、变量渲染；前端覆盖通用工具函数与 token 存取。
- 不改动生产代码行为、API 契约、数据模型或部署方式；本变更只建立测试能力与最初的测试覆盖。

## Capabilities

### New Capabilities

- `automated-testing`: 定义项目必须提供的自动化测试能力——前后端测试运行器可用、核心纯逻辑有可执行的单元测试、测试命令可被重复执行，以及 TDD 流程对变更前验证的要求。

### Modified Capabilities

无。既有 8 份能力规格描述的是运行时行为，本变更不改变它们。

## Impact

- 配置文件：`web/package.json`、`web/package-lock.json`（新增 devDependencies 与 scripts）、新增 `web/vitest.config.js`。
- 新增源码：后端 `server/src/test/java/...` 下首批测试类；前端 `web/src/utils/*.test.js` 等首批测试文件。
- 既有生产代码、接口、数据库表、部署脚本均不改动。
- `process/context/tests/all-tests.md` 中记录的"当前无测试代码"将在实现后失效，届时由 UPDATE PROCESS 阶段更新。
