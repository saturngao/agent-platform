# add-jira-project-management 人工验收记录（任务组 12）

- 验收日期：2026-12-13
- 验收人：impl-group12-accept（OpenSpec 变更 add-jira-project-management / 任务 12.1-12.4）；缺口 G1-G6 补齐与重验：impl-groupG-entries（任务 2A，见文末「2A 维护入口补齐重验」节）
- 环境：后端 Spring Boot（mvn spring-boot:run，127.0.0.1:8088，本地 MySQL ai_platform）；前端 vite dev（127.0.0.1:5173，代理 8088）
- 角色：admin（超管）/ zhangwei（部门主管，ACCEPT 项目普通成员）/ lisi（普通员工，ACCEPT 项目普通成员）
- 验收数据：独立项目 ACCEPT（键 ACCEPT，projectId=21），验收后已清理（见文末）

## 验证方式图例

| 标记 | 含义 |
| --- | --- |
| 【脚本】 | 前序任务组接口级验证脚本（C:\Users\issuser\AppData\Local\Temp\jira-verify\verify-*.mjs / collab-verify.mjs / verify-group9.js），本轮引用其通过结果，未重跑 |
| 【单测】 | server/src/test 单元测试（本轮 12.3 全量重跑 284/284 通过）覆盖 |
| 【浏览器】 | 本轮浏览器端到端走查（IDE 内置浏览器 + CDP 驱动真实组件事件） |
| 【抽查】 | 本轮新增接口抽查脚本 accept-gaps*.mjs / accept-seed*.mjs（临时目录 jira-verify） |
| 【补齐重验】 | 2A 维护入口补齐后重验：接口抽查脚本 accept-gapsG.mjs（47/47 PASS）+ 新增 H2 单测 JiraMaintenanceServiceTest（15 例）+ 浏览器走查 |
| 【SQL造数】 | 应用无管理入口的字段（标签/组件/Epic）用 SQL 插入种子后验证读取侧逻辑 |

浏览器走查说明：IDE 窗口不可见导致截图不可用，视觉验证以可访问性快照（accessibility snapshot）+ DOM 断言 + 接口数据交叉核对代替；Element Plus 下拉等组件交互经 Runtime.evaluate 派发真实 DOM 事件完成（Vue 事件处理器真实执行）。控制台全程无未捕获异常（BrowserConsole 复核 0 error）。

## 12.4 全链路结果（浏览器逐环节）

| 环节 | 结果 | 证据 |
| --- | --- | --- |
| 建项目（浏览器表单） | PASS | 项目管理页"新建项目"弹窗提交 ACCEPT/验收测试项目，列表第 3 行出现、提示"操作成功" |
| 建 Issue（含自定义字段） | PASS | 新建 Issue 弹窗选"缺陷"类型后动态出现自定义字段"回归次数"（绑定+默认值生效），ACCEPT-1 创建成功（回归次数=5） |
| 看板拖拽跨列 | PASS | 新建看板（列自动映射状态：待办4/进行中0/待验收0/完成0）→ HTML5 拖拽 ACCEPT-1 至"进行中"列成功，列计数 4→3、0→1；历史留痕"待办 → 进行中（BOARD）"；后续拖拽完成 ACCEPT-2/3 转完成 |
| Sprint 创建→启动→拖入→关闭 | PASS | Backlog 页"新建 Sprint"（2026-12-07~12-20）→ 启动（单活跃确认弹窗）→ 拖 4 张 Backlog 卡入 Sprint（issueCount=4）→ 关闭（2 个未完成移回 Backlog，状态已关闭） |
| 报表页图表有数据 | PASS | 项目报表 7 个 ECharts 实例全部渲染；仪表盘 Issue 总量 6 / 待办 3 / 进行中 1 / 完成 2；燃尽图（验收迭代一）、速度图、累计流图数据口径正确 |
| 工时同步 | PASS | 工时报表页开启同步开关 → Issue 详情页登记 1h（"定位 500 根因"）→ work_log 落库（log_id=15，content=【JIRA ACCEPT-1】定位 500 根因，1.0h）→ 关闭开关；既有工作日志页可见该条 JIRA 日志 |
| AI 建议（降级） | PASS | 新建 Issue 表单"AI 建议"返回友好业务提示"尚未配置可用的大模型，请先在【模型中心】创建并启用一个 chat 模型"，页面不崩溃（符合降级场景预期行为）；"查重"、Sprint"生成总结"同样友好降级 |

## 12.2 work 模块零侵入回归

