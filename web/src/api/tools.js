import { http } from '@/utils/request'

/**
 * 工具/插件注册中心
 *   列表    /tools               GET 分页  query {pageNum,pageSize,keyword,toolType,status}
 *   下拉    /tools/options       GET 启用工具选项
 *   详情    /tools/{toolId}      GET
 *   新增    /tools               POST body ToolDefinition
 *   修改    /tools               PUT
 *   删除    /tools/{ids}         DELETE
 *   启停    /tools/{toolId}/status/{status}  PUT
 *   试运行  /tools/{toolId}/test POST body {args}
 *   导入    /tools/import/openapi POST body {content} -> {imported,skipped,count}
 */

// GET /tools  query {pageNum,pageSize,keyword,toolType,status}
export function listTools(params) {
  return http.get('/tools', params)
}

// GET /tools/options  启用 + 本部门数据范围
export function toolOptions() {
  return http.get('/tools/options')
}

// GET /tools/{toolId}
export function getTool(toolId) {
  return http.get(`/tools/${toolId}`)
}

// POST /tools  body ToolDefinition
export function addTool(data) {
  return http.post('/tools', data)
}

// PUT /tools  body {toolId, ...}
export function editTool(data) {
  return http.put('/tools', data)
}

// DELETE /tools/{ids}
export function delTool(ids) {
  return http.del(`/tools/${ids}`)
}

// PUT /tools/{toolId}/status/{status}
export function changeToolStatus(toolId, status) {
  return http.put(`/tools/${toolId}/status/${status}`)
}

// POST /tools/{toolId}/test  body {args}
export function testTool(toolId, args) {
  return http.post(`/tools/${toolId}/test`, { args })
}

// POST /tools/import/openapi  body {content}
export function importOpenApi(content) {
  return http.post('/tools/import/openapi', { content })
}
