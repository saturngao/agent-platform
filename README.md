# AI 工作流与智能体平台（Agent Platform）

一个对标 Dify 定位的企业级 AI 应用平台：可视化编排工作流、定义智能体，并配套完整的
**用户 / 角色 / 菜单 / 部门 / 岗位** 权限体系、**大模型配置中心**、**工作日志** 与 **AI 总结 + 邮件推送**。

> 与既有 `ops-agent`（运维告警 Agent）相互独立，后续可通过 API 把运维能力接入为平台里的一个工作流/智能体。

---

## 一、技术栈

| 层 | 选型 |
|---|---|
| 前端 | Vue 3.4 + Vite 5 + Vue Router 4 + Pinia 2 + Element Plus 2.7 + Vue Flow + ECharts 5 + markdown-it |
| 后端 | Spring Boot 3.2.5 + MyBatis-Plus 3.5.7 + Spring Security + JWT(JJWT 0.12) + Hutool |
| 数据库 | MySQL 5.7+ / MariaDB 10.6+（已在 MariaDB 11.8 验证，未使用 MySQL 8 专有语法） |
| 大模型 | 任意 **OpenAI 兼容协议**（OpenAI / DeepSeek / 通义千问 / 智谱 / Ollama / 自建网关） |

---

## 二、功能清单

### 1. 系统管理（RBAC 五件套）
- 用户管理：增删改查、重置密码、启停、绑定角色与岗位、部门归属
- 角色管理：菜单授权树、**数据权限范围**（全部 / 自定义 / 本部门 / 本部门及以下 / 仅本人）
- 菜单管理：目录 / 菜单 / 按钮三级，58 个内置按钮权限标识
- 部门管理：树形结构，带祖级路径 `ancestors`
- 岗位管理、字典管理、系统参数配置（含邮件 SMTP 参数）

### 2. 大模型配置中心（本平台的中枢）
- 供应商管理：OpenAI / DeepSeek / 通义千问 / 智谱 / Agicto / Ollama / 自定义
- 模型实例：endpoint、apiKey、上游模型标识、温度、topP、最大输出、超时、上下文窗口、流式/JSON 输出开关
- 一键设为默认模型；**连通性测试**真实发一条请求并展示返回内容与耗时
- 调用日志：按业务类型（工作流/智能体/总结/测试）记录耗时、token、成功失败

### 3. 工作流编排（低代码平台核心）
- Vue Flow 可视化画布 v2：小地图、框选多选、对齐吸附、节点搜索、命令栈撤销重做、变量选择器（`sys.*` / `conv.*` / 上游节点输出）、条件分支可视化编辑器
- **13 种节点**：开始 / 大模型 / 条件分支 / HTTP / 数据变换 / 知识库 / 智能体 / 循环 / 子流程 / 工具 / 变量 / **人工介入（提问）** / Python 脚本 / 结束
- 自研 Java DAG 执行引擎：**并行分支与汇合等待**、变量上下文 `{{变量}}` 渲染、节点级错误策略（失败/跳过/兜底值）、超时与重试、单节点调试与从指定节点运行、SSE 实时执行可视化（节点状态着色与迭代进度）
- 条件分支极简求值器（支持 `== null`、`== 'x'`、数字比较、`&&`、`||`），异常一律按不匹配处理
- **版本快照**：发布冻结 graph/input_schema，运行走快照（草稿修改不影响线上），可回滚
- **人工介入**：question 节点暂停流程落 `wf_question`，页面或对话回复后续跑
- **沙箱脚本节点**：Python 沙箱执行（隔离启动 + audit hook 拦截子进程/网络，域名白名单可放行）
- 运行实例 + 节点时间线（入参/出参/耗时/错误/迭代/重试/错误策略）

