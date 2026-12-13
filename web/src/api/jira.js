import { http } from '@/utils/request'

/**
 * JIRA 项目管理
 *   项目   /jira/project           GET 列表 / POST 新增 / PUT 修改 / DELETE /jira/project/{ids}
 *   成员   /jira/project/member    GET /jira/project/member/{projectId} / POST / PUT / DELETE /jira/project/member/{memberId}
 *   Issue  /jira/issue             GET 列表 / POST 新增 / PUT 修改 / DELETE /jira/issue/{ids}
 *   评论   /jira/comment           GET /jira/comment/list?issueId= / POST / PUT / DELETE /jira/comment/{commentId}
 *   附件   /jira/attachment        GET /jira/attachment/list?issueId= / POST upload / GET download/{id} / DELETE /{id}
 *   关注   /jira/watcher           GET /jira/watcher/{issueId} / POST / DELETE
 *   通知   /jira/notification      GET 列表 / GET unread-count / PUT read/{ids} / PUT read-all / GET|PUT mail-prefs
 */

/* ---------------------------------- 项目 ---------------------------------- */

// GET /jira/project  query {pageNum,pageSize,name,projectKey,type,status}
export function listProjects(params) {
  return http.get('/jira/project', params)
}

// GET /jira/project/all  下拉（不分页）
export function allProjects(params) {
  return http.get('/jira/project/all', params)
}

export function getProject(projectId) {
  return http.get(`/jira/project/${projectId}`)
}

// POST /jira/project  body {projectKey, name, type, description, ownerId}
export function addProject(data) {
  return http.post('/jira/project', data)
}

// PUT /jira/project  body {projectId, name, type, description, ownerId, status}
export function editProject(data) {
  return http.put('/jira/project', data)
}

// DELETE /jira/project/{ids}
export function delProject(ids) {
  return http.del(`/jira/project/${ids}`)
}

export function archiveProject(projectId) {
  return http.put(`/jira/project/archive/${projectId}`)
}

export function unarchiveProject(projectId) {
  return http.put(`/jira/project/unarchive/${projectId}`)
}

/* ---------------------------------- 项目成员 ---------------------------------- */

// GET /jira/project/member/{projectId} -> [{memberId,userId,role,username,nickname}]
export function projectMembers(projectId) {
  return http.get(`/jira/project/member/${projectId}`)
}

// POST /jira/project/member  body {projectId, userId, role}
export function addProjectMember(data) {
  return http.post('/jira/project/member', data)
}

// PUT /jira/project/member  body {memberId, role}
export function editProjectMember(data) {
  return http.put('/jira/project/member', data)
}

export function delProjectMember(memberId) {
  return http.del(`/jira/project/member/${memberId}`)
}

/* ---------------------------------- Issue ---------------------------------- */

// GET /jira/issue  query {pageNum,pageSize,projectId,issueTypeId,statusId,assigneeId,priority,sprintId,epicId,parentId,title,issueNo,inBacklog,beginTime,endTime}
export function listIssues(params) {
  return http.get('/jira/issue', params)
}

export function getIssue(issueId) {
  return http.get(`/jira/issue/${issueId}`)
}

// POST /jira/issue  body {projectId,issueTypeId,title,description,assigneeId,priority,epicId,parentId,componentId,labelIds,startDate,dueDate,estimateHours}
export function addIssue(data) {
  return http.post('/jira/issue', data)
}

// PUT /jira/issue  body {issueId, ...}
export function editIssue(data) {
  return http.put('/jira/issue', data)
}

// DELETE /jira/issue/{ids}
export function delIssue(ids) {
  return http.del(`/jira/issue/${ids}`)
}

// GET /jira/issue/stat -> {total, TODO, DOING, DONE}
export function issueStat(params) {
  return http.get('/jira/issue/stat', params)
}

// GET /jira/issue/options?projectId= -> {types,statuses,labels,epics,components}
export function issueOptions(projectId) {
  return http.get('/jira/issue/options', { projectId })
}

