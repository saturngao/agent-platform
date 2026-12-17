import { nextTick } from 'vue'
import { nodeMeta } from '../nodes/index'

/**
 * 变量树（11.5，variable-system spec「Variable tree inspection」）：
 * 按画布拓扑（从当前节点向上游反向 BFS）+ 每种节点类型的静态输出结构描述，
 * 生成可引用变量树；选中项以 `{{nodeId.output.path}}` / `{{sys.*}}` / `{{conv.*}}` 插入。
 * 运行时的真实结构来自 wf_node_run.output_data（试运行后刷新，11.9 接入）。
 */

/** 系统变量（与 WorkflowContext 的 sys.* 一致） */
const SYS_VARS = [
  { label: '实例 ID', path: 'sys.instanceId' },
  { label: '用户 ID', path: 'sys.userId' },
  { label: '用户名', path: 'sys.username' },
  { label: '触发类型', path: 'sys.triggerType' },
  { label: '开始时间', path: 'sys.startTime' }
]

/** 会话变量（工作流模式智能体） */
const CONV_VARS = [
  { label: '会话用户 ID', path: 'conv.userId' },
  { label: '会话已收集输入', path: 'conv.inputs' }
]

/** 各节点类型的静态输出结构描述；未列出的类型输出为字符串（无子字段） */
const OUTPUT_FIELDS = {
  http: [
    { label: '状态码', path: 'status' },
    { label: '响应头', path: 'headers' },
    { label: '响应体', path: 'body' }
  ],
  loop: [
    { label: '每轮输出数组', path: 'items' },
    { label: '迭代次数', path: 'iterations' }
  ]
}

/** 从当前节点向上游反向 BFS（由近到远，供变量树按拓扑排序） */
export function upstreamNodes(nodes, edges, nodeId) {
  const incoming = new Map()
  for (const e of edges || []) {
    if (!incoming.has(e.target)) incoming.set(e.target, [])
    incoming.get(e.target).push(e.source)
  }
  const seen = new Set([nodeId])
  const result = []
  const queue = [nodeId]
  while (queue.length) {
    const cur = queue.shift()
    for (const src of incoming.get(cur) || []) {
      if (seen.has(src)) continue
      seen.add(src)
      const n = nodes.find(x => x.id === src)
      if (n) { result.push(n); queue.push(src) }
    }
  }
  return result
}

function leaf(label, insert) {
  return { label, insert }
}

/** 生成变量树（el-tree 数据：label + children + 可选 insert） */
export function buildVarTree(nodes, edges, nodeId) {
  const sys = {
    key: 'sys',
    label: '系统变量',
    children: SYS_VARS.map(v => leaf(v.label, `{{${v.path}}}`))
  }
  const conv = {
    key: 'conv',
    label: '会话变量（工作流模式智能体）',
    children: CONV_VARS.map(v => leaf(v.label, `{{${v.path}}}`))
  }
  const upstreamGroup = {
    key: 'upstream',
    label: '上游节点输出',
    children: (upstreamNodes(nodes, edges, nodeId) || []).map(n => {
      const id = n.id
      const type = n.data.nodeType
      const children = [leaf('完整输出', `{{${id}.output}}`)]
      for (const f of OUTPUT_FIELDS[type] || []) {
        children.push(leaf(`${f.label} ${f.path}`, `{{${id}.output.${f.path}}}`))
      }
      if (type === 'start') {
        // 开始节点入参：旧扁平写法 {{param}}
        for (const p of n.data.outputs || []) {
          children.push(leaf(`入参 ${p}`, `{{${p}}}`))
        }
      }
      if (n.data.outputVar) {
        children.push(leaf(`扁平写法 ${n.data.outputVar}`, `{{${n.data.outputVar}}}`))
      }
      return { key: `node:${id}`, label: `${n.data.name || id}（${nodeMeta(type).label}）`, children }
    })
  }
  return [sys, conv, upstreamGroup]
}

/** 按关键字过滤变量树（匹配 label 或 insert，保留命中子树的父节点） */
export function filterVarTree(tree, keyword) {
  const kw = (keyword || '').trim().toLowerCase()
  if (!kw) return tree
  const walk = list => {
    const out = []
    for (const item of list || []) {
      const children = item.children?.length ? walk(item.children) : []
      const self = (item.label || '').toLowerCase().includes(kw)
        || (item.insert || '').toLowerCase().includes(kw)
      if (self || children.length) {
        out.push(item.children?.length ? { ...item, children } : item)
      }
    }
    return out
  }
  return walk(tree)
}

/** 变量下拉选项（变量树叶子拍平），value 为去掉花括号的引用路径 */
export function variableOptions(nodes, edges, nodeId) {
  const opts = []
  for (const v of SYS_VARS) opts.push({ label: `系统 ${v.label} (${v.path})`, value: v.path })
  for (const v of CONV_VARS) opts.push({ label: `会话 ${v.label} (${v.path})`, value: v.path })
  for (const n of upstreamNodes(nodes, edges, nodeId) || []) {
    const id = n.id
    const name = n.data.name || id
    opts.push({ label: `${name} 完整输出`, value: `${id}.output` })
    for (const f of OUTPUT_FIELDS[n.data.nodeType] || []) {
      opts.push({ label: `${name} ${f.label} (${f.path})`, value: `${id}.output.${f.path}` })
    }
    if (n.data.nodeType === 'start') {
      for (const p of n.data.outputs || []) {
        opts.push({ label: `入参 ${p}`, value: p })
      }
    }
    if (n.data.outputVar) {
      opts.push({ label: `${name} 扁平 ${n.data.outputVar}`, value: n.data.outputVar })
    }
  }
  return opts
}

/**
 * 向 el-input / el-input textarea 的光标处插入文本（无元素时追加末尾）。
 * inputRef: el-input 组件实例 ref；dataObj + key: v-model 绑定的对象字段。
 */
export function insertAtElInput(inputRef, dataObj, key, text) {
  const el = inputRef?.textarea
    || inputRef?.$el?.querySelector?.('textarea, input')
    || null
  const val = dataObj[key] ?? ''
  let start = val.length
  let end = start
  if (el) {
    start = el.selectionStart ?? val.length
    end = el.selectionEnd ?? start
  }
  dataObj[key] = val.slice(0, start) + text + val.slice(end)
  nextTick(() => {
    if (!el) return
    el.focus()
    try {
      el.setSelectionRange(start + text.length, start + text.length)
    } catch (e) { /* 某些 input 类型不支持 selection */ }
  })
}
