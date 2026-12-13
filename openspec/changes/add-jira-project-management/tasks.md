# Tasks

## 1. 数据库与权限基座

- [x] 1.1 编写 `sql/jira-module.sql` 的 DDL 段：按 design.md D2 建 `jira_*` 全部表（含索引、审计列、del_flag），在本地库执行并验证全部表创建成功、`SHOW TABLES LIKE 'jira_%'` 数量与设计一致
- [x] 1.2 审计填充验证：为 jira 实体（继承 BaseEntity + `@TableField(fill=...)`）编写插入用例，验证 `create_by/create_time` 非空；若 strict 填充不生效则回退 Service 调 `SecurityUtils.fillCreate/fillUpdate` 并复验（design D13）
- [x] 1.3 编写 `sql/jira-module.sql` 的菜单/按钮/授权段：目录 800、菜单 8000-8010、按钮 80100 起（权限标识见 design D12），执行前 SELECT 核对 ID 段未被占用；执行后以超管登录验证侧边栏出现 JIRA 目录，重跑脚本验证幂等
- [x] 1.4 在 `sql/jira-module.sql` 末尾追加回滚 SQL 注释段（删菜单/授权/jira_* 表），并在 `README.md` 补充部署说明：`init-permissions.sql` 重跑后需补跑 `jira-module.sql`

## 2. 项目与 Issue 基础（第一阶段可用闭环）

- [x] 2.1 创建 `jira/entity`、`jira/mapper`：项目/成员/Issue 类型/状态/Issue/Epic/标签/组件/Issue 关联实体与 Mapper，验证应用启动无映射错误
- [x] 2.2 实现 `JiraProjectService` + `/api/jira/project/**`：CRUD、键唯一（大小写不敏感）、启停、归档只读约束，用接口调用验证 spec `jira/project-and-issues` 的项目三组场景
- [x] 2.3 实现 `JiraIssueService` 创建/编辑/删除：`issue_seq` 原子自增编号（design D3）、必填校验、级联逻辑删除子任务、2 层深度约束，并发 50 次创建验证编号唯一连续
- [x] 2.4 实现项目数据权限：Mapper 内联条件（超管全量 / 成员项目内 / 非成员仅被指派），用 admin、zhangwei、lisi 三账号验证 spec 数据权限场景
- [x] 2.5 前端 `web/src/api/jira.js` + `views/jira/project/index.vue` + `views/jira/issue/list/index.vue`（搜索/分页/新增编辑弹窗/删除确认），验证页面与动态菜单联动可完成一次 Issue 创建到查询
- [x] 2.6 Issue 详情页（静态隐藏路由 `/jira/issue/detail/:issueId`，activeMenu 指向列表）：字段展示、子任务树、markdown 描述渲染（html 关闭防脚本），验证含 `<script>` 的描述不执行
- [x] 2.7 单元测试：编号生成、任务层级校验、键唯一校验（`server/src/test`，项目首批测试）

## 2A. 维护入口补齐（验收缺口 G1-G6）

> 12.1 集成验收发现 2 个 FAIL（G1 Issue 关联、G4 Epic 创建）与 4 个 Requirement 管理入口缺失（G2 标签 / G3 组件 / G5 Issue 类型 / G6 状态）。读取与校验逻辑此前已通过，本组补齐维护性 CRUD（service + controller + 权限 + 前端入口）。

