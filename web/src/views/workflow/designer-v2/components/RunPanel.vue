<template>
  <el-drawer :model-value="visible" title="运行与调试" size="600px" append-to-body
    @update:model-value="v => emit('update:visible', v)">
    <el-tabs v-model="activeTab">
      <!-- ==================== 运行（试运行 draft=true） ==================== -->
      <el-tab-pane label="运行" name="run">
        <el-alert v-if="draftRun" type="info" :closable="false" show-icon title="试运行（draft）"
          description="读取主表草稿直接执行，无需先发布" style="margin-bottom: 10px" />
        <el-form v-if="schemaFields.length" label-width="130px" size="small">
          <el-form-item v-for="f in schemaFields" :key="f.name" :label="f.label + (f.required ? ' *' : '')">
            <el-input v-model="paramValues[f.name]"
              :placeholder="f.description || (f.type === 'number' ? '数字' : '值')" />
          </el-form-item>
        </el-form>
        <el-input v-else v-model="paramsText" type="textarea" :rows="6"
          placeholder='入参 JSON，如 {"rawText": "要整理的内容"}' />
        <div style="margin-top: 10px">
          <el-button type="primary" :loading="running" @click="doRun">运 行</el-button>
          <el-checkbox v-model="draftRun" style="margin-left: 12px">试运行（draft）</el-checkbox>
          <el-checkbox v-model="liveRun" style="margin-left: 12px"
            title="异步启动并订阅事件流，画布节点实时着色">实时可视化</el-checkbox>
          <el-button v-if="hasRunStatus" link size="small" style="margin-left: 12px" @click="store.resetRunStatus()">
            重置节点状态
          </el-button>
          <div v-if="liveText" class="live-line">{{ liveText }}</div>
        </div>
        <ResultBlock :result="runResult" />
      </el-tab-pane>

      <!-- ==================== 单节点调试 ==================== -->
      <el-tab-pane label="单节点调试" name="debug">
        <el-form label-width="130px" size="small">
          <el-form-item label="目标节点">
            <el-select v-model="debugNodeId" filterable placeholder="选择要调试的节点" style="width: 100%">
              <el-option v-for="n in store.nodes" :key="n.id" :label="n.data.name || n.id" :value="n.id" />
            </el-select>
            <div class="form-tip">只执行该节点；入参取当前变量（上一次运行的节点输出）</div>
          </el-form-item>
          <el-form-item label="当前变量">
            <el-input v-model="debugVars" type="textarea" :rows="8" class="code-area" />
            <div class="form-tip">JSON；渲染该节点配置时按这些变量求值</div>
          </el-form-item>
        </el-form>
        <el-button type="primary" :loading="debugRunning" :disabled="!debugNodeId" @click="doDebugNode">
          调试该节点
        </el-button>
        <ResultBlock :result="debugResult" />
        <el-descriptions v-if="debugNodeRun" :column="1" size="small" border style="margin-top: 12px">
          <el-descriptions-item label="节点">{{ debugNodeRun.nodeName || debugNodeRun.nodeId }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="statusTagType(debugNodeRun.status)">{{ debugNodeRun.status }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="输出">
            <pre class="out-pre">{{ pretty(debugNodeRun.output) }}</pre>
          </el-descriptions-item>
          <el-descriptions-item label="耗时">{{ debugNodeRun.costMs }} ms</el-descriptions-item>
        </el-descriptions>
      </el-tab-pane>

      <!-- ==================== 从某节点开始 ==================== -->
      <el-tab-pane label="从节点开始" name="from">
        <el-form label-width="130px" size="small">
          <el-form-item label="起始节点">
            <el-select v-model="fromNodeId" filterable placeholder="从该节点开始执行（其前序节点跳过）"
              style="width: 100%">
              <el-option v-for="n in store.nodes" :key="n.id" :label="n.data.name || n.id" :value="n.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="入参">
            <el-input v-model="fromParams" type="textarea" :rows="6"
              placeholder='JSON，如 {"rawText": "..."}' />
          </el-form-item>
        </el-form>
        <el-button type="primary" :loading="fromRunning" :disabled="!fromNodeId" @click="doRunFrom">
          从该节点运行
        </el-button>
        <ResultBlock :result="fromResult" />
      </el-tab-pane>

      <!-- ==================== 节点输入输出查看 ==================== -->
      <el-tab-pane :label="`节点输入输出${nodeRuns.length ? '（' + nodeRuns.length + '）' : ''}`" name="nodes">
        <el-button size="small" :disabled="!lastInstanceId" @click="refreshNodeRuns">
          刷新最近一次实例
        </el-button>
        <el-table v-if="nodeRuns.length" :data="nodeRuns" size="small" style="margin-top: 10px">
          <el-table-column prop="seqNo" label="#" width="46" />
          <el-table-column prop="nodeName" label="节点" min-width="120" />
          <el-table-column prop="nodeType" label="类型" width="90" />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="statusTagType(row.status)">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="costMs" label="耗时" width="70" />
          <el-table-column label="输出">
            <template #default="{ row }">
              <el-popover placement="left" :width="480" trigger="click">
                <template #reference>
                  <el-link type="primary" :underline="false">查看</el-link>
                </template>
                <pre class="out-pre">{{ pretty(row.outputData) }}</pre>
                <div v-if="row.errorMsg" class="err-text">错误：{{ row.errorMsg }}</div>
              </el-popover>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="运行一次后可查看各节点输入输出" :image-size="60" />
      </el-tab-pane>
    </el-tabs>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch, defineComponent, h } from 'vue'
import { ElMessage } from 'element-plus'
import { runDef, runDefAsync, getInstanceDetail, subscribeInstanceEvents } from '@/api/workflow'
import { useDesignerStore } from '../store/designer'

const props = defineProps({
  visible: { type: Boolean, default: false }
})
const emit = defineEmits(['update:visible'])

const store = useDesignerStore()
const activeTab = ref('run')

// ---------- 入参表单（按 input_schema 生成，缺省回落 start 节点 outputs） ----------
const paramValues = ref({})
const paramsText = ref('{\n  "rawText": "把这里替换成要整理的内容"\n}')

const schemaFields = computed(() => {
  const fields = []
  // input_schema（JSON Schema）
  try {
    const schema = store.def.inputSchema
      ? (typeof store.def.inputSchema === 'string' ? JSON.parse(store.def.inputSchema) : store.def.inputSchema)
      : null
    if (schema && schema.properties) {
      const required = schema.required || []
      for (const [name, def] of Object.entries(schema.properties)) {
        fields.push({ name, label: name, type: def?.type || 'string', description: def?.description || '', required: required.includes(name) })
      }
      return fields
    }
  } catch (e) { /* 非法 schema 忽略，回落 start outputs */ }
  // 回落：start 节点声明的入参（扁平变量）
  const start = store.nodes.find(n => n.data.nodeType === 'start')
  for (const name of start?.data?.outputs || []) {
    fields.push({ name, label: name, type: 'string', description: '', required: false })
  }
  return fields
})

/** 表单值 -> params 对象（数字尝试转换） */
function buildParams() {
  if (schemaFields.value.length) {
    const out = {}
    for (const f of schemaFields.value) {
      const v = paramValues.value[f.name]
      if (v === undefined || v === '') continue
      out[f.name] = f.type === 'number' && !Number.isNaN(Number(v)) ? Number(v) : v
    }
    return out
  }
  try {
    return JSON.parse(paramsText.value || '{}')
  } catch (e) {
    ElMessage.warning('入参不是合法 JSON')
    return null
  }
}

// ---------- 运行 ----------
const running = ref(false)
const draftRun = ref(true)
const runResult = ref(null)
const lastInstanceId = ref(null)
const liveRun = ref(true)
const liveText = ref('')
let liveSub = null

const hasRunStatus = computed(() => Object.keys(store.nodeStatusMap).length > 0)

/** 事件流 -> 画布节点着色（11.10 实时可视化） */
function onLiveEvent(ev) {
  if (ev.nodeId && ev.type && ev.type.indexOf('node_') === 0 && ev.status) {
    store.nodeStatusMap[ev.nodeId] = ev.status
  }
  if (ev.nodeId && ev.iteration != null) {
    // 循环节点迭代进度（wf_node_run.iteration，1 起算；0/null 表示非迭代）
    store.nodeProgressMap[ev.nodeId] = ev.iteration > 0 ? `迭代 ${ev.iteration}` : '迭代中'
  }
}

async function finishLiveRun(instanceId) {
  liveText.value = ''
  try {
    const res = await getInstanceDetail(instanceId)
    const inst = res.data?.instance || {}
    runResult.value = {
      instanceId,
      status: inst.status,
      output: parseOut(inst.outputData),
      costMs: inst.costMs,
      errorMsg: inst.errorMsg || undefined,
      draftRun: draftRun.value
    }
  } catch (e) { /* 详情拉取失败时保留状态文本 */ }
  await refreshNodeRuns()
  fillDebugVars()
}

function parseOut(outputData) {
  if (outputData == null || outputData === '') return null
  if (typeof outputData === 'string') {
    try { return JSON.parse(outputData) } catch (e) { return outputData }
  }
  return outputData
}

async function doRun() {
  const params = buildParams()
  if (params === null) return
  if (liveRun.value) {
    running.value = true
    store.resetRunStatus()
    try {
      const res = await runDefAsync({
        defId: store.def.defId,
        params,
        draft: draftRun.value || store.def.status !== 1
      })
      const instanceId = res.data?.instanceId
      lastInstanceId.value = instanceId
      liveText.value = '运行中（instanceId=' + instanceId + '），画布节点实时着色…'
      liveSub = subscribeInstanceEvents(instanceId,
        onLiveEvent,
        () => { running.value = false; finishLiveRun(instanceId) },
        err => {
          running.value = false
          liveText.value = '事件流断开：' + (err?.message || err)
          finishLiveRun(instanceId)
        })
      // 订阅前已发生的早期事件（如 start 节点）用实例详情回填
      await refreshNodeRuns()
      for (const run of nodeRuns.value) {
        if (run.nodeId && run.status) {
          store.nodeStatusMap[run.nodeId] = run.status
        }
      }
    } catch (e) {
      running.value = false
    }
    return
  }
  running.value = true
  try {
    const res = await runDef({
      defId: store.def.defId,
      params,
      draft: draftRun.value || store.def.status !== 1
    })
    runResult.value = res.data || {}
    lastInstanceId.value = runResult.value.instanceId
    await refreshNodeRuns()
  } finally {
    running.value = false
  }
}

// ---------- 单节点调试 ----------
const debugNodeId = ref('')
const debugVars = ref('{}')
const debugRunning = ref(false)
const debugResult = ref(null)
const debugNodeRun = ref(null)

async function doDebugNode() {
  let vars = {}
  try {
    vars = JSON.parse(debugVars.value || '{}')
  } catch (e) {
    return ElMessage.warning('当前变量不是合法 JSON')
  }
  debugRunning.value = true
  try {
    const res = await runDef({
      defId: store.def.defId,
      params: vars,
      draft: true,
      startNodeId: debugNodeId.value,
      singleNode: true
    })
    debugResult.value = res.data || {}
    debugNodeRun.value = debugResult.value.nodeRun || null
    lastInstanceId.value = debugResult.value.instanceId
    await refreshNodeRuns()
  } finally {
    debugRunning.value = false
  }
}

// ---------- 从某节点开始 ----------
const fromNodeId = ref('')
const fromParams = ref('{}')
const fromRunning = ref(false)
const fromResult = ref(null)

async function doRunFrom() {
  let params = {}
  try {
    params = JSON.parse(fromParams.value || '{}')
  } catch (e) {
    return ElMessage.warning('入参不是合法 JSON')
  }
  fromRunning.value = true
  try {
    const res = await runDef({
      defId: store.def.defId,
      params,
      draft: true,
      startNodeId: fromNodeId.value,
      singleNode: false
    })
    fromResult.value = res.data || {}
    lastInstanceId.value = fromResult.value.instanceId
    await refreshNodeRuns()
  } finally {
    fromRunning.value = false
  }
}

// ---------- 节点输入输出查看 ----------
const nodeRuns = ref([])

async function refreshNodeRuns() {
  if (!lastInstanceId.value) return
  try {
    const res = await getInstanceDetail(lastInstanceId.value)
    nodeRuns.value = (res.data?.nodeRuns) || []
  } catch (e) {
    nodeRuns.value = []
  }
}

// 打开时刷新最近实例的节点记录，并预填单节点调试变量；关闭时断开事件流
watch(() => props.visible, v => {
  if (v) {
    refreshNodeRuns().then(fillDebugVars)
  } else if (liveSub) {
    liveSub.abort()
    liveSub = null
  }
})

/** 当前变量 = 上次运行各节点输出（按节点 ID 与 outputVar 双写，与引擎别名表一致） */
function fillDebugVars() {
  const vars = {}
  for (const run of nodeRuns.value) {
    if (run.status !== 'SUCCESS') continue
    let output = run.outputData
    if (typeof output === 'string') {
      try { output = JSON.parse(output) } catch (e) { /* 文本输出原样 */ }
    }
    vars[run.nodeId] = output
    const node = store.nodes.find(n => n.id === run.nodeId)
    if (node?.data?.outputVar) vars[node.data.outputVar] = output
  }
  if (Object.keys(vars).length) {
    debugVars.value = JSON.stringify(vars, null, 2)
  }
}

// ---------- 展示工具 ----------
function statusTagType(status) {
  return { SUCCESS: 'success', FAILED: 'danger', RUNNING: 'warning', WAITING: 'warning', SKIPPED: 'info' }[status] || 'info'
}

function pretty(value) {
  if (value == null) return ''
  if (typeof value === 'string') {
    try { return JSON.stringify(JSON.parse(value), null, 2) } catch (e) { return value }
  }
  return JSON.stringify(value, null, 2)
}

/** 运行结果块（成功/失败 + 输出/错误 + 耗时） */
const ResultBlock = defineComponent({
  props: { result: { type: Object, default: null } },
  setup(rprops) {
    return () => {
      if (!rprops.result) {
        return null
      }
      const ok = rprops.result.status === 'SUCCESS'
      const children = [
        h('div', { class: 'result-line' },
          (ok ? '✅ 执行成功' : '❌ 执行失败')
          + `（${rprops.result.costMs ?? 0} ms` + (rprops.result.draftRun ? '，试运行' : '') + '）')
      ]
      if (rprops.result.output != null && rprops.result.output !== '') {
        children.push(h('pre', { class: 'out-pre' }, pretty(rprops.result.output)))
      }
      if (rprops.result.errorMsg) {
        children.push(h('div', { class: 'err-text' }, '错误：' + rprops.result.errorMsg))
      }
      return h('div', { style: 'margin-top: 12px' }, children)
    }
  }
})
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
  width: 100%;
}
.code-area :deep(textarea) {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
}
.out-pre {
  margin: 0;
  max-height: 300px;
  overflow: auto;
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-all;
}
.err-text {
  color: #f56c6c;
  font-size: 12px;
  margin-top: 6px;
  white-space: pre-wrap;
  word-break: break-all;
}
.result-line {
  font-size: 13px;
  margin-bottom: 6px;
}
.live-line {
  font-size: 12px;
  color: #e6a23c;
  margin-top: 6px;
}
</style>