/* -------------------------------- 自定义字段 -------------------------------- */

// GET /jira/field?projectId= -> [{fieldId,fieldKey,name,fieldType,description,enabled,options,bindings}]
export function listFields(params) {
  return http.get('/jira/field', params)
}

// GET /jira/field/form?projectId=&issueTypeId= -> [{fieldId,fieldKey,name,fieldType,required,defaultValue,options}]
export function fieldForm(projectId, issueTypeId) {
  return http.get('/jira/field/form', { projectId, issueTypeId })
}

// POST /jira/field  body {fieldKey,name,fieldType,description,options:[{value}],bindings:[{projectId,issueTypeId,required,defaultValue}]}
export function addField(data) {
  return http.post('/jira/field', data)
}

// PUT /jira/field  body {fieldId,name,description,enabled}
export function editField(data) {
  return http.put('/jira/field', data)
}

// DELETE /jira/field/{ids}（级联删除选项/绑定/值）
export function delField(ids) {
  return http.del(`/jira/field/${ids}`)
}

// POST /jira/field/option  body {fieldId,projectId?,value}
export function addFieldOption(data) {
  return http.post('/jira/field/option', data)
}

// PUT /jira/field/option  body {optionId,value,sort}
export function editFieldOption(data) {
  return http.put('/jira/field/option', data)
}

// DELETE /jira/field/option/{optionId}（被引用时后端拒绝）
export function delFieldOption(optionId) {
  return http.del(`/jira/field/option/${optionId}`)
}

// PUT /jira/field/binding  body {fieldId,projectId,bindings:[{issueTypeId,required,defaultValue}]}
export function saveFieldBindings(data) {
  return http.put('/jira/field/binding', data)
}

/* ---------------------------- JQL 搜索与快速搜索 ---------------------------- */

// GET /jira/search  query {jql, pageNum, pageSize}（page<=0 或 size<=0 全量）
export function searchIssues(params) {
  return http.get('/jira/search', params)
}

// GET /jira/search/quick  query {keyword, pageNum, pageSize}（编号精确 > 标题 > 标签）
export function quickSearchIssues(params) {
  return http.get('/jira/search/quick', params)
}

/* -------------------------------- 筛选器 -------------------------------- */

// GET /jira/filter -> [{filterId,name,jql,shared,createBy}]（本人创建 + 全部共享）
export function listFilters() {
  return http.get('/jira/filter')
}

// POST /jira/filter  body {name, jql, shared}（需 jira:filter:add 权限）
export function addFilter(data) {
  return http.post('/jira/filter', data)
}

// PUT /jira/filter  body {filterId, name?, jql?, shared?}
export function editFilter(data) {
  return http.put('/jira/filter', data)
}

// DELETE /jira/filter/{ids}
export function delFilter(ids) {
  return http.del(`/jira/filter/${ids}`)
}

/* --------------------------------- 评论 --------------------------------- */

// GET /jira/comment/list?issueId= -> [{commentId,content,mentions,editedFlag,authorName,mentionNames,createTime}]
export function listComments(issueId) {
  return http.get('/jira/comment/list', { issueId })
}

// POST /jira/comment  body {issueId, content}（需 jira:comment:add；@提及后端解析联动通知）
export function addComment(data) {
  return http.post('/jira/comment', data)
}

// PUT /jira/comment  body {commentId, content}（仅本人，置"已编辑"）
export function editComment(data) {
  return http.put('/jira/comment', data)
}

// DELETE /jira/comment/{commentId}（逻辑删除）
export function delComment(commentId) {
  return http.del(`/jira/comment/${commentId}`)
}

/* --------------------------------- 附件 --------------------------------- */

// GET /jira/attachment/list?issueId= -> [{attachmentId,fileName,storePath,fileSize,contentType,uploaderName,createTime}]
export function listAttachments(issueId) {
  return http.get('/jira/attachment/list', { issueId })
}

