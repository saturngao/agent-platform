import { http } from '@/utils/request'

/**
 * 类 JIRA 项目管理
 *
 * 所有路径走 request.js 的 /api baseURL。
 */

/* 项目 */
export function listProjects(params) {
  return http.get('/pm/project', params)
}

export function getProject(projectId) {
  return http.get(`/pm/project/${projectId}`)
}

export function addProject(data) {
  return http.post('/pm/project', data)
}

export function editProject(data) {
  return http.put('/pm/project', data)
}

export function removeProject(projectId) {
  return http.del(`/pm/project/${projectId}`)
}

export function addProjectMember(projectId, data) {
  return http.post(`/pm/project/${projectId}/member`, data)
}

export function removeProjectMember(projectId, userId) {
  return http.del(`/pm/project/${projectId}/member/${userId}`)
}

/* 议题 */
export function listIssues(params) {
  return http.get('/pm/issue', params)
}

export function getIssue(issueId) {
  return http.get(`/pm/issue/${issueId}`)
}

export function addIssue(data) {
  return http.post('/pm/issue', data)
}

export function editIssue(data) {
  return http.put('/pm/issue', data)
}

// 有序议题 ID 列表：{ projectId, issueIds: [] }
export function reorderBacklog(data) {
  return http.post('/pm/issue/backlog/reorder', data)
}

export function moveIssueStatus(issueId, status) {
  return http.put(`/pm/issue/${issueId}/status`, null, { params: { status } })
}

/* Sprint */
export function listSprints(projectId) {
  return http.get('/pm/sprint', { projectId })
}

export function getSprint(sprintId) {
  return http.get(`/pm/sprint/${sprintId}`)
}

export function addSprint(data) {
  return http.post('/pm/sprint', data)
}

export function startSprint(sprintId) {
  return http.put(`/pm/sprint/${sprintId}/start`)
}

export function completeSprint(sprintId) {
  return http.put(`/pm/sprint/${sprintId}/complete`)
}

export function addIssueToSprint(sprintId, issueId) {
  return http.post(`/pm/sprint/${sprintId}/issue/${issueId}`)
}

export function removeIssueFromSprint(issueId) {
  return http.del(`/pm/sprint/issue/${issueId}`)
}

/* 关联 */
export function createLink(data) {
  return http.post('/pm/issue/link', data)
}

export function listLinks(issueId) {
  return http.get(`/pm/issue/link/${issueId}`)
}