### 4. 工具中心（Tool Hub）
- 三类工具：**工作流注册为工具**（发布后一键注册，Schema 从入参声明生成）、内置工具（知识库检索）、HTTP 插件工具、技能脚本工具
- 智能体绑定工具 → 原生 function calling 循环（模型不支持时自动降级为提示词协议）
- 工具调用日志：名称、入参、结果、耗时，对话页折叠卡片展示

### 5. 智能体（Agent）
- 两种模式：`chat`（工具调用循环 + 知识检索注入 + 会话变量）、`workflow`（整流程编排执行）
- 定义：系统提示词、开场白、绑定模型（可覆盖温度与最大输出）、工具集、发布/停用
- 多轮对话：会话管理、历史消息落库、Markdown 渲染 + 代码高亮、SSE 流式输出、工具调用卡片、人工介入问题气泡与续跑

### 6. API 发布（开放接口）
- 为已发布工作流/智能体生成 `pat_` API 密钥（只展示一次，库中仅存 SHA-256 哈希）
- 开放接口 `Authorization: Bearer pat_xxx`：哈希反查认证、过期/吊销返回 401、单密钥令牌桶限流（429）
- 调用日志：密钥、目标、状态、耗时、错误，可按密钥查看

### 7. 应用广场（App Store）
- 已发布且上架的工作流/智能体对全员可见（分类筛选 + 关键词搜索）
- 收藏 / 取消收藏；从广场进入详情运行；使用次数与最近使用统计
- 审核流：上架审计通过/驳回（驳回回草稿并留原因）；下架后广场不可见但 API 通道仍可调用

### 8. 工作日志
- 任务看板：状态流转（待开始/进行中/待验收/已完成/已取消）、优先级、进度、负责人、截止日期临期标红
- 工作日志：按日期/任务/人员记录，含工时、进度快照、成果、阻塞、下一步计划；最近 7 天日志量柱状图

### 9. AI 总结 + 邮件推送（核心亮点）
- 按 **本人 / 本部门 / 自选成员** + **时间范围** 聚合工作日志
- 自动拼装结构化原文（含任务进展），调用大模型生成五段式 Markdown 报告：
  **本期概览 / 关键进展 / 风险与阻塞 / 下期计划 / 给管理者的建议**
- 结果保存为记录（含原文快照、token、耗时），支持 **重新生成**
- 一键邮件推送：主题、收件人、抄送（可从成员中选择或手输邮箱），发送后记录状态
- 邮件参数可在【系统管理 → 参数配置】动态设置，无需重启

### 10. 知识空间（Wiki）
- 空间管理：独立知识空间（唯一 `space_key`），可见性 `PUBLIC`（全员可读）/ `PRIVATE`（仅成员），可选关联一个 JIRA 项目
- 空间成员与角色：`ADMIN / MEMBER / GUEST`（访客只读），创建者自动成为空间管理员
- 页面树：无限层级（父子自关联）、面包屑导航、同级拖拽排序、子树级联逻辑删除（防环校验）
- 富文本编辑：wangEditor 5 在线编辑，服务端 **OWASP HTML Sanitizer 白名单净化**后落库（`content` 渲染列 + `content_text` 纯文本列双列存储，为下期智能体检索预留稳定输入）
- 版本历史：每次保存生成全量版本快照（修改说明、编辑人、时间），支持查看任一历史版本；**乐观锁并发控制**防互相覆盖
- 附件与内嵌图片：统一附件管道（60MB 单文件限制、uuid 存储名防目录穿越），内嵌图片走登录态接口加载（PRIVATE 空间不泄露）
- 页面搜索：标题与纯文本关键词匹配，结果受空间可见性约束
- JIRA 联动：Issue 详情页"相关文档"入口跳转关联知识空间（仅有该空间读权限的用户可见）

---

## 三、快速开始