// POST /jira/attachment/upload  multipart {issueId, files}（单文件 60MB / 合计 120MB）
export function uploadAttachments(issueId, files, onProgress) {
  const form = new FormData()
  form.append('issueId', String(issueId))
  files.forEach((f) => form.append('files', f))
  return http.post('/jira/attachment/upload', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300000,
    onUploadProgress: onProgress
  })
}

// GET /jira/attachment/download/{attachmentId}  blob（登录态下载，保留原文件名）
export function downloadAttachment(attachmentId) {
  return http.get(`/jira/attachment/download/${attachmentId}`, {}, { responseType: 'blob' })
}

// DELETE /jira/attachment/{attachmentId}（需 jira:attachment:remove，逻辑删除）
export function delAttachment(attachmentId) {
  return http.del(`/jira/attachment/${attachmentId}`)
}

/* -------------------------------- 关注者 -------------------------------- */

// GET /jira/watcher/{issueId} -> {watchers:[{userId,userName,nickname}], watching:bool}
export function issueWatchers(issueId) {
  return http.get(`/jira/watcher/${issueId}`)
}

// POST /jira/watcher/{issueId}  关注（幂等）
export function watchIssue(issueId) {
  return http.post(`/jira/watcher/${issueId}`)
}

// DELETE /jira/watcher/{issueId}  取关
export function unwatchIssue(issueId) {
  return http.del(`/jira/watcher/${issueId}`)
}

/* ------------------------------- 站内通知 ------------------------------- */

// GET /jira/notification  query {pageNum,pageSize,eventType,readFlag}（仅本人，issueId 供跳转）
export function listNotifications(params) {
  return http.get('/jira/notification', params)
}

// GET /jira/notification/unread-count -> Long（顶栏徽标 60s 轮询）
export function notificationUnreadCount() {
  return http.get('/jira/notification/unread-count')
}

// PUT /jira/notification/read/{ids}  批量标记已读
export function readNotifications(ids) {
  return http.put(`/jira/notification/read/${ids.join(',')}`)
}

// PUT /jira/notification/read-all  全部已读
export function readAllNotifications() {
  return http.put('/jira/notification/read-all')
}

// GET /jira/notification/mail-prefs -> {eventTypes:[...]}（默认仅提及/指派）
export function mailPrefs() {
  return http.get('/jira/notification/mail-prefs')
}

// PUT /jira/notification/mail-prefs  body {eventTypes:[...]}
export function saveMailPrefs(eventTypes) {
  return http.put('/jira/notification/mail-prefs', { eventTypes })
}

/* --------------------------------- Sprint --------------------------------- */
//   Sprint /jira/sprint  GET 列表?projectId= / POST / PUT / DELETE /jira/sprint/{sprintId}
//   PUT /jira/sprint/start/{sprintId}  PUT /jira/sprint/close/{sprintId}  PUT /jira/sprint/plan

// GET /jira/sprint?projectId= -> [{sprintId,name,goal,startDate,endDate,status,issueCount,openCount}]
export function listSprints(projectId) {
  return http.get('/jira/sprint', { projectId })
}

export function addSprint(data) {
  return http.post('/jira/sprint', data)
}

export function editSprint(data) {
  return http.put('/jira/sprint', data)
}

export function delSprint(sprintId) {
  return http.del(`/jira/sprint/${sprintId}`)
}

// PUT /jira/sprint/start/{sprintId}（须已设置起止日期；项目单活跃约束）
export function startSprint(sprintId) {
  return http.put(`/jira/sprint/start/${sprintId}`)
}

// PUT /jira/sprint/close/{sprintId}  body {moveTo: 'BACKLOG' | 目标sprintId}
export function closeSprint(sprintId, moveTo) {
  return http.put(`/jira/sprint/close/${sprintId}`, { moveTo })
}

// PUT /jira/sprint/plan  body {sprintId, issueIds, action: 'ADD'|'REMOVE'}
export function planSprint(sprintId, issueIds, action) {
  return http.put('/jira/sprint/plan', { sprintId, issueIds, action })
}

