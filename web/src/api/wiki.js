import { http } from '@/utils/request'

/**
 * Wiki 文档中心（空间 / 页面树 / 附件 / AST 清单导入）
 *
 * 所有路径走 request.js 的 /api baseURL，成功后 resolve 的是响应体中的 data。
 * 字段命名与后端 JSON 一致，使用 camelCase。
 */

/* ------------------------------ 空间 ------------------------------ */

// GET /wiki/space/list  query {pageNum,pageSize,spaceCode,spaceName,status}
export function listWikiSpaces(params) {
  return http.get('/wiki/space/list', params)
}

// GET /wiki/space/{spaceId}
export function getWikiSpace(spaceId) {
  return http.get(`/wiki/space/${spaceId}`)
}

// POST /wiki/space  body {spaceCode,spaceName,spaceType,description}
export function addWikiSpace(data) {
  return http.post('/wiki/space', data)
}

// PUT /wiki/space  body {spaceId,spaceName,spaceType,description,status}
export function editWikiSpace(data) {
  return http.put('/wiki/space', data)
}

// DELETE /wiki/space/{spaceId}
export function delWikiSpace(spaceId) {
  return http.del(`/wiki/space/${spaceId}`)
}

/* ------------------------------ 页面 ------------------------------ */

// GET /wiki/page/list  query {pageNum,pageSize,spaceId,docType,sourceType,title}
export function listWikiPages(params) {
  return http.get('/wiki/page/list', params)
}

// GET /wiki/page/tree  query {spaceId}
export function wikiPageTree(spaceId) {
  return http.get('/wiki/page/tree', { spaceId })
}

// GET /wiki/page/{pageId}
export function getWikiPage(pageId) {
  return http.get(`/wiki/page/${pageId}`)
}

// POST /wiki/page  body {spaceId,parentId,title,docType,content,sortOrder}
export function addWikiPage(data) {
  return http.post('/wiki/page', data)
}

// PUT /wiki/page  body {pageId,title,docType,content,parentId,sortOrder}
export function editWikiPage(data) {
  return http.put('/wiki/page', data)
}

// PUT /wiki/page/move  body {pageId,parentId}
export function moveWikiPage(data) {
  return http.put('/wiki/page/move', data)
}

// PUT /wiki/page/order  body {parentId,pageIds:[]}
export function orderWikiPages(data) {
  return http.put('/wiki/page/order', data)
}

// DELETE /wiki/page/{pageId}
export function delWikiPage(pageId) {
  return http.del(`/wiki/page/${pageId}`)
}

/* ------------------------------ 附件 ------------------------------ */

/**
 * POST /wiki/attachment/upload  multipart：file + pageId
 * @param {number} pageId 页面ID
 * @param {File} file 文件
 * @param {(e: ProgressEvent) => void} [onProgress] 上传进度回调
 */
export function uploadWikiAttachment(pageId, file, onProgress) {
  const form = new FormData()
  form.append('pageId', String(pageId))
  form.append('file', file)
  return http.post('/wiki/attachment/upload', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300000,
    onUploadProgress: onProgress
  })
}

// GET /wiki/attachment/list  query {pageId}
export function listWikiAttachments(pageId) {
  return http.get('/wiki/attachment/list', { pageId })
}

// GET /wiki/attachment/download/{attachmentId}  文件流
export function downloadWikiAttachment(attachmentId) {
  return http.get(`/wiki/attachment/download/${attachmentId}`, undefined, { responseType: 'blob' })
}

// DELETE /wiki/attachment/{attachmentId}
export function delWikiAttachment(attachmentId) {
  return http.del(`/wiki/attachment/${attachmentId}`)
}

/* ------------------------------ AST ------------------------------ */

/**
 * POST /wiki/ast/import  body {spaceId?,repoId,commitId,blocks:[...]}
 * spaceId 缺省时后端自动选择唯一的 CODE 空间
 * 返回 {repoId,pagesCreated,pagesUpdated,blocksUpserted,blocksStaled}
 */
export function importWikiAstManifest(data) {
  return http.post('/wiki/ast/import', data)
}

// GET /wiki/ast/block/list  query {pageId,status}
export function listWikiAstBlocks(params) {
  return http.get('/wiki/ast/block/list', params)
}