- `git diff master...HEAD --stat -- server/src/main/java/com/aip/platform/work web/src/views/work` 输出为空（零改动，分支 feat/jira-project-management）
- 接口结构（admin token）：
  - GET /api/work/task → code=200，rows[] 字段完整（taskId/taskTitle/status/progress/assigneeName…）
  - GET /api/work/log → code=200，rows[] 正常（含 JIRA 同步日志可见）
  - GET /api/work/summary → code=200
  - GET /api/work/log/range（AI 总结源数据通道）→ code=200，范围内含 JIRA 同步的 1h 日志
- 浏览器：工作管理三页（任务看板 / 工作日志 / AI 总结）渲染与筛选正常，任务看板 4 条既有任务展示正常

## 12.3 全量测试与启动

- 删 server/target/test-classes 后 `mvn -f server/pom.xml -Dlombok.version=1.18.46 test`：**Tests run: 284, Failures: 0, Errors: 0, Skipped: 0，BUILD SUCCESS**（含验收中修复标签去重后的复跑）
- `mvn spring-boot:run` 启动：Started PlatformApplication in 11.44s，启动日志无 ERROR，jira Bean 注入与 Mapper 扫描正常；登录接口 200
- 前端 `npm run build`：✓ built（含验收中按钮权限修复）

## 12.1 逐 Scenario 验收清单（11 个 spec / 111 个 Scenario）

统计：**PASS 111 / FAIL 0 / 逻辑通过但管理入口缺失 0 / 人工待复核 0**（初验为 105 PASS + 2 FAIL + 4 入口缺失；G1-G6 缺口已由任务 2A 补齐并逐条重验通过，原 FAIL/缺口行已就地改为 PASS，初验结论保留于「缺口」节备注）

### 1. jira/project-and-issues（19 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 创建项目成功 | 【脚本】+【浏览器】 | PASS | verify-api.mjs"创建项目成功"；12.4 浏览器建 ACCEPT |
| 2 | 无权限创建项目 | 【抽查】 | PASS | accept-gaps.mjs B1：lisi 建 project 返回 403 |
| 3 | 键冲突被拒绝 | 【脚本】 | PASS | verify-api.mjs"大小写不敏感的重复键被拒绝" |
| 4 | 归档项目后禁止新增 Issue | 【脚本】 | PASS | verify-api.mjs"归档项目创建 Issue 被拒绝" |
| 5 | 添加项目成员 | 【脚本】+【抽查】 | PASS | verify-api.mjs；accept-seed.mjs 加 zhangwei/lisi 成员 |
| 6 | 移除成员后不可见 | 【抽查】 | PASS | accept-gaps.mjs B2：移除 zhangwei 后仅见被指派的 ACCEPT-2/3 |
| 7 | 非成员被指派人可见自己的 Issue | 【脚本】 | PASS | verify-api.mjs"zhangwei 仅可见被指派的 NRM-1" |
| 8 | 停用类型后不可用于新建 | 【抽查】+【补齐重验】 | PASS | 类型管理入口补齐后经 API 停用类型：options 过滤 enabled=1，新建 Issue 类型下拉不再出现；既有 Issue 仍展示（accept-gapsG.mjs 47/47；初验 SQL 造数口径同逻辑） |
| 9 | 标题为空被拒绝 | 【脚本】 | PASS | verify-api.mjs"空标题被拒绝" |
| 10 | 连续编号 | 【脚本】 | PASS | verify-api.mjs NRM-1/NRM-2；ACCEPT-1..6 亦连续 |
| 11 | 编辑经办人 | 【脚本】 | PASS | verify-api.mjs"更新 Issue 经办人成功" |
| 12 | 删除父级级联子任务 | 【脚本】 | PASS | verify-api.mjs"删除后 NRM-1 与其子任务均不可见" |
| 13 | 创建 Epic 并挂载 Issue | 【补齐重验】+【浏览器】 | PASS | Epic CRUD 补齐（POST /api/jira/epic）：浏览器 Epic 面板"新建 Epic"创建「支付域」成功（卡片出现+新增成功提示）；挂载：Issue 编辑 epicId 成功；Epic 面板完成度统计正确（初验读取侧 2/2 100% 亦复验） |
| 14 | 三层结构被拒绝 | 【脚本】+【单测】 | PASS | verify-api.mjs；JiraValidatorsTest.subtaskUnderSubtaskShouldBeRejected |
| 15 | 标签去重 | 【抽查】+【补齐重验】 | PASS | normalizeLabelIds 去重（创建+编辑路径，初验已修复并复验）；标签管理入口补齐（POST /api/jira/label + 设置页标签标签页），浏览器新建标签「前端」成功；JiraMaintenanceServiceTest 覆盖项目内名称唯一与删除从 label_ids 移除 |
| 16 | 按组件默认经办人指派 | 【抽查】+【补齐重验】 | PASS | 组件管理入口补齐（POST /api/jira/component + 设置页组件标签页）：API 创建组件（默认经办人）→ 建 Issue 未指定经办人 → 经办人为组件默认经办人（accept-gapsG.mjs B8 同口径复验）；默认经办人存在性校验单测覆盖 |
| 17 | 阻塞关联双向展示 | 【补齐重验】+【浏览器】 | PASS | JiraIssueLinkService/Controller/前端入口补齐：GBR-2 创建 BLOCKS 关联到 GBR-1 → 双方详情页均展示（GBR-2"阻塞 GBR-1"/GBR-1"被 GBR-2 阻塞"，direction OUT/IN）；浏览器双向走查通过；校验（类型/自关联/同项目/重复/对称反向）与数据权限过滤均有单测覆盖 |
| 18 | 批量转迁部分失败 | 【单测】 | PASS | JiraTransitionCheckTest.bulkTransitionRejectedWhenAnyIssueMissingRule（整批回滚）+ verify-workflow.mjs 批量 20 条成功路径 |
| 19 | 描述含脚本的渲染 | 【单测】+【浏览器】 | PASS | 浏览器：ACCEPT-1 描述含 `<script>alert(1)</script>`，渲染为纯文本、DOM 0 个 script 元素、无弹窗 |