/* -------------------------------- Backlog -------------------------------- */

// GET /jira/backlog?projectId= -> Issue[]（按 backlog_rank 升序，刷新后顺序保持）
export function listBacklog(projectId) {
  return http.get('/jira/backlog', { projectId })
}

// PUT /jira/backlog/rank  body {issueId, prevIssueId, nextIssueId}（拖拽排序持久化）
export function backlogRank(issueId, prevIssueId, nextIssueId) {
  return http.put('/jira/backlog/rank', { issueId, prevIssueId, nextIssueId })
}

/* --------------------------------- 看板 --------------------------------- */
//   看板 /jira/board  GET 列表?projectId= / POST / PUT / DELETE /jira/board/{boardId}
//   列   /jira/board/column  POST / PUT / DELETE /jira/board/column/{columnId}
//   数据 /jira/board/data?boardId=&sprintId=&assigneeId=&issueTypeId=&epicId=&labelId=
//   拖拽 /jira/board/card/move  PUT

// GET /jira/board?projectId= -> [{boardId,name,type,swimlane,columns:[...]}]
export function listBoards(projectId) {
  return http.get('/jira/board', { projectId })
}

export function addBoard(data) {
  return http.post('/jira/board', data)
}

export function editBoard(data) {
  return http.put('/jira/board', data)
}

export function delBoard(boardId) {
  return http.del(`/jira/board/${boardId}`)
}

export function addBoardColumn(data) {
  return http.post('/jira/board/column', data)
}

export function editBoardColumn(data) {
  return http.put('/jira/board/column', data)
}

export function delBoardColumn(columnId) {
  return http.del(`/jira/board/column/${columnId}`)
}

// GET /jira/board/data -> {board, sprint, columns:[{columnId,name,statusId,wipLimit,cardCount,overWip}], cards:[Issue]}
export function boardData(params) {
  return http.get('/jira/board/data', params)
}

// PUT /jira/board/card/move  body {issueId, columnId, prevIssueId, nextIssueId}（跨列=转迁）
export function moveBoardCard(issueId, columnId, prevIssueId, nextIssueId) {
  return http.put('/jira/board/card/move', { issueId, columnId, prevIssueId, nextIssueId })
}

/* ------------------------------- Epic 面板 ------------------------------- */

// GET /jira/epic/stat?projectId= -> [{epicId,name,color,total,done,doneRate}]（含"无 Epic"分组）
export function epicStat(projectId) {
  return http.get('/jira/epic/stat', { projectId })
}

/* ------------------------------ 版本与路线图 ------------------------------ */
//   版本 /jira/version  GET 列表?projectId=&includeArchived= / GET /{versionId}（详情含统计）
//                       POST / PUT / DELETE /{versionId}?confirmed=
//   发布 PUT /jira/version/release/{versionId}  body {allowLeftover}
//   归档 PUT /jira/version/archive/{versionId}
//   说明 PUT /jira/version/notes  body {versionId, notesMd} / PUT /jira/version/notes/generate/{versionId}
//   路线图 GET /jira/version/roadmap?projectId=&assigneeId=

// GET /jira/version?projectId= -> [{versionId,name,releaseDate,description,status,releasedAt,issueCount,doneCount,openCount,affectedCount}]
export function listVersions(projectId, includeArchived) {
  return http.get('/jira/version', { projectId, includeArchived: includeArchived ? 1 : undefined })
}

// GET /jira/version/{versionId} -> 版本 + fixStat{total,TODO,DOING,DONE} + fixIssues:[...]
export function getVersion(versionId) {
  return http.get(`/jira/version/${versionId}`)
}

export function addVersion(data) {
  return http.post('/jira/version', data)
}

export function editVersion(data) {
  return http.put('/jira/version', data)
}