### 1. 初始化数据库
```bash
mysql -u root -p < sql/schema.sql              # 建库建表 + 演示数据
mysql -u root -p < sql/init-permissions.sql    # 按钮级权限与角色授权
mysql -u root -p < sql/jira-module.sql         # JIRA 模块表 + 菜单/按钮权限（幂等，可重复执行）
mysql -u root -p < sql/lowcode-upgrade.sql      # 低代码升级表（快照/工具/密钥/收藏/人工介入）+ 菜单权限（幂等）
mysql -u root -p < sql/wiki-module.sql          # 知识空间（Wiki）模块表 + 菜单 900 段权限（幂等，可重复执行）
```
> 默认连接 `root/root`（ops-agent 同款）。如需修改，编辑 `server/src/main/resources/application.yml`。
> ⚠ `init-permissions.sql` 重跑会删除 `menu_id >= 1000` 的按钮授权（含 JIRA 与低代码升级的按钮与菜单），重跑后需再执行一次 `sql/jira-module.sql` 与 `sql/lowcode-upgrade.sql` 恢复。

### 2. 启动后端
```bash
cd server
mvn spring-boot:run                 # 默认 8088 端口
```
启动后可见控制台 ASCII Logo。

### 3. 启动前端
```bash
cd web
npm install        # 依赖已安装则可跳过
npm run dev        # http://localhost:5173，已配置 /api 代理到 8088
```

### 4. 登录
| 账号 | 密码 | 角色 |
|---|---|---|
| `admin` | `admin123` | 超级管理员（全部权限） |
| `zhangwei` | `admin123` | 部门主管 |
| `lisi` | `admin123` | 普通员工 |

---

## 四、首次使用路线（建议按顺序）

1. **模型中心 → 模型配置 → 新增模型**
   选择供应商（如 Agicto / DeepSeek），填 endpoint 与 apiKey，保存后点「测试」验证连通性，并「设为默认」。
   > 没有可用模型时，工作流 LLM 节点、智能体对话、AI 总结都会提示"尚未配置可用的大模型"。
2. **工作流 → 流程列表 → 新建流程**
   进入画布拖入节点并连线，LLM 节点选择模型、填写提示词（支持 `{{变量}}`，用变量选择器插入），
   保存 → 发布（生成版本快照）→ 试运行（画布上实时看每个节点的状态与输出）。
3. **发布后的工作流注册为工具**：**工具中心 → 工具注册** 选择已发布工作流，入参 Schema 自动生成；
   或 **API 发布** 直接生成 `pat_` 密钥用 `curl -H "Authorization: Bearer pat_xxx"` 调用开放接口。
4. **智能体 → 新建智能体**（chat 模式）：绑定模型与工具，点「对话」体验工具调用循环；
   workflow 模式：关联已发布工作流 + 会话变量，对话直接驱动流程（含人工介入提问-回复续跑）。
5. **应用广场**：发布并上架的应用全员可见，可收藏、从广场运行；管理端可审计上架申请。
6. **工作管理 → 工作日志** 先记录几条日志，再到 **AI 总结** 选择时间范围生成周报。
7. 如需邮件推送：到 **系统管理 → 参数配置** 设置 `sys.mail.host/port/username/password`。

---

## 五、目录结构

