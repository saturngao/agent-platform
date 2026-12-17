import { http } from '@/utils/request'

/**
 * 工作流管理
 *   流程定义   /workflow/def              GET 列表 / POST 新增 / PUT 修改 / DELETE /workflow/def/{ids}
 *   发布       /workflow/def/publish      PUT  body {defId}
 *   执行       /workflow/def/run          POST body {defId, params}
 *   流程实例   /workflow/instance         GET 列表
 *   实例详情   /workflow/instance/{id}    GET ；/{id}/detail 节点明细
 */

// GET /workflow/def  query {pageNum,pageSize,defName,status}
export function listDefs(params) {
  return http.get('/workflow/def', params)
}

// GET /workflow/def/{defId}  -> {defId, defName, defKey, graph:{nodes,edges}, ...}
export function getDef(defId) {
  return http.get(`/workflow/def/${defId}`)
}

// POST /workflow/def  body {defName, defKey, category, description, graph, status}
export function addDef(data) {
  return http.post('/workflow/def', data)
}

// PUT /workflow/def  body {defId, ...}
export function editDef(data) {
  return http.put('/workflow/def', data)
}

// DELETE /workflow/def/{ids}
export function delDef(ids) {
  return http.del(`/workflow/def/${ids}`)
}

// PUT /workflow/def/publish  body {defId}
export function publishDef(data) {
  return http.put('/workflow/def/publish', data)
}

// POST /workflow/def/run  body {defId, params, draft, startNodeId, singleNode}
export function runDef(data) {
  return http.post('/workflow/def/run', data)
}

// POST /workflow/def/run-async  body 同 run；立即返回 {instanceId}（11.10 实时可视化）
export function runDefAsync(data) {
  return http.post('/workflow/def/run-async', data)
}

/**
 * 订阅实例事件流（SSE，fetch + Bearer 鉴权）。
 * 事件 JSON：{type:'node_start'|'node_end'|'node_failed'|'node_skipped'|'instance_end',
 *            instanceId, nodeId, nodeName, nodeType, seqNo, iteration, status, finalStatus, errorMsg}
 * 返回 {abort()} 供调用方主动断开。
 */
export function subscribeInstanceEvents(instanceId, onEvent, onEnd, onError) {
  const token = localStorage.getItem('Admin-Token') || ''
  const controller = new AbortController()
  fetch(`/api/workflow/inst/${instanceId}/events`, {
    headers: { Authorization: 'Bearer ' + token },
    signal: controller.signal
  }).then(res => {
    if (!res.ok) throw new Error('HTTP ' + res.status)
    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let eventName = ''
    const read = () => {
      reader.read().then(({ done, value }) => {
        if (done) {
          onEnd && onEnd()
          return
        }
        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop()
        for (const line of lines) {
          if (line.startsWith('event:')) {
            eventName = line.slice(6).trim()
          } else if (line.startsWith('data:')) {
            const payload = line.slice(5).trim()
            if (!payload) continue
            let event = null
            try { event = JSON.parse(payload) } catch (e) { /* 忽略心跳等非 JSON */ }
            if (event) {
              if (!event.type) event.type = eventName
              onEvent && onEvent(event)
              if (event.type === 'instance_end') {
                controller.abort()
                onEnd && onEnd()
              }
            }
          }
        }
        read()
      }).catch(err => {
        if (err && err.name === 'AbortError') return
        onError && onError(err)
      })
    }
    read()
  }).catch(err => {
    onError && onError(err)
  })
  return { abort: () => controller.abort() }
}

// GET /workflow/instance  query {pageNum,pageSize,defId,status,beginTime,endTime}
export function listInstances(params) {
  return http.get('/workflow/instance', params)
}

// GET /workflow/instance/{instanceId}
export function getInstance(instanceId) {
  return http.get(`/workflow/instance/${instanceId}`)
}

// GET /workflow/instance/{instanceId}/detail  -> {instance, nodeRuns}
export function getInstanceDetail(instanceId) {
  return http.get(`/workflow/instance/${instanceId}/detail`)
}

// GET /workflow/question/instance/{instanceId}  实例的人工介入问题列表
export function listQuestions(instanceId) {
  return http.get(`/workflow/question/instance/${instanceId}`)
}

// POST /workflow/question/{questionId}/answer  body {answer} -> 回复并恢复实例
export function answerQuestion(questionId, answer) {
  return http.post(`/workflow/question/${questionId}/answer`, { answer })
}

// POST /workflow/instance/{instanceId}/retry
export function retryInstance(instanceId) {
  return http.post(`/workflow/instance/${instanceId}/retry`)
}

// PUT /workflow/instance/{instanceId}/stop
export function stopInstance(instanceId) {
  return http.put(`/workflow/instance/${instanceId}/stop`)
}

// DELETE /workflow/instance/{ids}
export function delInstance(ids) {
  return http.del(`/workflow/instance/${ids}`)
}