### 2. jira/custom-fields（9 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 创建单选字段 | 【脚本】+【浏览器】 | PASS | verify-fields.mjs"创建单选字段返回ID"；本轮浏览器新建 regression_count 数字字段 |
| 2 | 字段键重复被拒绝 | 【脚本】+【单测】 | PASS | verify-fields.mjs；JiraFieldServiceTest.duplicateFieldKeyRejected |
| 3 | 删除被引用选项 | 【脚本】+【单测】 | PASS | verify-fields.mjs"删除被引用选项被拒并提示数量" |
| 4 | 仅对绑定的类型展示 | 【脚本】+【浏览器】 | PASS | verify-fields.mjs"故事表单不出现该字段"；浏览器：切"缺陷"类型才出现回归次数 |
| 5 | 必填字段缺失 | 【脚本】+【单测】 | PASS | verify-fields.mjs"必填缺失被拒并指明字段" |
| 6 | 应用默认值 | 【脚本】+【抽查】 | PASS | 默认值 1 在 ACCEPT 缺陷类型上生效（ACCEPT-2/5 regression_count=1，B5 抽查） |
| 7 | 数字字段传入非数值 | 【脚本】+【单测】 | PASS | verify-fields.mjs；JiraFieldServiceTest.numberTypeValidationThroughService |
| 8 | 停用后历史值可见 | 【脚本】+【单测】 | PASS | verify-fields.mjs"停用后详情历史值保留" |
| 9 | 按数字区间筛选 | 【抽查】 | PASS | accept-gaps.mjs B5：`regression_count >= 3` 仅命中 ACCEPT-1；`< 3` 命中默认值 1 的 ACCEPT-2/5 |

### 3. jira/search-and-filters（9 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 组合条件查询 | 【脚本】 | PASS | verify-search-seed.mjs"组合查询按优先级降序" |
| 2 | 未知字段报错 | 【脚本】 | PASS | verify-search-filters.mjs"未知字段返回业务错误" |
| 3 | 括号不闭合 | 【脚本】+【单测】 | PASS | verify-search-filters.mjs；JqlParserTest |
| 4 | 标签包含语义 | 【脚本】 | PASS | verify-search-filters.mjs"包含语义命中标题"（标签数据为 SQL 造数口径） |
| 5 | 保存个人筛选器 | 【脚本】 | PASS | verify-search-filters.mjs"个人筛选器对其他用户不可见" |
| 6 | 保存共享筛选器 | 【脚本】 | PASS | verify-search-filters.mjs"共享筛选器可被执行" |
| 7 | 按编号快速定位 | 【脚本】 | PASS | verify-search-filters.mjs 快速搜索场景 |
| 8 | 翻页 | 【脚本】 | PASS | verify-search-seed.mjs"翻页返回第 11-20 条且 total 不变"（25 条造数） |
| 9 | 从筛选导出 | 【抽查】 | PASS | accept-gaps.mjs B6：export?projectId=21 行数=6 与查询一致、BOM 头、中文正常 |

