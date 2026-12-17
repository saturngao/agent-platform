import { defineStore } from 'pinia'
import { NODE_TYPES, defaultData } from '../nodes/index'

/**
 * 设计器 v2 状态中心（11.1）
 * nodes / edges / selection / clipboard / def 元信息 + 画布操作原语。
 * 命令栈（11.3 useHistory）通过这些原语的 before/after 快照实现。
 */
export const useDesignerStore = defineStore('designerV2', {
  state: () => ({
    /** 流程定义元信息（顶栏表单） */
    def: {
      defId: undefined,
      defName: '',
      defKey: '',
      category: '',
      description: '',
      status: 0,
      skillIds: [],
      /** 入参 JSON Schema（RunPanel 入参表单生成用，11.9） */
      inputSchema: null
    },
    /** 画布：vue-flow 节点/边（data 内含 nodeType/name 等业务字段） */
    nodes: [],
    edges: [],
    /** 选中节点/边 ID */
    selectedNodeId: null,
    selectedEdgeId: null,
    /** 复制粘贴剪贴板（深拷贝的 nodes + edges 片段） */
    clipboard: null,
    /** 循环节点子图编辑栈（11.7）：进入循环体时保存父层画布，逐层嵌套 */
    subflowStack: [],
    /** 选项数据（属性面板下拉） */
    modelList: [],
    skillList: [],
    knowledgeList: [],
    /** 已发布工作流（子流程节点选择器）与启用工具（工具节点选择器） */
    workflowList: [],
    toolList: [],
    /** 执行可视化（11.10）：nodeId → 运行状态（RUNNING/SUCCESS/FAILED/SKIPPED/WAITING） */
    nodeStatusMap: {},
    /** 执行可视化（11.10）：nodeId → 进度文本（如循环节点迭代轮次） */
    nodeProgressMap: {}
  }),

  getters: {
    selectedNode(state) {
      return state.nodes.find(n => n.id === state.selectedNodeId) || null
    },
    nodeCount(state) {
      return state.nodes.length
    },
    /** 多选（vue-flow 直接改写共享节点对象的 selected 字段，此处自动联动） */
    selectedNodeIds(state) {
      return state.nodes.filter(n => n.selected).map(n => n.id)
    }
  },

  actions: {
    // ====================== 节点操作 ======================

    /** 添加节点（返回新节点 id） */
    addNode(type, position) {
      const id = genId(type)
      const meta = NODE_TYPES.find(n => n.type === type)
      const node = {
        id,
        type: 'designerNode',
        position: position || { x: 80, y: 80 },
        data: {
          ...defaultData(type),
          name: meta?.label + ' ' + (countOf(this.nodes, type) + 1)
        }
      }
      this.nodes.push(node)
      this.selectNode(id)
      return id
    },

    /** 更新节点 data 字段（属性面板写回） */
    updateNodeData(id, patch) {
      const node = this.nodes.find(n => n.id === id)
      if (node) {
        Object.assign(node.data, patch)
      }
    },

    /** 删除节点（级联删边） */
    removeNode(id) {
      this.nodes = this.nodes.filter(n => n.id !== id)
      this.edges = this.edges.filter(e => e.source !== id && e.target !== id)
      if (this.selectedNodeId === id) this.selectedNodeId = null
    },

    /** 批量删除 */
    removeNodes(ids) {
      const set = new Set(ids)
      this.nodes = this.nodes.filter(n => !set.has(n.id))
      this.edges = this.edges.filter(e => !set.has(e.source) && !set.has(e.target))
      if (set.has(this.selectedNodeId)) this.selectedNodeId = null
    },

    /** 连线（去重 + 禁自环） */
    connect({ source, target, sourceHandle, targetHandle, label }) {
      if (source === target) return null
      const dup = this.edges.some(e =>
        e.source === source && e.target === target && e.sourceHandle === sourceHandle)
      if (dup) return null
      const id = `e_${source}${sourceHandle || ''}_${target}_${Date.now() % 100000}`
      const edge = { id, source, target, sourceHandle, targetHandle, label: label || null }
      this.edges.push(edge)
      return edge
    },

    /** 删除边 */
    removeEdge(id) {
      this.edges = this.edges.filter(e => e.id !== id)
      if (this.selectedEdgeId === id) this.selectedEdgeId = null
    },

    // ====================== 复制粘贴 ======================

    /** 复制一组节点（含它们之间的内部边） */
    copyNodes(ids) {
      if (!ids?.length) return
      const set = new Set(ids)
      const nodes = this.nodes.filter(n => set.has(n.id))
        .map(n => structuredClone(toRaw(n)))
      const innerEdges = this.edges.filter(e => set.has(e.source) && set.has(e.target))
        .map(e => structuredClone(toRaw(e)))
      this.clipboard = { nodes, edges: innerEdges }
    },

    /** 粘贴（右下偏移 40px，重写 id，返回新节点 id 列表） */
    pasteClipboard() {
      if (!this.clipboard) return []
      const idMap = {}
      for (const n of this.clipboard.nodes) {
        idMap[n.id] = genId(n.data.nodeType)
      }
      const newNodes = this.clipboard.nodes.map(n => ({
        ...structuredClone(n),
        id: idMap[n.id],
        position: { x: n.position.x + 40, y: n.position.y + 40 },
        data: structuredClone(n.data)
      }))
      const newEdges = this.clipboard.edges
        .filter(e => idMap[e.source] && idMap[e.target])
        .map(e => ({
          ...e,
          id: `e_${idMap[e.source]}_${idMap[e.target]}_${Date.now() % 100000}`,
          source: idMap[e.source],
          target: idMap[e.target]
        }))
      this.nodes.push(...newNodes)
      this.edges.push(...newEdges)
      return newNodes.map(n => n.id)
    },

    // ====================== 选择 ======================

    selectNode(id) {
      this.selectedNodeId = id || null
      this.selectedEdgeId = null
      this.nodes.forEach(n => { n.selected = n.id === id })
    },

    selectEdge(id) {
      this.selectedEdgeId = id
      this.selectedNodeId = null
      this.nodes.forEach(n => { n.selected = false })
    },

    /** 全选（Ctrl+A）：直接置共享节点 selected，画布高亮联动 */
    selectAllNodes() {
      this.nodes.forEach(n => { n.selected = true })
    },

    // ====================== 序列化（与旧设计器格式一致） ======================

    /** 画布 -> 后端 graph_json：{nodes:[{id,type,name,position,data}], edges:[...]} */
    buildGraph() {
      return serializeGraph(this.nodes, this.edges)
    },

    /** 后端 graph_json -> 画布 */
    loadGraph(graph) {
      if (!graph || !Array.isArray(graph.nodes)) return
      this.nodes = graph.nodes.map(n => ({
        id: n.id,
        type: 'designerNode',
        position: n.position || { x: 60, y: 60 },
        data: {
          ...defaultData(n.type),
          ...(n.data || {}),
          nodeType: n.type,
          name: n.name,
          outputsText: Array.isArray(n.data?.outputs) ? n.data.outputs.join(',') : ''
        }
      }))
      this.edges = (graph.edges || []).map(e => ({
        id: e.id,
        source: e.source,
        target: e.target,
        sourceHandle: e.sourceHandle,
        targetHandle: e.targetHandle,
        label: e.label
      }))
      this.selectedNodeId = null
      this.selectedEdgeId = null
      this.resetRunStatus()
    },

    /** 清空执行可视化状态（新运行/重载画布时） */
    resetRunStatus() {
      this.nodeStatusMap = {}
      this.nodeProgressMap = {}
    },

    clearCanvas() {
      this.nodes = []
      this.edges = []
      this.selectedNodeId = null
      this.selectedEdgeId = null
    },

    // ====================== 循环子图编辑（11.7） ======================

    /** 进入循环节点的循环体（子图）：父层画布压栈，加载 data.body */
    enterSubflow(nodeId) {
      const node = this.nodes.find(n => n.id === nodeId)
      if (!node || node.data.nodeType !== 'loop') return false
      const body = node.data.body && Array.isArray(node.data.body.nodes)
        ? node.data.body
        : { nodes: [], edges: [] }
      this.subflowStack.push({
        nodeId,
        name: node.data.name || node.id,
        graph: { nodes: this.nodes, edges: this.edges }
      })
      this.loadGraph({ nodes: body.nodes || [], edges: body.edges || [] })
      return true
    },

    /** 退出 N 层子图（默认 1 层），当前层序列化写回对应循环节点的 data.body */
    exitSubflow(levels = 1) {
      let exited = false
      while (levels-- > 0 && this.subflowStack.length) {
        const frame = this.subflowStack.pop()
        const loopNode = frame.graph.nodes.find(n => n.id === frame.nodeId)
        if (loopNode) {
          loopNode.data.body = serializeGraph(this.nodes, this.edges)
        }
        this.nodes = frame.graph.nodes
        this.edges = frame.graph.edges
        exited = true
      }
      if (exited) {
        this.selectedNodeId = null
        this.selectedEdgeId = null
      }
      return exited
    },

    /** 保存前把所有子图层写回主画布（深层子图逐层上卷）并回到主画布 */
    syncSubflowsUp() {
      while (this.subflowStack.length) {
        this.exitSubflow(1)
      }
    }
  }
})

// ====================== 工具 ======================

let seq = 1
function genId(type) {
  return `${type}_${Date.now() % 100000}_${seq++}`
}

function countOf(nodes, type) {
  return nodes.filter(n => n.data.nodeType === type).length
}

/** 画布（vue-flow 形态）-> graph_json 形态（顶层保存与循环体 data.body 共用） */
function serializeGraph(nodes, edges) {
  return {
    nodes: (nodes || []).map(n => {
      const d = { ...n.data }
      const nodeType = d.nodeType
      const name = d.name
      delete d.nodeType
      delete d.name
      delete d.outputsText
      return { id: n.id, type: nodeType, name, position: n.position, data: d }
    }),
    edges: (edges || []).map(e => ({
      id: e.id,
      source: e.source,
      target: e.target,
      sourceHandle: e.sourceHandle,
      targetHandle: e.targetHandle,
      label: e.label
    }))
  }
}

/** 去掉 vue-flow 内部代理，得到可深拷贝的普通对象 */
function toRaw(obj) {
  // structuredClone 对 reactive proxy 会失败，先解一层
  return JSON.parse(JSON.stringify(obj))
}