// DELETE /jira/version/{versionId}?confirmed=true（有关联时确认逻辑删除）
export function delVersion(versionId, confirmed) {
  return http.del(`/jira/version/${versionId}${confirmed ? '?confirmed=true' : ''}`)
}

// PUT /jira/version/release/{versionId}  body {allowLeftover}（未完成修复 Issue 须移出或允许遗留）
export function releaseVersion(versionId, allowLeftover) {
  return http.put(`/jira/version/release/${versionId}`, { allowLeftover })
}

export function archiveVersion(versionId) {
  return http.put(`/jira/version/archive/${versionId}`)
}

// PUT /jira/version/notes  body {versionId, notesMd}（发布后只读快照不可改）
export function saveVersionNotes(versionId, notesMd) {
  return http.put('/jira/version/notes', { versionId, notesMd })
}

// PUT /jira/version/notes/generate/{versionId} -> 按类型分组的草稿（含编号与标题）
export function generateVersionNotes(versionId) {
  return http.put(`/jira/version/notes/generate/${versionId}`)
}

// GET /jira/version/roadmap?projectId=&assigneeId= -> {versions, epics, issues:[{...,startDate,dueDate,overdue}], today}
export function versionRoadmap(projectId, assigneeId) {
  return http.get('/jira/version/roadmap', { projectId, assigneeId })
}

/* ------------------------- 状态流转与自动化（任务组 7） ------------------------- */
//   转迁规则 /jira/transition    GET 列表?projectId= / GET available?issueId= / POST / PUT / DELETE /{ids}
//   转迁执行   /jira/issue/transition  PUT（补填必填字段）/ PUT /jira/issue/transition/bulk
//   变更历史 /jira/issue/history/{issueId}
//   自动化   /jira/automation     GET 列表?projectId= / POST / PUT / PUT enable/{id}/{0|1} / DELETE /{ids}
//   Webhook /jira/webhook        GET 列表?projectId= / GET log?webhookId= / POST / PUT / PUT enable / DELETE /{ids}

// GET /jira/transition?projectId= -> [{transitionId,projectId,fromStatusId,toStatusId,name,allowedRoles,conditionExpr,requiredFields,workflowDefId,fromStatusName,toStatusName}]
export function listTransitions(projectId) {
  return http.get('/jira/transition', { projectId })
}

// GET /jira/transition/available?issueId= -> 按当前状态可用转迁（含 requiredFieldList）
export function availableTransitions(issueId) {
  return http.get('/jira/transition/available', { issueId })
}

export function addTransition(data) {
  return http.post('/jira/transition', data)
}

export function editTransition(data) {
  return http.put('/jira/transition', data)
}

export function delTransition(ids) {
  return http.del(`/jira/transition/${ids}`)
}

// PUT /jira/issue/transition  body {issueId, statusId, ...补填必填字段}（校验链失败回弹提示）
export function executeTransition(data) {
  return http.put('/jira/issue/transition', data)
}

// PUT /jira/issue/transition/bulk  body {issueIds, toStatusId}（聚合一条通知，任一失败整体回滚）
export function bulkTransition(issueIds, toStatusId) {
  return http.put('/jira/issue/transition/bulk', { issueIds, toStatusId })
}

// GET /jira/issue/history/{issueId} -> [{historyId,fieldName,oldValue,newValue,operator,source,sourceLabel,createTime}]
export function issueHistory(issueId) {
  return http.get(`/jira/issue/history/${issueId}`)
}

// 自动化规则
export function listAutomation(projectId) {
  return http.get('/jira/automation', { projectId })
}

export function addAutomation(data) {
  return http.post('/jira/automation', data)
}

export function editAutomation(data) {
  return http.put('/jira/automation', data)
}

export function enableAutomation(ruleId, enabled) {
  return http.put(`/jira/automation/enable/${ruleId}/${enabled ? 1 : 0}`)
}

export function delAutomation(ids) {
  return http.del(`/jira/automation/${ids}`)
}

// Webhook
export function listWebhooks(projectId) {
  return http.get('/jira/webhook', { projectId })
}