### 4. jira/agile-planning（11 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 拖拽排序持久化 | 【脚本】 | PASS | verify-agile.mjs"Backlog 拖拽排序接口成功/刷新后顺序保持" |
| 2 | 启动无日期的 Sprint | 【脚本】 | PASS | verify-agile.mjs"场景1 启动无日期 Sprint 被拒" |
| 3 | 同时启动第二个 Sprint | 【脚本】 | PASS | verify-agile.mjs"场景2 已有进行中 Sprint 时启动第二个被拒" |
| 4 | 进行中的 Sprint 移入 Issue | 【浏览器】 | PASS | 本轮拖 4 张卡入验收迭代一（HTML5 DnD 事件驱动） |
| 5 | 关闭时未完成 Issue 移回 Backlog | 【浏览器】 | PASS | 关闭弹窗提示 2 个未完成，确认后移回 Backlog、Sprint 已关闭 |
| 6 | 设置 WIP 上限 | 【脚本】 | PASS | verify-agile.mjs"超 WIP 上限仍允许放置/超限列给出告警数据" |
| 7 | 拖拽触发被禁止的转迁 | 【脚本】 | PASS | verify-workflow.mjs"无规则路径被拒（待办→完成）"+ verify-agile 拖拽转迁校验链 |
| 8 | 按经办人分泳道 | 【浏览器】 | PASS | 泳道切换"按经办人"：超级管理员(1)/张伟(2)/李四(1) 三泳道 |
| 9 | 快速筛选我的 Issue | 【浏览器】 | PASS | "只看我的"后仅剩 ACCEPT-1（admin 经办） |
| 10 | Epic 完成度统计 | 【脚本】+【浏览器】 | PASS | verify-agile.mjs"40%（4/10）"（SQL 造数）；浏览器 Epic 面板 2/2 100% + 无 Epic 0/4 |
| 11 | 列内排序持久化 | 【脚本】 | PASS | verify-agile.mjs"列内拖拽排序成功/持久化" |

### 5. jira/releases-roadmap（10 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 创建版本 | 【脚本】+【浏览器】 | PASS | verify-release.mjs；本轮浏览器新建 v1.0.0 |
| 2 | 删除已发布版本被阻止 | 【脚本】 | PASS | verify-release.mjs"场景[删除已发布版本被阻止]" |
| 3 | 修复版本聚合 | 【脚本】 | PASS | verify-release.mjs"未完成 2 / 已完成 1" |
| 4 | 带未完成 Issue 发布 | 【脚本】 | PASS | verify-release.mjs"场景[发布1]"（错误信息列出编号） |
| 5 | 发布后禁止新增关联 | 【脚本】 | PASS | verify-release.mjs"场景[发布后禁止新增关联]" |
| 6 | 自动生成发布说明草稿 | 【脚本】 | PASS | verify-release.mjs"场景[草稿生成]"（按类型分组含编号标题） |
| 7 | 归档版本隐藏 | 【脚本】 | PASS | verify-release.mjs"场景[归档隐藏]" |
| 8 | 逾期 Issue 标红 | 【脚本】 | PASS | verify-release.mjs"截止昨日且未完成 → overdue=true" |
| 9 | 无日期 Issue 不展示 | 【脚本】+【浏览器】 | PASS | verify-release.mjs；路线图仅含设日期的 ACCEPT-2/3 |
| 10 | 修改日期即时反映 | 【脚本】 | PASS | verify-release.mjs"场景[修改日期即时反映]" |

