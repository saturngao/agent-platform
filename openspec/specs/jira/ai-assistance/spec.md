# ai-assistance Specification

## Purpose

定义基于平台大模型能力的 JIRA AI 辅助行为：Issue 分类与优先级建议、疑似重复检测、Sprint 与发布说明摘要、评论摘要，以及无可用模型时的降级约束。

## Requirements

### Requirement: Issue 分类建议
系统 SHALL 在创建/编辑 Issue 时提供 AI 类型建议：将标题与描述送入默认聊天模型，返回建议类型与理由；建议仅供参考，不自动写入。

#### Scenario: 请求类型建议
- **WHEN** 用户填写标题"登录页 500 报错"后点击"AI 建议"
- **THEN** 返回建议类型"缺陷"及一句理由，表单不被自动修改

### Requirement: 优先级建议
系统 SHALL 提供 AI 优先级建议：对 Issue 返回优先级建议（高/中/低）与依据摘要；建议不自动生效。

#### Scenario: 优先级建议返回
- **WHEN** 用户对"支付主流程不可用"请求优先级建议
- **THEN** 返回"高"及依据摘要

### Requirement: 疑似重复检测
创建 Issue 时系统 SHALL 检测同项目内的疑似重复：按标题/描述相似度召回近候选并交由模型判定，返回 Top N（默认 5）疑似重复列表（含编号、标题、相似度）；入口为创建表单与详情页的"查重"按钮，不阻塞保存。

#### Scenario: 创建时提示疑似重复
- **WHEN** 项目内已有"登录页 500 报错"，用户再创建"登录页报 500"并触发查重
- **THEN** 提示区列出既有 Issue 编号与相似度分数，用户可自行决定继续保存或关联"重复"

### Requirement: Sprint 摘要
系统 SHALL 支持对已关闭 Sprint 生成总结：聚合本期 Issue 变更（完成、遗留、转迁热点、工时）生成结构化 Markdown 报告；报告与 Sprint 快照一起保存，可重新生成。

#### Scenario: 生成 Sprint 总结
- **WHEN** 用户对已关闭 Sprint 点击"生成总结"
- **THEN** 生成含完成情况与遗留风险的 Markdown 报告并可查看历史版本

### Requirement: 发布说明润色
版本发布说明 SHALL 支持 AI 润色：以自动草稿与 Issue 汇总为输入生成面向读者的发布说明；润色结果仅覆盖草稿文本，不修改 Issue 数据。

#### Scenario: AI 润色发布说明
- **WHEN** 用户在 v1.2.0 发布说明页点击"AI 润色"
- **THEN** 编辑器内容替换为润色后的文本，可继续手工修改

### Requirement: 评论摘要
评论超过阈值（默认 20 条）的 Issue SHALL 提供"AI 摘要"入口：聚合全部评论生成分歧点、结论与待办清单的摘要；摘要为即时生成，不持久覆盖评论。

#### Scenario: 长讨论摘要
- **WHEN** NRM-1 有 35 条评论，用户点击"评论摘要"
- **THEN** 返回含结论与待办的摘要文本

### Requirement: 模型调用与降级
AI 功能 MUST 复用平台模型中心的默认聊天模型与调用日志（业务类型标记 JIRA）；未配置可用模型时各入口返回友好业务错误提示（引用平台模型中心指引），不（MUST NOT）抛出未处理系统异常。

#### Scenario: 无可用模型降级
- **WHEN** 平台未配置任何可用聊天模型，用户点击"AI 建议"
- **THEN** 返回业务提示"尚未配置可用的大模型"，页面不崩溃

### Requirement: AI 结果安全边界
AI 输出 MUST 以纯文本/Markdown 呈现且渲染时禁执行脚本；AI 不得（MUST NOT）直接修改 Issue 字段、状态或权限数据。

#### Scenario: AI 输出不含脚本执行
- **WHEN** 模型返回内容包含 `<script>` 片段
- **THEN** 渲染结果不执行脚本
