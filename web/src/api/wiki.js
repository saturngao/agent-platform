import { http } from '@/utils/request'

/**
 * Wiki 知识空间
 *   空间   /wiki/space              GET 列表 / POST 新增 / PUT 修改 / DELETE /wiki/space/{ids}
 *   成员   /wiki/space/member       GET /wiki/space/member/{spaceId} / POST / PUT / DELETE /wiki/space/member/{memberId}
 *   页面   /wiki/page               POST create / PUT update / GET detail / tree / breadcrumb / move / sort / search / versions
 *   附件   /wiki/attachment         GET list?pageId= / POST upload / GET download|view/{id} / DELETE /{id}
 */

/* ---------------------------------- 空间 ---------------------------------- */

// GET /wiki/space  query {pageNum,pageSize,name,spaceKey,visibility}
export function listSpaces(params) {
  return http.get('/wiki/space', params)
}

// GET /wiki/space/all  下拉（不分页）
export function allSpaces(params) {
  return http.get('/wiki/space/all', params)
}

// GET /wiki/space/key/{spaceKey}  静态路由 /wiki/page/:spaceKey 用
export function getSpaceByKey(spaceKey) {
  return http.get(`/wiki/space/key/${spaceKey}`)
}

export function getSpace(spaceId) {
  return http.get(`/wiki/space/${spaceId}`)
}

// GET /wiki/space/jira/{projectId}  Issue 详情"相关文档"入口（未关联返回 null）
export function findSpaceByJiraProject(projectId) {
  return http.get(`/wiki/space/jira/${projectId}`)
}

// POST /wiki/space  body {spaceKey, name, description, icon, visibility, jiraProjectId}
export function addSpace(data) {
  return http.post('/wiki/space', data)
}

// PUT /wiki/space  body {spaceId, name, description, icon, visibility, jiraProjectId}
export function editSpace(data) {
  return http.put('/wiki/space', data)
}

// DELETE /wiki/space/{ids}
export function delSpace(ids) {
  return http.del(`/wiki/space/${ids}`)
}

/* ---------------------------------- 空间成员 ---------------------------------- */

// GET /wiki/space/member/{spaceId} -> [{memberId,userId,role,username,nickname}]
export function spaceMembers(spaceId) {
  return http.get(`/wiki/space/member/${spaceId}`)
}

// POST /wiki/space/member  body {spaceId, userId, role}
export function addSpaceMember(data) {
  return http.post('/wiki/space/member', data)
}

// PUT /wiki/space/member  body {memberId, role}
export function editSpaceMember(data) {
  return http.put('/wiki/space/member', data)
}

export function delSpaceMember(memberId) {
  return http.del(`/wiki/space/member/${memberId}`)
}

/* ---------------------------------- 页面 ---------------------------------- */

// POST /wiki/page  body {spaceId, parentId, title, content, changeNote}
export function createPage(data) {
  return http.post('/wiki/page', data)
}

// PUT /wiki/page  body {pageId, baseVersion, title, content, changeNote}
// 冲突时后端返回"页面已被他人修改，请刷新后重试"
export function updatePage(data) {
  return http.put('/wiki/page', data)
}

// GET /wiki/page/{pageId}  含 content / lastEditorName
export function getPage(pageId) {
  return http.get(`/wiki/page/${pageId}`)
}

// GET /wiki/page/tree/{spaceId}  平铺列表（前端组树）
export function pageTree(spaceId) {
  return http.get(`/wiki/page/tree/${spaceId}`)
}

// GET /wiki/page/breadcrumb/{pageId}
export function breadcrumb(pageId) {
  return http.get(`/wiki/page/breadcrumb/${pageId}`)
}

// GET /wiki/page/home/{spaceId}  {spaceKey, homePageId}
export function pageHome(spaceId) {
  return http.get(`/wiki/page/home/${spaceId}`)
}

// PUT /wiki/page/move/{pageId}/{targetParentId}  targetParentId=0 表示移到根级
export function movePage(pageId, targetParentId) {
  return http.put(`/wiki/page/move/${pageId}/${targetParentId}`)
}

// PUT /wiki/page/sort  body {spaceId, parentId, orderedPageIds}
export function sortPages(data) {
  return http.put('/wiki/page/sort', data)
}

// GET /wiki/page/search?kw=&spaceId=  结果含标题/面包屑/更新时间
export function searchPages(kw, spaceId) {
  return http.get('/wiki/page/search', { kw, spaceId })
}

// GET /wiki/page/versions/{pageId}  版本号降序
export function pageVersions(pageId) {
  return http.get(`/wiki/page/versions/${pageId}`)
}

// GET /wiki/page/version/{pageId}/{version}  查看历史版本内容
export function pageVersion(pageId, version) {
  return http.get(`/wiki/page/version/${pageId}/${version}`)
}

// DELETE /wiki/page/{pageId}
export function delPage(pageId) {
  return http.del(`/wiki/page/${pageId}`)
}

/* ---------------------------------- 附件 ---------------------------------- */

// GET /wiki/attachment/list?pageId=
export function listAttachments(pageId) {
  return http.get('/wiki/attachment/list', { pageId })
}

// POST /wiki/attachment/upload  multipart：spaceId + pageId + usage(INLINE/FILE) + files
export function uploadAttachments(spaceId, pageId, usage, files) {
  const form = new FormData()
  form.append('spaceId', String(spaceId))
  form.append('pageId', String(pageId))
  form.append('usage', usage)
  files.forEach((f) => form.append('files', f))
  return http.post('/wiki/attachment/upload', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300000
  })
}

// 内嵌图片 src：站内相对地址（登录态加载）
export function attachmentViewUrl(attachmentId) {
  return `/api/wiki/attachment/view/${attachmentId}`
}

// GET /wiki/attachment/download/{attachmentId}  blob（登录态下载，保留原文件名）
export function downloadAttachment(attachmentId) {
  return http.get(`/wiki/attachment/download/${attachmentId}`, {}, { responseType: 'blob' })
}

// DELETE /wiki/attachment/{attachmentId}
export function delAttachment(attachmentId) {
  return http.del(`/wiki/attachment/${attachmentId}`)
}