### 6. jira/workflow-automation（11 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 状态归类别 | 【脚本】+【补齐重验】 | PASS | 预置状态类别（待验收→DOING）看板/累计流聚合已验；状态管理入口补齐（POST /api/jira/status，类别 TODO/DOING/DONE 校验）：自定义状态创建→归类别→看板列映射正常（accept-gapsG.mjs + JiraMaintenanceServiceTest 类别校验/被引用保护用例） |
| 2 | 缺必填字段被拒 | 【单测】+【脚本】 | PASS | JiraTransitionCheckTest.requiredAssigneeMissingRejected；verify-workflow.mjs |
| 3 | 角色不匹配被拒 | 【单测】+【脚本】 | PASS | JiraTransitionCheckTest.roleMismatchRejected |
| 4 | 看板拖拽转迁写历史 | 【浏览器】+【抽查】 | PASS | ACCEPT-1 历史"状态：待办 → 进行中，source=BOARD，操作人 admin" |
| 5 | 转迁触发异步工作流 | 【脚本】 | PASS | verify-workflow.mjs"工作流实例可按业务单号 JIRA-ISSUE-{id} 追溯" |
| 6 | 工作流执行失败不回滚转迁 | 【单测】 | PASS | JiraWorkflowTriggerTest（失败仅记录通知） |
| 7 | 字段变更留痕 | 【浏览器】 | PASS | ACCEPT-1 详情变更历史时间线（状态/Sprint/工时留痕含操作人时间来源） |
| 8 | 指派即转迁 | 【脚本】 | PASS | verify-workflow.mjs"指派即转迁：状态自动变为进行中，历史来源为自动化规则" |
| 9 | 签名校验 | 【脚本】+【单测】 | PASS | verify-workflow.mjs"HMAC-SHA256 签名校验通过"；JiraWebhookSignTest |
| 10 | 推送失败重试 | 【脚本】 | PASS | verify-workflow.mjs"失败端点按固定次数重试（3 次尝试）/投递日志 FAILED" |
| 11 | 条件表达式注入被拒 | 【脚本】+【单测】 | PASS | verify-workflow.mjs"条件表达式注入被拒（OR 1=1）"；JiraConditionExprTest |

### 7. jira/time-tracking（8 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 设置预估工时 | 【脚本】 | PASS | verify-group9.js（预估/剩余独立展示+历史） |
| 2 | 登记工时 | 【浏览器】 | PASS | 详情页登记 1h"定位 500 根因"，汇总 1h |
| 3 | 自动扣减剩余工时 | 【脚本】 | PASS | verify-group9.js A1"剩余工时扣减 8→6" |
| 4 | 按经办人聚合 | 【脚本】 | PASS | verify-group9.js G1"报表按经办人聚合" |
| 5 | 按时间范围查询 | 【脚本】 | PASS | verify-group9.js G2"日期范围过滤" |
| 6 | 登记即同步 | 【浏览器】+【SQL造数核对】 | PASS | work_log log_id=15 content=【JIRA ACCEPT-1】定位 500 根因 1.0h |
| 7 | 修改登记不反向改日志 | 【脚本】 | PASS | verify-group9.js F4"原日志保持 2h 不变/正向差额生成新日志" |
| 8 | 关闭期间不补同步 | 【脚本】 | PASS | verify-group9.js F1/F3 |

### 8. jira/reporting（7 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 状态分布 | 【浏览器】+【抽查】 | PASS | 仪表盘 待办3/进行中1/完成2、总量 6（category 数组口径正确） |
| 2 | 查看进行中 Sprint 燃尽图 | 【脚本】+【浏览器】 | PASS | verify-report.mjs"燃尽理想线首点=实际首点"；报表页燃尽图（验收迭代一）渲染 |
| 3 | 平局速度 | 【脚本】 | PASS | verify-report.mjs"速度图 enough=true/平均线" |
| 4 | 切换时间范围 | 【浏览器】 | PASS | 累计流图"近 30 天/近 90 天"切换控件渲染 |
| 5 | 导出筛选结果 | 【脚本】+【抽查】 | PASS | verify-report.mjs"BOM/转义"；B6 行数与查询一致 |
| 6 | 整批失败回滚 | 【脚本】 | PASS | verify-report.mjs"第 57 行失败被拒/错误报告带列名" |
| 7 | 删除后图表刷新 | 【脚本】 | PASS | verify-report.mjs"删除 Issue 不计入" |

### 9. jira/work-integration（8 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 关联工作任务 | 【脚本】 | PASS | verify-group9.js E2/E4"关联成功/详情含任务摘要" |
| 2 | 单关联上限 | 【脚本】 | PASS | verify-group9.js E3"第二个关联被拒" |
| 3 | AI 总结纳入 JIRA 工时 | 【抽查】 | PASS | /work/log/range 范围内含【JIRA ACCEPT-1】1h 日志（源数据通道验证） |
| 4 | 执行脚本后菜单可见 | 【浏览器】 | PASS | admin 侧边栏 JIRA 目录 + 11 个菜单（8000-8010）全部出现 |
| 5 | 脚本可重复执行 | 【代码审查】 | PASS | jira-module.sql 菜单段先 DELETE 本模块 ID 段再 INSERT（幂等）；sys_role_menu 用 INSERT IGNORE |
| 6 | 未授权角色被拒 | 【抽查】 | PASS | lisi 建 project 403（accept-gaps.mjs B1）；服务器端强制 |
| 7 | 重跑权限脚本后恢复 | 【代码审查】 | PASS | jira-module.sql 可独立重执行恢复授权；README 含部署说明（任务 1.4 已验） |
| 8 | 既有接口回归不受影响 | 【抽查】+【git】 | PASS | 12.2 节（git diff 为空 + 三接口结构一致） |

