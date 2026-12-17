import { http } from '@/utils/request'

/**
 * 发布渠道（api-channel spec）
 *   密钥列表    /publish/apikey/list        GET  query {bizType,bizId}
 *   生成密钥    /publish/apikey/generate    POST body {bizType,bizId,name,expireTime,rateLimitPm}
 *                                          -> {keyId, apiKey(仅一次), keyPrefix, ...}
 *   吊销密钥    /publish/apikey/{keyId}/revoke  POST
 *   调用日志    /publish/apikey/{keyId}/logs     GET  query {limit}
 */

// GET /publish/apikey/list
export function listApiKeys(params) {
  return http.get('/publish/apikey/list', params)
}

// POST /publish/apikey/generate -> 完整密钥只在本次响应返回
export function generateApiKey(data) {
  return http.post('/publish/apikey/generate', data)
}

// POST /publish/apikey/{keyId}/revoke
export function revokeApiKey(keyId) {
  return http.post(`/publish/apikey/${keyId}/revoke`)
}

// GET /publish/apikey/{keyId}/logs
export function apiKeyLogs(keyId, limit) {
  return http.get(`/publish/apikey/${keyId}/logs`, { limit: limit || 50 })
}

/**
 * 应用广场（app-store spec）
 *   广场列表  /store/apps            GET  query {category,keyword,myFavorites}
 *   应用详情  /store/apps/{type}/{id} GET
 *   收藏      /store/apps/{type}/{id}/favorite POST query {on}
 *   使用工作流 /store/apps/WORKFLOW/{id}/run  POST body 入参
 *   使用智能体 /store/apps/AGENT/{id}/use     POST
 */

// GET /store/apps
export function listStoreApps(params) {
  return http.get('/store/apps', params)
}

// GET /store/apps/{bizType}/{bizId}
export function storeAppDetail(bizType, bizId) {
  return http.get(`/store/apps/${bizType}/${bizId}`)
}

// POST /store/apps/{bizType}/{bizId}/favorite?on=true|false
export function favoriteApp(bizType, bizId, on) {
  return http.post(`/store/apps/${bizType}/${bizId}/favorite?on=${on !== false}`)
}

// POST /store/apps/WORKFLOW/{bizId}/run  body = 入参
export function runStoreWorkflow(bizId, data) {
  return http.post(`/store/apps/WORKFLOW/${bizId}/run`, data || {})
}

// POST /store/apps/AGENT/{bizId}/use
export function useStoreAgent(bizId) {
  return http.post(`/store/apps/AGENT/${bizId}/use`)
}

/**
 * 发布审核（app-store spec audit）
 *   待审核列表 /publish/audit/pending           GET
 *   审核状态   /publish/audit/{type}/{id}/status GET
 *   通过       /publish/audit/{type}/{id}/approve POST
 *   驳回       /publish/audit/{type}/{id}/reject  POST body {reason}
 */

// GET /publish/audit/pending
export function listPendingAudits() {
  return http.get('/publish/audit/pending')
}

// GET /publish/audit/{bizType}/{bizId}/status
export function auditStatus(bizType, bizId) {
  return http.get(`/publish/audit/${bizType}/${bizId}/status`)
}

// POST /publish/audit/{bizType}/{bizId}/approve
export function approveAudit(bizType, bizId) {
  return http.post(`/publish/audit/${bizType}/${bizId}/approve`)
}

// POST /publish/audit/{bizType}/{bizId}/reject  body {reason}
export function rejectAudit(bizType, bizId, reason) {
  return http.post(`/publish/audit/${bizType}/${bizId}/reject`, { reason })
}

/**
 * 广场上架开关（工作流/智能体列表页用）
 *   PUT /workflow/def/store-listed/{defId}?on=1|0
 *   PUT /agent/def/store-listed/{agentId}?on=1|0
 */

// PUT /workflow/def/store-listed/{defId}
export function setWorkflowListed(defId, on) {
  return http.put(`/workflow/def/store-listed/${defId}?on=${on ? 1 : 0}`)
}

// PUT /agent/def/store-listed/{agentId}
export function setAgentListed(agentId, on) {
  return http.put(`/agent/def/store-listed/${agentId}?on=${on ? 1 : 0}`)
}