export function webhookLogs(webhookId) {
  return http.get('/jira/webhook/log', { webhookId })
}

export function addWebhook(data) {
  return http.post('/jira/webhook', data)
}

export function editWebhook(data) {
  return http.put('/jira/webhook', data)
}

export function enableWebhook(webhookId, enabled) {
  return http.put(`/jira/webhook/enable/${webhookId}/${enabled ? 1 : 0}`)
}

export function delWebhook(ids) {
  return http.del(`/jira/webhook/${ids}`)
}

/* ------------------------- 工时与 work 桥接（任务组 9） ------------------------- */
//   工时   /jira/worklog           GET list?issueId= / POST 登记reg / PUT 编辑 / DELETE /{worklogId}
//   报表   /jira/worklog/report    GET ?projectId=&sprintId=&assigneeId=&issueId=&beginDate=&endDate=
//   开关   /jira/worklog/sync-status  GET 状态 / PUT 设置（关闭期间产生的登记不回补）
//   关联   /jira/issue/work-task   POST 关联 work_task / DELETE /{issueId} 解绑（单关联上限）

// GET /jira/worklog/list?issueId= -> {issueId,issueNo,issueTitle,estimateHours,remainingHours,totalHours,logs:[...]}
export function issueWorklogs(issueId) {
  return http.get('/jira/worklog/list', { issueId })
}

// POST /jira/worklog  body {issueId, workDate, hoursSpent, note, remainingAfter?}
export function addWorklog(data) {
  return http.post('/jira/worklog', data)
}

// PUT /jira/worklog  body {worklogId, workDate, hoursSpent, note, remainingAfter?}
export function editWorklog(data) {
  return http.put('/jira/worklog', data)
}

export function delWorklog(worklogId) {
  return http.del(`/jira/worklog/${worklogId}`)
}

// GET /jira/worklog/report -> {rows, count, totalHours, byDay:[{workDate,hours}], byUser:[{assigneeName,hours}]}
export function worklogReport(params) {
  return http.get('/jira/worklog/report', params)
}

// GET /jira/worklog/sync-status -> {enabled}
export function worklogSyncStatus() {
  return http.get('/jira/worklog/sync-status')
}

// PUT /jira/worklog/sync-status  body {enabled}
export function setWorklogSync(enabled) {
  return http.put('/jira/worklog/sync-status', { enabled })
}

// POST /jira/issue/work-task  body {issueId, taskId}（每个 Issue 只能关联一个工作任务）
export function linkWorkTask(issueId, taskId) {
  return http.post('/jira/issue/work-task', { issueId, taskId })
}

// DELETE /jira/issue/work-task/{issueId}（解除关联，不动 work_task）
export function unlinkWorkTask(issueId) {
  return http.del(`/jira/issue/work-task/${issueId}`)
}

/* ------------------------- 报表与导入导出（任务组 10） ------------------------- */
//   报表  /jira/report            GET dashboard|burndown|velocity|cumulative
//   导出  /jira/issue/export      GET（当前筛选/JQL，CSV，UTF-8 with BOM，需 jira:issue:export）
//   导入  /jira/issue/import      GET template / POST 上传（逐行校验整批回滚，需 jira:issue:import）

// GET /jira/report/dashboard?projectId=&beginDate=&endDate=
//   -> {total, category[{category,name,value}], byAssignee[{name,value}], byPriority[{name,value}], trend{dates,created,done}}
export function reportDashboard(params) {
  return http.get('/jira/report/dashboard', params)
}

// GET /jira/report/burndown?sprintId=&metric=COUNT|HOURS&skipWeekend=0|1
//   -> {sprint, metric, dates, actual, ideal, total}（Sprint 关闭后固定）
export function reportBurndown(params) {
  return http.get('/jira/report/burndown', params)
}

// GET /jira/report/velocity?projectId=&count=&metric=COUNT|HOURS
//   -> {metric, sprints[{...,value}], average, enough}（enough=false 时显示占位提示）
export function reportVelocity(params) {
  return http.get('/jira/report/velocity', params)
}