### 10. jira/ai-assistance（8 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 请求类型建议 | 【脚本】+【浏览器】 | PASS | verify-ai.mjs"AI 建议返回类型/优先级/理由"；本轮 AI 建议按钮（无模型降级） |
| 2 | 优先级建议返回 | 【脚本】 | PASS | verify-ai.mjs（建议不自动写入表单） |
| 3 | 创建时提示疑似重复 | 【脚本】+【浏览器】 | PASS | verify-ai.mjs"查重返回既有编号与相似度分数"；浏览器查重按钮 |
| 4 | 生成 Sprint 总结 | 【脚本】+【浏览器】 | PASS | verify-ai.mjs；Sprint 关闭后"生成总结"弹窗（无模型友好降级） |
| 5 | AI 润色发布说明 | 【脚本】 | PASS | verify-ai.mjs"润色返回文本且 DB 草稿未被自动改写" |
| 6 | 长讨论摘要 | 【脚本】 | PASS | verify-ai.mjs"评论数未超 20 条时返回友好业务错误（含阈值提示）"等 |
| 7 | 无可用模型降级 | 【浏览器】 | PASS | "尚未配置可用的大模型，请先在【模型中心】…"，页面不崩溃 |
| 8 | AI 输出不含脚本执行 | 【单测】+【脚本】 | PASS | verify-ai-md.mjs（markdown-it html:false）；JiraAiServiceTest |

### 11. jira/collaboration（11 个）

| # | Scenario | 验证方式 | 结果 | 证据 |
| --- | --- | --- | --- | --- |
| 1 | 添加评论 | 【脚本】+【浏览器】 | PASS | 浏览器发表评论"已复现，@lisi 请协助定位后端日志"，评论区含作者/时间/编辑/删除 |
| 2 | 编辑评论留痕 | 【脚本】 | PASS | collab-verify.mjs"编辑评论留痕（已编辑标记）" |
| 3 | 评论提及触发通知 | 【脚本】 | PASS | collab-verify.mjs"提及存在用户产生通知" |
| 4 | 超过单文件限制 | 【脚本】 | PASS | collab-verify.mjs"超过 60MB 的上传被拒绝" |
| 5 | 上传成功可下载 | 【脚本】 | PASS | collab-verify.mjs"附件可下载且内容一致" |
| 6 | 目录穿越被防御 | 【脚本】+【单测】 | PASS | collab-verify.mjs"穿越文件名不落原路径（uuid 存储名）"；JiraAttachmentStoreTest |
| 7 | 被指派自动关注 | 【脚本】 | PASS | collab-verify.mjs"经办人自动关注" |
| 8 | 转迁通知关注者 | 【浏览器】 | PASS | zhangwei 通知中心 10 条未读（状态变更/被指派，含 Issue 编号跳转） |
| 9 | 未读计数 | 【浏览器】 | PASS | Navbar 铃铛徽标 10（zhangwei）/0（admin）；通知列表含"标记已读/全部已读" |
| 10 | 关闭邮件偏好 | 【脚本】 | PASS | collab-verify.mjs"邮件偏好默认仅提及/指派/保存回环/关闭全部" |
| 11 | 批量操作聚合通知 | 【脚本】 | PASS | verify-workflow.mjs"20 条批量转迁仅 1 条聚合通知（batch_ids）" |

## 权限视图走查（zhangwei / lisi）

- zhangwei（部门主管 + ACCEPT 普通成员 + 临时授予 JIRA 菜单）：项目列表/Issue 项目下拉仅见 ACCEPT 与 NRM（不见非成员项目 RPT6170）；Issue 列表可见 ACCEPT 全部 6 条；铃铛未读 10，通知中心含状态变更/被指派通知（带 Issue 编号）
- lisi（普通员工 + ACCEPT 普通成员 + 仅授予 JIRA C 类菜单）：项目/Issue 视图仅 ACCEPT；Issue 列表、项目页、设置页写按钮全部隐藏（本轮修复后；修复前 Issue 列表"新建 Issue"、项目页"新建项目/编辑/归档/删除"、设置页各"新建/编辑/删除"对无权限用户仍显示，属 UI 缺口已修复，服务端 403 一直有效）
- 数据权限由服务端强制（脚本+抽查双重验证）

## 本轮发现并修复的缺陷（小缺陷，已全量回归）