- [x] G1.1 `IJiraIssueLinkService`/`JiraIssueLinkServiceImpl`：创建/删除关联（BLOCKS/DUPLICATES/RELATES 校验、自关联拒绝、同项目校验、同对同类型重复拒绝、对称类型反向去重、uk_link 与逻辑删除共存的复活语义、双方变更留痕）、`selectLinksForIssue` 双向展示（A 阻塞 B → B 显示"被 A 阻塞"），对端 Issue 按数据权限过滤
- [x] G1.2 `JiraIssueLinkMapper` 增补 `selectAny`/`resurrect`；`JiraIssue` 实体增加 `links` 非库字段；`JiraIssueServiceImpl.selectById` 回填关联区、`deleteIssues` 级联删除关联；`JiraIssueController` 挂 `/api/jira/issue/link`（list/add/remove，权限复用 `jira:issue:edit`）
- [x] G1.3 前端 `views/jira/issue/detail/index.vue`：关联 Issue 区块（关系标签 + 编号跳转 + 移除）、添加关联弹窗（类型 + 同项目 Issue 远程搜索）
- [x] G4.1 `IJiraEpicService` + `/api/jira/epic` CRUD（项目内名称唯一、归档拒绝、删除时引用 Issue 置空 epic_id）
- [x] G4.2 前端 `views/jira/epic/index.vue`：新建/编辑/删除 Epic 弹窗与按钮（权限 `jira:epic:add/edit/remove`）；Issue 表单 Epic 下拉（options.epics）既有链路核对无误
- [x] G2.1 `IJiraLabelService` + `/api/jira/label` CRUD（项目内名称唯一；删除从所有 Issue 的 label_ids 移除——spec 标签管理）；前端 `setting/index.vue` 标签管理标签页，Issue 表单标签多选数据源核对已接通
- [x] G3.1 `IJiraComponentService` + `/api/jira/component` CRUD（项目内名称唯一、默认经办人存在性校验、删除置空 Issue 组件归属；默认经办人兜底指派逻辑既有）；前端 `setting/index.vue` 组件管理标签页
- [x] G5.1 `IJiraIssueTypeService` + `/api/jira/issue-type` CRUD（新增/编辑/停用/删除；被 Issue 或字段绑定引用时删除拒绝并提示数量；停用过滤逻辑既有）；前端 `setting/index.vue` Issue 类型标签页（含启用开关）
- [x] G6.1 `IJiraStatusService` + `/api/jira/status` CRUD（新增/编辑/排序；类别 TODO/DOING/DONE 校验；被 Issue/转迁规则/看板列引用时删除拒绝）；前端 `setting/index.vue` 状态标签页
- [x] G0.1 `sql/jira-module.sql` 按钮段增补 80170-80184（epic/label/component/type/status 的 add/edit/remove 共 15 行，幂等 DELETE+INSERT 段内），本地库重跑执行并验证（BUTTON_ROWS 48、GRANTS_ROLE1 118、UTF-8 存储核对）
- [x] G0.2 H2 集成测试 `JiraMaintenanceServiceTest`（15 例）：唯一性（Epic/标签/类型/状态/组件 project 内）、被引用保护（类型/状态删除、状态三类引用）、删除联动（标签从 Issue 移除、Epic/组件置空）、关联双向查询、自关联/重复/对称反向拒绝、复活路径、数据权限过滤（非成员不可见对端）、删除 Issue 级联关联；全量 299/299 通过（284 既有 + 15 新增）
- [x] G0.3 acceptance.md 重验：G4「创建 Epic 并挂载 Issue」、G1「阻塞关联双向展示」两个 FAIL 场景与 G2/G3/G5/G6 缺口对应 Scenario 全部 PASS（接口脚本 + 浏览器走查），12.1 勾选

## 3. 自定义字段

- [x] 3.1 实现 `jira_field/option/binding` 实体与服务：字段定义、键唯一、类型不可变、选项增删改与被引用保护，接口验证 spec `jira/custom-fields` 定义类场景
- [x] 3.2 实现 `jira_field_value` 读写：六类型校验、必填、默认值、按 Issue 类型绑定过滤，验证值类型校验场景全部通过
- [x] 3.3 前端 `views/jira/setting/index.vue` 字段管理页 + Issue 表单动态渲染自定义字段（按类型渲染控件 + 必填星标），人工验证创建/编辑/详情回显
- [x] 3.4 单元测试：字段值类型校验、必填拒绝、默认值应用、停用字段的历史值查询

## 4. JQL 搜索与筛选器

- [x] 4.1 实现 `jira/jql` 词法与语法解析器（AST + 错误定位），单元测试覆盖 spec 的组合查询/未知字段/括号不闭合/包含语义场景
- [x] 4.2 实现 AST → 受控查询条件翻译（字段白名单含启用中的自定义字段、参数化值），验证任意输入不进入 SQL 文本拼接（代码评审 + 注入样例测试）
- [x] 4.3 实现 `/api/jira/search`：JQL 执行、ORDER BY、分页（0/负数全量），用三账号验证结果遵守数据权限
- [x] 4.4 实现保存/共享筛选器（`jira_filter` + `jira:filter:add/remove` 权限），前端列表页筛选器下拉与"保存当前查询"入口，验证个人/共享可见性场景
- [x] 4.5 实现快速搜索（编号精确 > 标题 > 标签相关度）并在列表页顶栏接入，验证 `NRM-12` 直达场景