// GET /jira/report/cumulative?projectId=&beginDate=&endDate=（近 30/90 天或自定义）
//   -> {beginDate, endDate, dates, TODO[], DOING[], DONE[]}
export function reportCumulative(params) {
  return http.get('/jira/report/cumulative', params)
}

// GET /jira/issue/export  query 与列表一致（可含 jql）  blob（BOM CSV）
export function exportIssues(params) {
  return http.get('/jira/issue/export', params, { responseType: 'blob' })
}

// GET /jira/issue/import/template  blob（列头+示例行）
export function importTemplate() {
  return http.get('/jira/issue/import/template', {}, { responseType: 'blob' })
}

// POST /jira/issue/import  multipart {projectId, file} -> {imported, issueNos}
export function importIssues(projectId, file) {
  const form = new FormData()
  form.append('projectId', String(projectId))
  form.append('file', file)
  return http.post('/jira/issue/import', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300000
  })
}

/* ------------------------- AI 辅助（任务组 11） ------------------------- */
//   全部入口需 jira:ai:run；无可用模型时返回友好业务错误（不 500）
//   建议 / AI 建议      POST /jira/ai/suggest           body {projectId, title, description}
//   查重                POST /jira/ai/duplicate         body {projectId, title, description, excludeIssueId}
//   Sprint 总结         POST /jira/ai/sprint-summary/{sprintId}（保存 summary_md，可重新生成）
//   发布说明润色        POST /jira/ai/notes-polish/{versionId}（仅返回文本，用户确认后保存）
//   评论摘要            POST /jira/ai/comment-summary/{issueId}（评论超 20 条，即时生成）

// POST /jira/ai/suggest -> {typeName, typeId, priorityLabel, priorityValue, reason}（不自动写入表单）
export function aiSuggest(data) {
  return http.post('/jira/ai/suggest', data)
}

// POST /jira/ai/duplicate -> [{issueId, issueNo, title, score, reason}]（Top N，不阻塞保存）
export function aiDuplicate(data) {
  return http.post('/jira/ai/duplicate', data)
}

// POST /jira/ai/sprint-summary/{sprintId} -> Sprint（含 summaryMd）
export function aiSprintSummary(sprintId) {
  return http.post(`/jira/ai/sprint-summary/${sprintId}`)
}

// POST /jira/ai/notes-polish/{versionId} -> String（润色后的 Markdown 文本）
export function aiPolishNotes(versionId) {
  return http.post(`/jira/ai/notes-polish/${versionId}`)
}

// POST /jira/ai/comment-summary/{issueId} -> String（摘要 Markdown，不落库）
export function aiCommentSummary(issueId) {
  return http.post(`/jira/ai/comment-summary/${issueId}`)
}

/* ------------------- 维护入口（验收缺口 G1-G6 补齐） ------------------- */
//   Epic   /jira/epic           GET 列表?projectId= / GET stat / POST / PUT / DELETE /jira/epic/{ids}
//   标签   /jira/label           GET 列表?projectId= / POST / PUT / DELETE /jira/label/{ids}
//   组件   /jira/component       GET 列表?projectId= / POST / PUT / DELETE /jira/component/{ids}
//   类型   /jira/issue-type      GET 列表?projectId= / POST / PUT / DELETE /jira/issue-type/{ids}
//   状态   /jira/status          GET 列表?projectId= / POST / PUT / DELETE /jira/status/{ids}
//   关联   /jira/issue/link      GET list?issueId= / POST / DELETE /jira/issue/link/{linkId}

// GET /jira/epic?projectId= -> [{epicId,projectId,name,color,status,done}]（含未挂 Issue 的）
export function listEpics(projectId) {
  return http.get('/jira/epic', { projectId })
}

// POST /jira/epic  body {projectId, name, color}
export function addEpic(data) {
  return http.post('/jira/epic', data)
}