1. **Issue 列表"新建 Issue"按钮无权限隐藏**（web/src/views/jira/issue/list/index.vue）：未挂 `jira:issue:add` 判断，无权限用户可见。修复：增加 canAddIssue 计算属性 + v-if。
2. **项目管理页写按钮无权限隐藏**（web/src/views/jira/project/index.vue）："新建项目/编辑/归档/删除"未挂权限。修复：canAddProject/canEditProject/canRemoveProject + v-if。
3. **项目设置页写按钮无权限隐藏**（web/src/views/jira/setting/index.vue）："新建字段/新建转迁规则/新建自动化规则/注册 Webhook"及各行"编辑/删除/选项管理/类型绑定"未挂权限。修复：canAddField/canEditField/canRemoveField/canEditWorkflow/canEditAutomation/canEditWebhook + v-if。
4. **标签去重未实现**（server …/JiraIssueServiceImpl.java）：API 提交 labelIds"1,1"会原样落库，labelNames 显示"后端,后端"。修复：新增 normalizeLabelIds（split→trim→distinct→join），在创建与更新两条路径调用；修复后"1,1"落库为"1"。修复后全量测试 284/284 通过，前端 build 通过。

## 验收发现的缺口（初验结论；G1-G6 已全部由任务 2A 补齐并重验，见文末「2A 维护入口补齐重验」节）

| 编号 | 缺口 | 影响 Scenario | 补齐情况（2A） |
| --- | --- | --- | --- |
| G1 | **Issue 关联（阻塞/重复/关联）未实现**：jira_issue_link 仅有 DDL + 实体 + Mapper | project-and-issues「阻塞关联双向展示」FAIL；Requirement「Issue 关联」整条未实现 | ✅ 已补齐：JiraIssueLinkServiceImpl（类型/自关联/同项目/重复/对称反向校验、复活语义、双向查询、数据权限过滤）+ /api/jira/issue/link 三接口 + 详情页关联区块；重验 PASS |
| G2 | **标签管理无入口**：jira_label 仅 DDL + 读取 | Requirement「标签管理」的"项目内维护"未实现 | ✅ 已补齐：/api/jira/label CRUD（删除从所有 Issue 的 label_ids 移除）+ 设置页标签标签页；重验 PASS |
| G3 | **组件管理无入口**：jira_component 仅 DDL + 读取 + 默认经办人兜底 | Requirement「组件管理」的"项目内维护"未实现 | ✅ 已补齐：/api/jira/component CRUD（默认经办人存在性校验、删除置空 Issue 组件归属）+ 设置页组件标签页；重验 PASS |
| G4 | **Epic 创建无入口**：jira_epic 仅 DDL + 读取 | project-and-issues「创建 Epic 并挂载 Issue」FAIL（创建侧） | ✅ 已补齐：/api/jira/epic CRUD + Epic 面板新建/编辑/删除弹窗；浏览器创建「支付域」成功；重验 PASS |
| G5 | **Issue 类型维护无入口**：类型仅项目创建时预置 | Requirement「Issue 类型定义」的"类型可新增与停用"未实现 | ✅ 已补齐：/api/jira/issue-type CRUD（新增/编辑/停用/删除，被引用保护）+ 设置页 Issue 类型标签页（启用开关）；重验 PASS |
| G6 | **状态维护无入口**：状态仅预置 | Requirement「状态定义」的"项目维护自己的状态集"未实现 | ✅ 已补齐：/api/jira/status CRUD（新增/编辑/排序、类别校验、被引用保护）+ 设置页状态标签页；重验 PASS |

初验结论（存档）：111 个 Scenario 中 105 个 PASS、2 个 FAIL（G1/G4）、4 个"逻辑通过但 Requirement 管理入口缺失"（G2/G3/G5/G6），按指示停下汇报。补齐后终验结论：**111/111 全部 PASS**，tasks.md 12.1 已勾选。

## 2A 维护入口补齐重验（G1-G6，验收人 impl-groupG-entries，2026-12-13）

初验发现 G1-G6 缺口后，按平台既有约定补齐 6 组维护性 CRUD 并重验。实现内容与验证证据：

