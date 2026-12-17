/**
 * 节点注册表（11.1/11.2）：每种节点的元数据 + Node.vue（画布渲染）/ Panel.vue（属性面板）。
 * 新增节点类型只需：建目录 + 在此注册。
 */
import StartNode from './start/Node.vue'
import StartPanel from './start/Panel.vue'
import LlmNode from './llm/Node.vue'
import LlmPanel from './llm/Panel.vue'
import ConditionNode from './condition/Node.vue'
import ConditionPanel from './condition/Panel.vue'
import HttpNode from './http/Node.vue'
import HttpPanel from './http/Panel.vue'
import CodeNode from './code/Node.vue'
import CodePanel from './code/Panel.vue'
import KnowledgeNode from './knowledge/Node.vue'
import KnowledgePanel from './knowledge/Panel.vue'
import AgentNode from './agent/Node.vue'
import AgentPanel from './agent/Panel.vue'
import EndNode from './end/Node.vue'
import EndPanel from './end/Panel.vue'
import LoopNode from './loop/Node.vue'
import LoopPanel from './loop/Panel.vue'
import SubflowNode from './subflow/Node.vue'
import SubflowPanel from './subflow/Panel.vue'
import ToolNode from './tool/Node.vue'
import ToolPanel from './tool/Panel.vue'
import VariableNode from './variable/Node.vue'
import VariablePanel from './variable/Panel.vue'
import QuestionNode from './question/Node.vue'
import QuestionPanel from './question/Panel.vue'
import ScriptNode from './script/Node.vue'
import ScriptPanel from './script/Panel.vue'

export const NODE_TYPES = [
  { type: 'start', label: '开始', desc: '流程入口，定义入参', color: '#67c23a', node: StartNode, panel: StartPanel },
  { type: 'llm', label: '大模型', desc: '调用大模型生成内容', color: '#409eff', node: LlmNode, panel: LlmPanel },
  { type: 'condition', label: '条件分支', desc: '按条件走向不同节点', color: '#e6a23c', node: ConditionNode, panel: ConditionPanel },
  { type: 'http', label: 'HTTP 请求', desc: '调用外部接口', color: '#909399', node: HttpNode, panel: HttpPanel },
  { type: 'code', label: '数据变换', desc: '模板/取值/拼接', color: '#9b59b6', node: CodeNode, panel: CodePanel },
  { type: 'knowledge', label: '知识注入', desc: '从知识库检索文档片段', color: '#16a085', node: KnowledgeNode, panel: KnowledgePanel },
  { type: 'agent', label: '智能体', desc: '复用智能体能力', color: '#36cfc9', node: AgentNode, panel: AgentPanel },
  { type: 'loop', label: '循环', desc: '子图循环执行（逐项/条件）', color: '#6366f1', node: LoopNode, panel: LoopPanel },
  { type: 'subflow', label: '子流程', desc: '调用另一个已发布工作流', color: '#0ea5e9', node: SubflowNode, panel: SubflowPanel },
  { type: 'tool', label: '工具调用', desc: '调用工具中心注册的工具', color: '#0d9488', node: ToolNode, panel: ToolPanel },
  { type: 'variable', label: '变量赋值', desc: '赋值/聚合写入变量', color: '#c026d3', node: VariableNode, panel: VariablePanel },
  { type: 'question', label: '人工介入', desc: '暂停等待人工回复', color: '#d97706', node: QuestionNode, panel: QuestionPanel },
  { type: 'script', label: 'Python 脚本', desc: '沙箱执行自定义脚本', color: '#be185d', node: ScriptNode, panel: ScriptPanel },
  { type: 'end', label: '结束', desc: '输出最终结果', color: '#f56c6c', node: EndNode, panel: EndPanel }
]

export function nodeMeta(type) {
  return NODE_TYPES.find(n => n.type === type) || { type, label: type, color: '#409eff' }
}

export function nodeComponent(type) {
  return nodeMeta(type).node
}

export function panelComponent(type) {
  return nodeMeta(type).panel
}

/** 各节点类型的默认 data（与旧设计器 defaultData 完全一致，保证旧画布兼容） */
export function defaultData(type) {
  const base = { nodeType: type, name: nodeMeta(type).label }
  if (type === 'start') return { ...base, outputs: [], outputsText: '' }
  if (type === 'llm' || type === 'agent')
    return { ...base, modelId: undefined, systemPrompt: '', userPrompt: '', temperature: 0.7, maxTokens: 1024, outputVar: 'llmOutput' }
  if (type === 'condition') return { ...base, branches: [{ condition: 'true', target: '', label: '默认' }], defaultTarget: '' }
  if (type === 'http') return { ...base, method: 'GET', url: '', body: '', outputVar: 'httpResult' }
  if (type === 'code') return { ...base, transformType: 'template', expression: '', outputVar: 'codeOutput' }
  if (type === 'knowledge')
    return { ...base, baseIds: [], query: '', topK: 3, content: '', outputVar: 'knowledge' }
  if (type === 'loop')
    return { ...base, mode: 'forEach', items: '', breakCondition: '', maxIterations: 10, concurrency: 1, outputVar: 'loopResult', body: { nodes: [], edges: [] } }
  if (type === 'subflow')
    return { ...base, defId: undefined, params: {}, outputVar: 'subflowResult' }
  if (type === 'tool')
    return { ...base, toolId: undefined, params: {}, outputVar: 'toolResult' }
  if (type === 'variable')
    return { ...base, operation: 'assign', value: '', target: '', source: '', aggType: 'join', separator: ',', outputVar: 'variableResult' }
  if (type === 'question')
    return { ...base, question: '' }
  if (type === 'script')
    return { ...base, code: '', params: {}, timeoutSec: 30, outputVar: 'scriptResult' }
  return { ...base, outputTemplate: '' }
}
