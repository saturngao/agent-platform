<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" :model="store.def">
        <el-form-item label="流程名称">
          <el-input v-model="store.def.defName" placeholder="如 周报自动摘要流程" style="width: 220px" />
        </el-form-item>
        <el-form-item label="流程编码">
          <el-input v-model="store.def.defKey" placeholder="如 weekly_digest" style="width: 180px" />
        </el-form-item>
        <el-form-item label="分类">
          <el-input v-model="store.def.category" placeholder="办公自动化" style="width: 160px" />
        </el-form-item>
        <el-form-item label="关联技能">
          <el-select v-model="store.def.skillIds" multiple filterable collapse-tags collapse-tags-tooltip
            placeholder="挂载技能，LLM 节点自动获得该能力" style="width: 240px">
            <el-option v-for="s in store.skillList" :key="s.skillId" :label="s.skillName" :value="s.skillId">
              <span>{{ s.icon }} {{ s.skillName }}</span>
              <span style="float: right; color: #909399; font-size: 12px">{{ s.category }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="RefreshLeft" @click="history.undo()" title="撤销 Ctrl+Z">撤销</el-button>
          <el-button :icon="RefreshRight" @click="history.redo()" title="重做 Ctrl+Y">重做</el-button>
          <el-button type="primary" :icon="Document" :loading="saving" @click="handleSave">保存</el-button>
          <el-button type="success" :icon="Promotion" @click="handlePublish">发布</el-button>
          <el-button type="warning" :icon="VideoPlay" @click="openRun">运行</el-button>
          <el-button :icon="ChatDotRound" @click="openConvVars" title="工作流模式智能体的会话变量（conv.inputs.*）">会话变量</el-button>
          <el-button :icon="Back" @click="goBack">返回</el-button>
        </el-form-item>
      </el-form>
      <el-input v-model="store.def.description" placeholder="流程描述（可选）" style="max-width: 640px" />
    </el-card>

    <el-card shadow="never" class="page-card" :body-style="{ padding: 0 }">
      <div class="designer">
        <NodePanel @drag-node="onDragNode" @add-node="onAddNode" @clear="handleClear" />
        <Canvas />
        <PropertyPanel />
      </div>
    </el-card>

    <!-- 运行与调试面板（试运行 / 单节点调试 / 从节点开始 / 节点输入输出） -->
    <RunPanel v-model:visible="runPanelVisible" />

    <!-- 会话变量面板（11.12：工作流模式智能体的 conv.inputs.* 配置） -->
    <el-dialog v-model="convVarsOpen" title="会话变量（工作流模式智能体）" width="680px" append-to-body>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 10px"
        description="变量在对话中经 conv.inputs.&lt;name&gt; 读写；流程内 variable 节点 target=conv.inputs.&lt;name&gt; 可写入，后续轮次可读。" />
      <div v-if="!boundAgents.length" class="conv-empty">
        当前没有工作流模式智能体关联本流程。发布本流程后，在「智能体管理」创建 workflow 模式并关联。
      </div>
      <template v-else>
        <el-form-item label="关联智能体" label-width="90px">
          <el-select v-model="selectedAgentId" placeholder="选择关联本流程的智能体" style="width: 100%"
            @change="loadAgentVars">
            <el-option v-for="a in boundAgents" :key="a.agentId" :label="a.agentName" :value="a.agentId">
              <span>{{ a.agentName }}</span>
              <span style="float: right; color: #909399; font-size: 12px">{{ a.mode || 'workflow' }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-table :data="agentVars" size="small" border>
          <el-table-column label="变量名">
            <template #default="{ row }">
              <el-input v-model="row.name" placeholder="如 topic" />
            </template>
          </el-table-column>
          <el-table-column label="类型" width="120">
            <template #default="{ row }">
              <el-select v-model="row.type">
                <el-option label="string" value="string" />
                <el-option label="number" value="number" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="默认值">
            <template #default="{ row }">
              <el-input v-model="row.defaultValue" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="60">
            <template #default="{ $index }">
              <el-button link type="danger" size="small" @click="agentVars.splice($index, 1)">删</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div style="margin-top: 8px">
          <el-button size="small" @click="agentVars.push({ name: '', type: 'string', defaultValue: '' })">+ 变量</el-button>
          <el-button type="primary" size="small" :loading="savingVars" :disabled="!selectedAgentId"
            @click="saveAgentVars">保存到智能体</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Document, Promotion, VideoPlay, Back, RefreshLeft, RefreshRight, ChatDotRound } from '@element-plus/icons-vue'
import { getDef, addDef, editDef, publishDef, listDefs } from '@/api/workflow'
import { toolOptions } from '@/api/tools'
import { listAgents, getAgent, editAgent } from '@/api/agent'
import { modelOptions } from '@/api/llm'
import { skillOptions } from '@/api/skill'
import { knowledgeBaseOptions } from '@/api/knowledge'
import { useDesignerStore } from './store/designer'
import { useHistory, useDesignerHotkeys } from './composables/useHistory'
import NodePanel from './components/NodePanel.vue'
import Canvas from './components/Canvas.vue'
import PropertyPanel from './components/PropertyPanel.vue'
import RunPanel from './components/RunPanel.vue'

defineOptions({ name: 'WorkflowDesignerV2' })

const route = useRoute()
const router = useRouter()
const store = useDesignerStore()
const history = useHistory()

const saving = ref(false)
const runPanelVisible = ref(false)

// 快捷键：撤销/重做/复制/粘贴/全选/删除
useDesignerHotkeys({
  undo: () => history.undo(),
  redo: () => history.redo(),
  onCopy: () => {
    const ids = store.selectedNodeIds.length ? store.selectedNodeIds
      : (store.selectedNodeId ? [store.selectedNodeId] : [])
    if (ids.length) store.copyNodes(ids)
  },
  onPaste: () => {
    const ids = store.pasteClipboard()
    if (ids.length) store.selectNode(ids[ids.length - 1])
  },
  onSelectAll: () => { store.selectAllNodes() },
  onDelete: () => {
    const ids = store.selectedNodeIds.length ? [...store.selectedNodeIds]
      : (store.selectedNodeId ? [store.selectedNodeId] : [])
    if (ids.length) history.withHistory(() => store.removeNodes(ids))
  }
})

// 进入/退出循环子图时画布整体切换，历史快照失效 -> 清空命令栈
watch(() => store.subflowStack.length, () => history.clear())

onMounted(async () => {
  // 选项数据
  modelOptions().then(res => { store.modelList = res.data || [] }).catch(() => {})
  skillOptions().then(res => { store.skillList = res.data || [] }).catch(() => {})
  knowledgeBaseOptions().then(res => { store.knowledgeList = res.data || [] }).catch(() => {})
  // 已发布工作流（子流程选择器，过滤已发布）
  listDefs({ pageNum: 1, pageSize: 200 }).then(res => {
    const list = res.rows || res.data || []
    store.workflowList = list.filter(d => d.status === 1)
  }).catch(() => {})
  // 启用工具（工具节点选择器）
  toolOptions().then(res => { store.toolList = res.data || [] }).catch(() => {})
  // 已有定义：加载
  const defId = route.params.defId || route.query.defId
  if (defId) {
    const res = await getDef(defId)
    const d = res.data || {}
    Object.assign(store.def, {
      defId: d.defId,
      defName: d.defName || '',
      defKey: d.defCode || d.defKey || '',
      category: d.category || '',
      description: d.description || '',
      status: d.status || 0,
      skillIds: d.skillIds || [],
      inputSchema: d.inputSchema || null
    })
    if (d.graph) {
      store.loadGraph(typeof d.graph === 'string' ? JSON.parse(d.graph) : d.graph)
    }
  }
})

function onDragNode(meta, event) {
  event.dataTransfer.setData('application/wf-node-type', meta.type)
}

function onAddNode(meta) {
  history.withHistory(() => {
    store.addNode(meta.type, nextDropPosition())
  })
}

/** 点击添加的落点：追加到现有节点包围盒的下方（与最左节点对齐），
 *  避免新节点与画布上任意位置的既有节点重叠。 */
function nextDropPosition() {
  if (!store.nodes.length) return { x: 80, y: 80 }
  const xs = store.nodes.map(n => n.position?.x ?? 0)
  const ys = store.nodes.map(n => n.position?.y ?? 0)
  return { x: Math.min(...xs), y: Math.max(...ys) + 120 }
}

async function handleClear() {
  try {
    await ElMessageBox.confirm('确定清空画布？未保存的修改将丢失。', '提示', { type: 'warning' })
    history.withHistory(() => store.clearCanvas())
  } catch (e) { /* 取消 */ }
}

/** 保存前画布校验（与旧设计器一致） */
function validateCanvas() {
  if (store.nodes.length === 0) return '画布为空，请先添加节点'
  const types = store.nodes.map(n => n.data.nodeType)
  if (!types.includes('start')) return '流程缺少【开始】节点'
  if (!types.includes('end')) return '流程缺少【结束】节点'
  if (store.edges.length === 0) return '还没有任何连线：把节点右侧的圆点拖到下一个节点左侧的圆点即可建立关联'
  const sources = new Set(store.edges.map(e => e.source))
  const isolated = store.nodes.filter(n => n.data.nodeType !== 'end' && !sources.has(n.id))
  if (isolated.length) {
    return '节点【' + isolated.map(n => n.data.name || n.id).join('、') + '】还没有往下连线'
  }
  return null
}

function handleSave() {
  if (!store.def.defName) return ElMessage.warning('请填写流程名称')
  if (!store.def.defKey) return ElMessage.warning('请填写流程编码')
  // 处于循环体编辑时：逐层写回主画布（data.body 与旧 graph_json 同构，引擎可直接执行）
  store.syncSubflowsUp()
  const err = validateCanvas()
  if (err) return ElMessage.warning(err)

  saving.value = true
  const payload = {
    defId: store.def.defId,
    defName: store.def.defName,
    defKey: store.def.defKey,
    category: store.def.category,
    description: store.def.description,
    graph: store.buildGraph(),
    inputSchema: store.def.inputSchema,
    status: store.def.status,
    skillIds: store.def.skillIds || []
  }
  const api = store.def.defId ? editDef(payload) : addDef(payload)
  api.then(res => {
    ElMessage.success('保存成功')
    if (!store.def.defId) {
      store.def.defId = res?.defId || res?.data?.defId
    }
  }).finally(() => { saving.value = false })
}

function handlePublish() {
  store.syncSubflowsUp()
  const err = validateCanvas()
  if (err) return ElMessage.warning(err)
  if (!store.def.defId) {
    handleSave()
    setTimeout(() => publishAfter(), 800)
  } else {
    publishAfter()
  }
}

function publishAfter() {
  if (!store.def.defId) return
  ElMessageBox.confirm(`发布「${store.def.defName}」将生成不可变快照，确定发布？`, '发布', { type: 'info' }).then(() => {
    publishDef({ defId: store.def.defId }).then(() => {
      ElMessage.success('发布成功')
    })
  }).catch(() => {})
}

function openRun() {
  store.syncSubflowsUp()
  const err = validateCanvas()
  if (err) return ElMessage.warning(err)
  if (!store.def.defId) return ElMessage.warning('请先保存流程再运行')
  runPanelVisible.value = true
}

function goBack() {
  router.push('/workflow/list')
}

// ====================== 会话变量面板（11.12） ======================

const convVarsOpen = ref(false)
const boundAgents = ref([])
const selectedAgentId = ref(null)
const agentVars = ref([])
const savingVars = ref(false)

async function openConvVars() {
  if (!store.def.defId) return ElMessage.warning('请先保存流程')
  convVarsOpen.value = true
  selectedAgentId.value = null
  agentVars.value = []
  try {
    const res = await listAgents({ pageNum: 1, pageSize: 100, workflowId: store.def.defId })
    boundAgents.value = (res.rows || res.data || []).filter(a => a.mode === 'workflow' || !a.mode)
  } catch (e) {
    boundAgents.value = []
  }
}

async function loadAgentVars(agentId) {
  if (!agentId) { agentVars.value = []; return }
  try {
    const res = await getAgent(agentId)
    const a = res.data || {}
    let vars = []
    try { vars = a.variables ? JSON.parse(a.variables) : [] } catch (e) { vars = [] }
    agentVars.value = Array.isArray(vars) ? vars : []
  } catch (e) {
    agentVars.value = []
  }
}

async function saveAgentVars() {
  const payload = {
    agentId: selectedAgentId.value,
    variables: JSON.stringify((agentVars.value || []).filter(v => v && v.name))
  }
  savingVars.value = true
  try {
    await editAgent(payload)
    ElMessage.success('会话变量已保存到智能体')
  } finally {
    savingVars.value = false
  }
}
</script>

<style scoped>
.designer {
  display: flex;
  height: calc(100vh - 300px);
  min-height: 500px;
}
.conv-empty {
  color: #909399;
  font-size: 13px;
  padding: 20px 0;
  text-align: center;
}
</style>
