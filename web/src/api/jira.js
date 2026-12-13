import { http } from '@/utils/request'

/**
 * JIRA 项目管理
 *   项目   /jira/project           GET 列表 / POST 新增 / PUT 修改 / DELETE /jira/project/{ids}
 *   成员   /jira/project/member    GET /jira/project/member/{projectId} / POST / PUT / DELETE /jira/project/member/{memberId}
 *   Issue  /jira/issue             GET 列表 / POST 新增 / PUT 修改 / DELETE /jira/issue/{ids}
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