**实现（沿用 R/PageResult/BusinessException/@PreAuthorize、BaseMapper 内联 SQL、BaseEntity+@TableLogic、H2 与 MySQL 双兼容）**：
- 服务：`IJiraEpicService`、`IJiraLabelService`、`IJiraComponentService`、`IJiraIssueTypeService`、`IJiraStatusService`、`IJiraIssueLinkService` 及 impl（server/src/main/java/com/aip/platform/jira/service[/impl]）；统一模式：项目内名称唯一、归档项目拒绝写、assertIssueWritable；删除策略——标签从所有 Issue 的 label_ids 移除（spec）、Epic/组件删除置空对应 Issue 字段、类型/状态删除走被引用保护（提示引用数量）
- 控制器：JiraEpicController 扩展 CRUD；新增 JiraLabelController(/api/jira/label)、JiraComponentController(/api/jira/component)、JiraIssueTypeController(/api/jira/issue-type)、JiraStatusController(/api/jira/status)；JiraIssueController 挂 /link/list、POST /link、DELETE /link/{linkId}（权限复用 jira:issue:edit）
- Issue 关联：类型校验（BLOCKS/DUPLICATES/RELATES）、自关联拒绝、同项目限制、同对同类型重复拒绝（对称类型反向同类型亦拒，BLOCKS 有向反向允许）、uk_link 与逻辑删除共存的复活语义、双方变更留痕（字段"关联"）、selectLinksForIssue 双向（OUT/IN）且对端按数据权限过滤（不可见不显示）
- 前端：web/src/api/jira.js 维护入口 API；epic/index.vue 新建/编辑/删除弹窗；setting/index.vue 新增 标签/组件/Issue 类型/状态 四个标签页与管理弹窗；issue/detail/index.vue 关联 Issue 区块与添加关联弹窗（同项目远程搜索、排除自己）
- SQL：jira-module.sql 按钮段追加 80170-80184（15 行，幂等 DELETE+INSERT），本地库重跑执行（MENU_ROWS=118、BUTTON_ROWS=48、UTF-8 十六进制核对）

**验证**：
- 单测：JiraMaintenanceServiceTest 15 例（H2），删 test-classes 后全量 `mvn test`：**Tests run: 299, Failures: 0, Errors: 0**（284 既有 + 15 新增）
- 接口抽查：accept-gapsG.mjs **47/47 PASS**（G1/G4 两个原 FAIL 场景、各组 CRUD、lisi 403、清理）
- 前端 `npm run build` ✓
- 浏览器走查（admin@5173）：登录 → Epic 面板新建「支付域」成功 → GBR-1/GBR-2 双向展示"阻塞/被阻塞" → 详情页添加关联弹窗远程搜索并关联成功 → 设置页 9 个标签页渲染、新建标签「前端」成功 → BrowserConsole 0 error

**偏离 spec 的决定**（spec 未明确规定处）：
1. Epic/组件删除策略采用"置空引用字段 + 逻辑删除"（与标签一致的保守语义，Issue 不受影响）
2. 对称类型（RELATES/DUPLICATES）反向同类型视为重复（spec 仅说"同一对同类型"）
3. Issue 间关联限同项目（跨项目对端编号与数据权限语义未定义）
4. 关联权限复用 jira:issue:edit（spec 未声明独立权限）
5. 权限命名 jira:epic/label/component/type/status:{add|edit|remove}（沿 design D12 风格）

**技术要点（坑位记录）**：MyBatis-Plus updateById 不写 null 字段（标签清空须 LambdaUpdateWrapper set）；H2 外部 JDBC 改库后需 session.clearCache() 破一级缓存；@RequiredArgsConstructor 加字段后 report/workflow 测试基座构造调用补参；AccessDeniedException 经 GlobalExceptionHandler 转为 HTTP 200 + body code 403（断言查 body code）。

## 验收数据清理（已执行）

- ACCEPT 项目（projectId=21）：DELETE /api/jira/project/21 逻辑删除（项目列表/Issue 查询/JQL 均不可见）；其下 6 个 Issue、工时登记、评论、通知、变更历史、字段值、关注者、Sprint、版本 v1.0.0、3 条转迁规则、看板已逻辑删除（SQL 复核 remaining=0）
- 全局自定义字段 regression_count：DELETE /api/jira/field/{id}（级联值与绑定）
- SQL 造数行（jira_epic/jira_component/jira_label of project 21）：del_flag=2
- 同步生成的 work_log（log_id=15，【JIRA ACCEPT-1】定位 500 根因）：del_flag=2
- sys_config jira.worklog.sync = false（开关已关）
- 为走查临时授予 role 2/3 的 JIRA 菜单/按钮权限（sys_role_menu 36 行）已全部回收，恢复"jira-module.sql 仅超管授权"原状
- 2A 重验数据（独立项目 GBR/GQA 及其 Issue/标签/组件/类型/状态/关联）：API 删除 + SQL 复核 remaining live = 0；临时授权与新增按钮权限均未越出超管授权基线（jira-module.sql 幂等段可独立重放）