## 5. 协作（评论/附件/关注/通知）

- [x] 5.1 实现评论服务与 `/api/jira/comment/**`：Markdown 渲染、已编辑标记、逻辑删除、@提及解析为用户并联动通知，验证提及存在/不存在用户两场景
- [x] 5.2 实现 `jira/file` 附件服务：uuid 存储名落 `./uploads/jira/{projectId}/{issueId}/`、60MB/120MB 校验、下载与逻辑删除，验证超限拒绝与 `../../` 穿越防御场景
- [x] 5.3 实现关注者：手动关注/取关、报告人与经办人自动关注，验证指派自动关注场景
- [x] 5.4 实现通知服务：五类事件、接收人计算、批量聚合去重（batch_ids）、`jira_notification` 列表/已读/未读计数接口，验证 20 条批量转迁仅 1 条聚合通知（批量转迁接口属 7.x，聚合逻辑以 H2 集成测试验证）
- [x] 5.5 实现邮件通知：按事件类型偏好（默认仅提及/指派）、委托 `MailService`、失败不影响站内，关闭偏好场景验证无邮件
- [x] 5.6 前端接入：详情页评论区与附件区、顶栏未读徽标（60s 轮询）、`views/jira/notify/index.vue` 通知中心，人工走通收发链路
- [x] 5.7 单元测试：@提及解析、通知聚合去重、附件路径安全

## 6. 敏捷规划（Backlog/Sprint/看板）

- [x] 6.1 实现 Sprint 服务：创建/编辑/起止校验/单活跃 Sprint/启动/关闭（未完成 Issue 移回 Backlog 或指定 Sprint），接口验证生命周期四个场景
- [x] 6.2 实现 Backlog/看板 rank：DOUBLE 中值插入 + 间距耗尽整段重整（design D4），单元测试覆盖插入/重整
- [x] 6.3 实现看板服务与接口：列配置（WIP 上限）、泳道、快速筛选、列内排序、按 rank 聚合卡片数据
- [x] 6.4 前端 `views/jira/board/index.vue`：原生 HTML5 拖拽跨列（触发转迁、被拒回弹并提示）与列内排序、超限高亮，验证 spec 拖拽两场景
- [x] 6.5 前端 `views/jira/backlog/index.vue`：Backlog 拖拽排序持久化、Sprint 规划移入移出，验证刷新后顺序保持
- [x] 6.6 前端 `views/jira/epic/index.vue`：Epic 分组统计与完成度、联动看板过滤，验证 40% 完成度统计场景

## 7. 状态流转与自动化

- [x] 7.1 实现转迁规则服务：`jira_transition` 校验链（规则存在→角色→条件→必填字段），单元测试覆盖拒绝路径与条件白名单校验（`OR 1=1` 被拒）
- [x] 7.2 实现 `jira_change_history` 字段级留痕：状态/经办人/优先级/标题/描述/标签/组件/Epic/Sprint/版本/自定义字段，验证优先级变更场景
- [x] 7.3 实现转迁触发工作流：转迁成功后 `WorkflowEngine.runAsync`、`bizNo=JIRA-ISSUE-<id>`、失败仅记通知不回滚，人工验证转迁返回即时、实例可按业务单号追溯
- [x] 7.4 实现自动化规则执行器：四类触发器 + 四类动作、启停、失败记录，验证"指派即转迁"场景且历史来源为自动化
- [x] 7.5 实现 webhook：注册/启停、HMAC-SHA256 签名头、事件推送、固定次数重试、`jira_webhook_log`，用本地接收端验证签名与失败重试场景
- [x] 7.6 前端：列表/详情转迁按钮（按可用转迁渲染弹窗）、`views/jira/setting/index.vue` 的转迁规则/自动化/webhook 管理页，人工验证必填字段缺失被拒提示
- [x] 7.7 单元测试：转迁校验链、条件表达式解析、webhook 签名

## 8. 版本与时间线