```
agent-platform/
├── sql/
│   ├── schema.sql              基础表 + 演示数据（任务/日志/示例工作流/示例智能体）
│   ├── init-permissions.sql    58 个按钮权限 + 三套角色授权
│   ├── jira-module.sql          JIRA 模块表与权限（幂等）
│   ├── lowcode-upgrade.sql      低代码升级表（快照/工具/密钥/收藏/人工介入）+ 菜单权限（幂等）
│   └── wiki-module.sql          知识空间（Wiki）模块表与权限（菜单 ID 900 段，幂等）
├── server/                     Spring Boot 后端
│   └── src/main/java/com/aip/platform/
│       ├── common/             统一响应 R / 分页 / 异常 / SecurityUtils
│       ├── config/             Security / MyBatis-Plus / Web / 异步线程池
│       ├── security/           JWT 签发与解析、登录主体 LoginUser / 开放接口 API Key 过滤器
│       ├── system/             RBAC：用户 角色 菜单 部门 岗位 字典 参数
│       ├── llm/                模型配置 + 统一客户端 LlmClient（同步/流式/工具调用/日志）
│       ├── workflow/           工作流定义 + DAG 引擎（13 类节点）+ 版本快照 + 人工介入
│       ├── agent/              智能体（chat / workflow 双模式）+ 会话 + 消息 + 运行时循环
│       ├── tools/               工具中心：注册表 + 工作流/内置/HTTP/脚本四类 Provider
│       ├── publish/            API 发布：密钥/调用日志 + 应用广场（上架/收藏/统计）
│       ├── jira/               JIRA 项目管理：项目/Issue/看板/Sprint/工时/通知/自动化
│       ├── wiki/               知识空间：空间/页面树/版本快照/附件 + HTML 净化（sanitize）
│       └── work/               任务 / 日志 / AI总结 / 邮件服务
└── web/                        Vue3 前端
    └── src/
        ├── api/                接口层（auth / system / llm / workflow / agent / tools / publish / work / jira / wiki）
        ├── layout/             后台布局（侧边栏、顶栏、主区）
        ├── router/             静态路由 + 后端动态路由注入
        └── views/              system / llm / workflow(含 designer-v2) / agent / tools / publish / work / jira / wiki
```

---

## 六、接口约定

- 统一响应：`{ code: 200, msg, data }`；`code=401` 未登录，`500` 失败
- 分页：入参 `{pageNum, pageSize}`（传 0 或负数为不分页全量）；返回 `{rows, total, pageNum, pageSize, totalPages}`
- 鉴权：请求头 `Authorization: Bearer <token>`
- 写操作用 `@PreAuthorize("@permissionChecker.has('xxx')")`，超管自动放行

主要前缀：`/api/auth/**`、`/api/system/**`、`/api/llm/**`、`/api/workflow/**`、`/api/agent/**`、`/api/tools/**`、`/api/store/**`、`/api/publish/**`、`/api/open/v1/**`（API 密钥认证）、`/api/work/**`、`/api/jira/**`、`/api/wiki/**`

---

## 七、已知边界（MVP 范围）

- **Python 沙箱是「防误用不防恶意」**：基于 CPython audit hook（`python -I` 引导脚本），`ctypes` 直接系统调用可绕过；生产高安全场景应改用容器沙箱（gVisor/Firecracker）运行脚本节点
- **开放接口限流为单机内存令牌桶**：多实例部署时各实例独立计数，需要全局限流请自行替换为 Redis 实现
- `CodeExecutor` 仍只支持模板渲染 / 取值路径 / 数组拼接三种受控变换（任意脚本请使用沙箱 script 节点）
- 模型 apiKey 以明文存储，生产环境请改为加密或接入 KMS
- 工作流持久化编排尚未接入消息队列：`run-async` 异步句柄 + SSE 事件流已就绪，跨服务恢复与重放需自行扩展

---

## 八、常见问题

**Q：登录报"服务器异常"？**
检查数据库是否已执行 `schema.sql`，以及 `application.yml` 中的连接账号密码。

**Q：新增模型后测试失败？**
确认 endpoint 是否指向 `/chat/completions`（只填根地址会自动补全），以及 apiKey 是否正确、网络是否可达。

**Q：AI 总结提示"所选时间范围内没有可总结的工作日志"？**
演示数据的日志日期是建库当天往前推 5 天，请选择覆盖该区间的时间范围，或先在【工作日志】新增几条。

**Q：邮件发送失败？**
确认 `sys.mail.*` 参数完整；QQ 邮箱需使用**授权码**而非登录密码，端口 465 走 SSL。

---

## 九、捐献作者

作者为兼职做开源，平时还需要工作，如果帮到了您可以请作者吃个盒饭 🍱

| 微信支付 | 支付宝 |
|---|---|
| ![微信收款码](docs/images/wechat-pay.jpg) | ![支付宝收款码](docs/images/alipay.jpg) |