// PUT /jira/epic  body {epicId, name?, color?, status?, done?}
export function editEpic(data) {
  return http.put('/jira/epic', data)
}

// DELETE /jira/epic/{ids}（引用其的 Issue 置空 Epic 后逻辑删除）
export function delEpic(ids) {
  return http.del(`/jira/epic/${ids}`)
}

// GET /jira/label?projectId= -> [{labelId,projectId,name,color}]
export function listLabels(projectId) {
  return http.get('/jira/label', { projectId })
}

// POST /jira/label  body {projectId, name, color}
export function addLabel(data) {
  return http.post('/jira/label', data)
}

// PUT /jira/label  body {labelId, name?, color?}
export function editLabel(data) {
  return http.put('/jira/label', data)
}

// DELETE /jira/label/{ids}（从所有 Issue 的标签中移除）
export function delLabel(ids) {
  return http.del(`/jira/label/${ids}`)
}

// GET /jira/component?projectId= -> [{componentId,projectId,name,description,defaultAssigneeId,defaultAssigneeName}]
export function listComponents(projectId) {
  return http.get('/jira/component', { projectId })
}

// POST /jira/component  body {projectId, name, description, defaultAssigneeId}
export function addComponent(data) {
  return http.post('/jira/component', data)
}

// PUT /jira/component  body {componentId, name?, description?, defaultAssigneeId?}
export function editComponent(data) {
  return http.put('/jira/component', data)
}

// DELETE /jira/component/{ids}（引用其的 Issue 置空组件归属）
export function delComponent(ids) {
  return http.del(`/jira/component/${ids}`)
}

// GET /jira/issue-type?projectId= -> [{typeId,projectId,name,icon,color,enableSubtask,enabled,sort}]（含已停用）
export function listIssueTypes(projectId) {
  return http.get('/jira/issue-type', { projectId })
}

// POST /jira/issue-type  body {projectId, name, icon?, color?, enableSubtask?}
export function addIssueType(data) {
  return http.post('/jira/issue-type', data)
}

// PUT /jira/issue-type  body {typeId, name?, icon?, color?, enableSubtask?, enabled?, sort?}
export function editIssueType(data) {
  return http.put('/jira/issue-type', data)
}

// DELETE /jira/issue-type/{ids}（被 Issue/字段绑定引用时后端拒绝）
export function delIssueType(ids) {
  return http.del(`/jira/issue-type/${ids}`)
}

// GET /jira/status?projectId= -> [{statusId,projectId,name,category,sort}]
export function listStatuses(projectId) {
  return http.get('/jira/status', { projectId })
}

// POST /jira/status  body {projectId, name, category: TODO|DOING|DONE, sort?}
export function addStatus(data) {
  return http.post('/jira/status', data)
}

// PUT /jira/status  body {statusId, name?, category?, sort?}
export function editStatus(data) {
  return http.put('/jira/status', data)
}

// DELETE /jira/status/{ids}（被 Issue/转迁规则/看板列引用时后端拒绝）
export function delStatus(ids) {
  return http.del(`/jira/status/${ids}`)
}

// GET /jira/issue/link/list?issueId= -> [{linkId,linkType,direction:OUT|IN,issueId,issueNo,title,typeName,statusName,statusCategory,assigneeName}]
//   双向：A 阻塞 B 时，A 侧 direction=OUT，B 侧 direction=IN（被 A 阻塞）
export function issueLinks(issueId) {
  return http.get('/jira/issue/link/list', { issueId })
}

// POST /jira/issue/link  body {fromIssueId, toIssueId, linkType: BLOCKS|DUPLICATES|RELATES}
export function addIssueLink(fromIssueId, toIssueId, linkType) {
  return http.post('/jira/issue/link', { fromIssueId, toIssueId, linkType })
}

// DELETE /jira/issue/link/{linkId}
export function delIssueLink(linkId) {
  return http.del(`/jira/issue/link/${linkId}`)
}