- [x] 8.1 实现 `jira_version` 服务：CRUD、发布校验（未完成 Issue 遗留处理）、发布后只读、归档隐藏，验证发布两场景
- [x] 8.2 实现 Issue 版本关联（影响/修复版本）与按版本聚合统计，验证 2/1 统计场景
- [x] 8.3 实现发布说明：按类型自动生成草稿、编辑保存、随发布固定快照，验证草稿生成场景
- [x] 8.4 前端 `views/jira/release/index.vue` 与 `views/jira/roadmap/index.vue`：版本管理/发布说明编辑、时间线（日期条带、Epic/版本分组、逾期标红、无日期不显示），验证标红与隐藏两场景

## 9. 工时与 work 桥接

- [x] 9.1 实现 `jira_worklog`：登记（日期/耗时/说明）、剩余工时自动扣减（下限 0）、编辑/逻辑删除、预估工时留痕，验证扣减与汇总场景
- [x] 9.2 实现工时同步：系统参数开关（默认关）、开启时生成 `work_log`（含 Issue 编号、taskId 桥接）、回写 synced_work_log_id、修改不反向改日志、关闭期间不回补，验证四个同步场景
- [x] 9.3 实现 Issue 关联 `work_task`（单关联上限、只读摘要展示），验证上限拒绝场景
- [x] 9.4 实现工时报表接口（项目/Sprint/人员/日期范围）与 `views/jira/worklog/index.vue`，人工验证 AI 总结时间范围内能聚合到 JIRA 同步的工时
- [x] 9.5 单元测试：剩余工时扣减、同步开关边界（不补同步）

## 10. 报表与导入导出

- [x] 10.1 实现统计接口：仪表盘四图、燃尽图（按天数或工时口径、Sprint 关闭后固定）、速度图（近 N 个、平均线）、累计流图（按日回放），用构造数据验证数字口径与删除 Issue 不计入
- [x] 10.2 前端 `views/jira/report/index.vue`：ECharts 渲染四类图表 + 时间范围切换，人工对照后端数据
- [x] 10.3 实现 CSV 导出（UTF-8 with BOM、与当前查询一致、`jira:issue:export` 权限），用 Excel 打开验证中文不乱码
- [x] 10.4 实现 CSV 导入（模板下载、逐行校验、整批回滚、1000 行上限、`jira:issue:import` 权限），验证第 57 行失败整批不落库场景
- [x] 10.5 单元测试：CSV 编码/转义（含逗号引号）、导入校验回滚

## 11. AI 辅助

- [x] 11.1 实现 `jira/ai` 基座：委托 `LlmClient`、调用日志走 `llm_call_log`（业务类型 JIRA）、无可用模型时返回友好业务错误，验证降级场景不抛系统异常
- [x] 11.2 实现类型与优先级建议接口 + 前端"AI 建议"入口，验证建议不自动写入表单
- [x] 11.3 实现疑似重复检测（候选召回 + 模型判定 Top N），验证相似标题场景返回既有编号与分数
- [x] 11.4 实现 Sprint 总结、发布说明润色、评论摘要（超 20 条入口），验证总结保存可重生成、润色仅改文本
- [x] 11.5 验证 AI 输出渲染关闭 html 执行（含 `<script>` 样例）

## 12. 集成验收

- [x] 12.1 按 11 个 spec 的全部 Scenario 组织人工验收清单逐条过（admin/zhangwei/lisi 三角色），记录结果（见 acceptance.md：初验 105/111 + 2 FAIL + 4 入口缺失 → 2A 补齐 G1-G6 后重验 **111/111 全 PASS**）
- [x] 12.2 回归验证 work 模块零侵入：`/api/work/task`、`/api/work/log`、`/api/work/summary` 响应结构与部署前一致，现有页面操作正常
- [x] 12.3 全量运行 `server/src/test` 单元测试（JQL/转迁/rank/编号/字段值/通知/CSV）并全部通过（初验 284/284；2A 新增 15 例后复跑 **299/299**）；`mvn spring-boot:run` 启动无错误
- [x] 12.4 `web` `npm run dev` 完整走通：建项目 → 建 Issue → 看板拖拽 → Sprint 关闭 → 报表 → 工时同步 → AI 建议，全链路无阻断

## Workflow follow-up

- 实现与验收完成后，运行 `/opsx:apply` 的后续变更流程并最终归档本变更（`openspec archive`），归档前确认 tasks 全部勾选。
- 归档后确认 `openspec/specs/jira/*` 主 spec 已生成，运行 `openspec-cn validate --specs`。
