# Tasks

## 1. 前端测试基础设施

- [x] 1.1 在 `web/package.json` 的 devDependencies 中新增 `vitest`、`@vue/test-utils`、`jsdom`，并新增 `test`、`test:watch`、`test:coverage` 三个脚本，验证 `npm run` 能列出这三个脚本
- [x] 1.2 安装新增依赖并确认 `web/package-lock.json` 已更新，验证 `npm ls vitest @vue/test-utils jsdom` 无缺失
- [x] 1.3 新增 `web/vitest.config.js`：设置 `environment: 'jsdom'`、复用 `@` 别名、配置 setupFiles 清理 localStorage 与 Cookie，验证 `npx vitest run` 在无测试文件时正常退出

## 2. 前端首批单元测试

- [x] 2.1 为 `web/src/utils/index.js` 新增测试，覆盖 `buildTree`、`deepClone`、`parseTime`/`formatDate`、`resetObject`、`uuid`，验证 `npm test -- src/utils/index.test.js` 全部通过
- [x] 2.2 为 `web/src/utils/auth.js` 新增测试，覆盖令牌写入、读取、清除以及“记住我”相关存取，验证 Cookie 与 localStorage 在清除后均无残留，并执行 `npm test -- src/utils/auth.test.js` 通过
- [x] 2.3 运行完整前端测试命令 `npm test`，验证所有前端测试通过且进程正常退出

## 3. 后端首批单元测试

- [x] 3.1 创建 `server/src/test/java/com/aip/platform/` 目录并确认 Maven 识别测试源码，验证 `mvn -q test` 在无测试类时成功完成
- [x] 3.2 为 `SimpleConditionEvaluator` 新增 JUnit 5 测试，覆盖空表达式、比较运算、逻辑组合与异常兜底，验证 `mvn -Dtest=SimpleConditionEvaluatorTest test` 通过
- [x] 3.3 为 `VectorUtil` 新增测试，覆盖空向量、维度不一致、正交、相同、零向量以及 JSON 往返与非法输入，验证 `mvn -Dtest=VectorUtilTest test` 通过
- [x] 3.4 为 `MiniMarkdown` 新增测试，覆盖标题、列表、代码块、粗体、链接、引用与 HTML 转义，验证 `mvn -Dtest=MiniMarkdownTest test` 通过
- [x] 3.5 为 `TextSplitter` 新增测试，覆盖空输入、边界切分、overlap、超长硬切与碎片合并，验证 `mvn -Dtest=TextSplitterTest test` 通过
- [x] 3.6 为 `KeywordTokenizer` 新增测试，覆盖英文词、中文 2-gram、停用词与长度上限，验证 `mvn -Dtest=KeywordTokenizerTest test` 通过
- [x] 3.7 为 `WorkflowContext` 新增测试，覆盖 `{{var}}` 渲染、嵌套路径、列表下标与缺失变量保留，验证 `mvn -Dtest=WorkflowContextTest test` 通过

## 4. 集成验证与文档收尾

- [x] 4.1 在 `server/` 执行 `mvn test`、在 `web/` 执行 `npm test`，验证两端测试命令均全绿
- [x] 4.2 在无数据库、无模型端点、无 SMTP 的模拟条件下复跑两端测试，验证首批单元测试不依赖外部服务
- [x] 4.3 更新 `process/context/tests/all-tests.md`，将“当前无任何测试代码”等状态改为已建立测试基线的描述，并验证文档中的命令与实际脚本一致
- [x] 4.4 运行 `openspec-cn validate tdd-test-foundation`，验证变更制品结构通过校验

## Workflow follow-up

- 在审查通过后归档该变更，并确认 `automated-testing` 能力合并进主 specs。
- 后续单独开变更处理覆盖率门槛、CI 接入与数据库相关测试。
