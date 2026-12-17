<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" class="search-form">
        <el-form-item label="目标类型">
          <el-select v-model="queryParams.bizType" placeholder="全部" clearable style="width: 140px" @change="fetchList">
            <el-option label="工作流" value="WORKFLOW" />
            <el-option label="智能体" value="AGENT" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标对象">
          <el-select v-model="queryParams.bizId" filterable clearable placeholder="全部" style="width: 240px" @change="fetchList">
            <el-option v-for="t in targetOptions" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="fetchList">搜索</el-button>
          <el-button :icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="table-toolbar">
        <el-button type="primary" :icon="Plus" @click="openGenerate">生成密钥</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" border stripe>
        <el-table-column label="密钥" prop="keyPrefix" width="130">
          <template #default="{ row }">
            <code>{{ row.keyPrefix }}****</code>
          </template>
        </el-table-column>
        <el-table-column label="名称" prop="name" min-width="120" show-overflow-tooltip />
        <el-table-column label="目标" width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag size="small" :type="row.bizType === 'WORKFLOW' ? 'primary' : 'success'">
              {{ row.bizType === 'WORKFLOW' ? '工作流' : '智能体' }}
            </el-tag>
            <span style="margin-left: 6px">{{ row.bizName || row.bizId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="有效期至" prop="expireTime" width="170">
          <template #default="{ row }">
            <span v-if="!row.expireTime">永久</span>
            <span v-else :style="expired(row) ? 'color: #f56c6c' : ''">{{ row.expireTime }}</span>
          </template>
        </el-table-column>
        <el-table-column label="限流(次/分)" prop="rateLimitPm" width="110" align="center">
          <template #default="{ row }">{{ row.rateLimitPm > 0 ? row.rateLimitPm : '不限' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 0 ? 'success' : 'info'" size="small">
              {{ row.status === 0 ? '有效' : '已吊销' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近使用" prop="lastUsedTime" width="170">
          <template #default="{ row }">{{ row.lastUsedTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="创建时间" prop="createTime" width="170">
          <template #default="{ row }">{{ row.createTime }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" :icon="Document" @click="openLogs(row)">调用日志</el-button>
            <el-button v-if="row.status === 0" size="small" type="danger" :icon="CircleClose" @click="handleRevoke(row)">吊销</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 生成密钥对话框 -->
    <el-dialog v-model="generateOpen" title="生成 API 密钥" width="560px" append-to-body destroy-on-close>
      <el-form v-if="!generated" ref="genFormRef" :model="genForm" :rules="genRules" label-width="110px">
        <el-form-item label="目标类型" prop="bizType">
          <el-radio-group v-model="genForm.bizType" @change="genForm.bizId = null; loadTargets()">
            <el-radio value="WORKFLOW">工作流</el-radio>
            <el-radio value="AGENT">智能体</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="目标对象" prop="bizId">
          <el-select v-model="genForm.bizId" filterable placeholder="选择已发布的对象" style="width: 100%">
            <el-option v-for="t in publishedTargets" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
          <div class="form-tip">只能为已发布的对象生成密钥</div>
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="genForm.name" placeholder="如 打包脚本调用" maxlength="128" />
        </el-form-item>
        <el-form-item label="有效期">
          <el-date-picker v-model="genForm.expireDays" type="number" placeholder="留空永久" style="width: 160px" />
          <span style="margin-left: 8px">天</span>
        </el-form-item>
        <el-form-item label="限流">
          <el-input-number v-model="genForm.rateLimitPm" :min="0" :max="100000" style="width: 160px" />
          <span style="margin-left: 8px">次/分钟（0 不限）</span>
        </el-form-item>
      </el-form>

      <!-- 生成结果：完整密钥只显示一次 -->
      <div v-else class="key-result">
        <el-alert type="warning" :closable="false" show-icon title="请立即保存密钥" description="完整密钥仅此一次展示，关闭后无法再次查看。" />
        <div class="key-plain">
          <code>{{ generated.apiKey }}</code>
        </div>
        <div class="key-usage">
          <p>调用示例：</p>
          <pre v-pre>curl -X POST '{{baseUrl}}/api/open/v1/{{generated.bizType === 'WORKFLOW' ? 'workflow/DEF_CODE/run' : 'agent/AG_CODE/chat'}}' \
  -H 'Authorization: Bearer {{generated.apiKey}}' \
  -H 'Content-Type: application/json' \
  -d '{{ generated.bizType === 'WORKFLOW' ? '{"input": "value"}' : '{"message": "你好"}' }}'</pre>
        </div>
        <div class="key-actions">
          <el-button type="primary" :icon="CopyDocument" @click="copyKey(generated.apiKey)">复制密钥</el-button>
          <el-button :icon="Download" @click="downloadKey">下载保存</el-button>
        </div>
      </div>

      <template #footer>
        <el-button v-if="!generated" @click="generateOpen = false">取消</el-button>
        <el-button v-if="!generated" type="primary" :loading="generating" @click="handleGenerate">生成</el-button>
        <el-button v-else type="primary" @click="finishGenerate">我已保存，关闭</el-button>
      </template>
    </el-dialog>

    <!-- 调用日志抽屉 -->
    <el-drawer v-model="logsOpen" :title="`调用日志：${currentKey?.keyPrefix || ''}****`" size="720px">
      <el-table v-loading="logsLoading" :data="logRows" border size="small">
        <el-table-column label="时间" prop="createTime" width="170" />
        <el-table-column label="目标" width="90">
          <template #default="{ row }">{{ row.bizType === 'WORKFLOW' ? '工作流' : '智能体' }}</template>
        </el-table-column>
        <el-table-column label="状态码" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.statusCode < 400 ? 'success' : 'danger'">{{ row.statusCode }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="90" align="center">
          <template #default="{ row }">{{ row.costMs }}ms</template>
        </el-table-column>
        <el-table-column label="入参摘要" prop="requestSummary" min-width="160" show-overflow-tooltip />
        <el-table-column label="错误" prop="errorMsg" min-width="120" show-overflow-tooltip />
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { Search, Refresh, Plus, Document, CircleClose, CopyDocument, Download } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listApiKeys, generateApiKey, revokeApiKey, apiKeyLogs } from '@/api/publish'
import { listDefs } from '@/api/workflow'
import { listAgents } from '@/api/agent'

defineOptions({ name: 'PublishApikey' })

const loading = ref(false)
const rows = ref([])
const queryParams = reactive({ bizType: null, bizId: null })
const targetOptions = ref([])

// 目标对象下拉：工作流/智能体（含已发布筛选标记）
async function loadTargets() {
  const type = queryParams.bizType
  if (!type) {
    targetOptions.value = []
    return
  }
  try {
    if (type === 'WORKFLOW') {
      const res = await listDefs({ pageNum: 1, pageSize: 200 })
      const list = res.rows || res.data?.rows || []
      targetOptions.value = list.map(d => ({ id: d.defId, name: d.defName, published: d.published }))
    } else {
      const res = await listAgents({ pageNum: 1, pageSize: 200 })
      const list = res.rows || res.data?.rows || []
      targetOptions.value = list.map(a => ({ id: a.agentId, name: a.agentName, published: a.status }))
    }
  } catch (e) {
    targetOptions.value = []
  }
}

function fetchList() {
  if (queryParams.bizType && !queryParams.bizId) {
    // 选了类型但没选对象时，按类型整体过滤
  }
  loading.value = true
  listApiKeys({ bizType: queryParams.bizType || undefined, bizId: queryParams.bizId || undefined })
    .then(res => { rows.value = res.data || [] })
    .finally(() => { loading.value = false })
}

function resetQuery() {
  queryParams.bizType = null
  queryParams.bizId = null
  targetOptions.value = []
  fetchList()
}

function expired(row) {
  return row.expireTime && new Date(row.expireTime) < new Date()
}

// ====================== 生成密钥 ======================
const generateOpen = ref(false)
const generating = ref(false)
const generated = ref(null)
const genFormRef = ref()
const publishedTargets = ref([])
const genForm = reactive({ bizType: 'WORKFLOW', bizId: null, name: '', expireDays: null, rateLimitPm: 0 })
const genRules = {
  bizType: [{ required: true, message: '请选择类型', trigger: 'change' }],
  bizId: [{ required: true, message: '请选择已发布的目标对象', trigger: 'change' }]
}

async function openGenerate() {
  generated.value = null
  genForm.bizType = 'WORKFLOW'
  genForm.bizId = null
  genForm.name = ''
  genForm.expireDays = null
  genForm.rateLimitPm = 0
  generateOpen.value = true
  await loadPublishedTargets()
}

async function loadPublishedTargets() {
  try {
    if (genForm.bizType === 'WORKFLOW') {
      const res = await listDefs({ pageNum: 1, pageSize: 200, status: 1 })
      const list = res.rows || res.data?.rows || []
      publishedTargets.value = list.map(d => ({ id: d.defId, name: d.defName }))
    } else {
      const res = await listAgents({ pageNum: 1, pageSize: 200, status: 1 })
      const list = res.rows || res.data?.rows || []
      publishedTargets.value = list.map(a => ({ id: a.agentId, name: a.agentName }))
    }
  } catch (e) {
    publishedTargets.value = []
  }
}

function handleGenerate() {
  genFormRef.value?.validate(async valid => {
    if (!valid) return
    generating.value = true
    try {
      const body = {
        bizType: genForm.bizType,
        bizId: genForm.bizId,
        name: genForm.name || null,
        expireTime: genForm.expireDays
          ? new Date(Date.now() + Number(genForm.expireDays) * 86400000).toISOString().substring(0, 19)
          : null,
        rateLimitPm: genForm.rateLimitPm || 0
      }
      const res = await generateApiKey(body)
      generated.value = res.data
      fetchList()
    } finally {
      generating.value = false
    }
  })
}

function copyKey(key) {
  navigator.clipboard?.writeText(key).then(() => ElMessage.success('已复制到剪贴板'))
}

function downloadKey() {
  const text = `AI Platform API Key\n${generated.value.apiKey}\n目标: ${generated.value.bizType} #${generated.value.bizId}\n`
  const blob = new Blob([text], { type: 'text/plain' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `apikey-${generated.value.keyPrefix}.txt`
  link.click()
  URL.revokeObjectURL(link.href)
}

function finishGenerate() {
  generateOpen.value = false
  generated.value = null
}

// ====================== 吊销 ======================
async function handleRevoke(row) {
  try {
    await ElMessageBox.confirm(
      `确定吊销密钥 ${row.keyPrefix}****？吊销后使用该密钥的调用将立即失效（401）。`,
      '吊销密钥', { type: 'warning', confirmButtonText: '确定吊销', cancelButtonText: '取消' }
    )
    await revokeApiKey(row.keyId)
    ElMessage.success('密钥已吊销')
    fetchList()
  } catch (e) {
    if (e !== 'cancel') console.error(e)
  }
}

// ====================== 调用日志 ======================
const logsOpen = ref(false)
const logsLoading = ref(false)
const logRows = ref([])
const currentKey = ref(null)

function openLogs(row) {
  currentKey.value = row
  logsOpen.value = true
  logsLoading.value = true
  apiKeyLogs(row.keyId, 50)
    .then(res => { logRows.value = res.data || [] })
    .finally(() => { logsLoading.value = false })
}

const baseUrl = window.location.origin

onMounted(() => fetchList())
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
}
.key-result {
  padding: 0 4px;
}
.key-plain {
  margin: 16px 0;
  padding: 12px 16px;
  background: #f5f7fa;
  border-radius: 6px;
  word-break: break-all;
  font-size: 15px;
  font-weight: 600;
}
.key-usage p {
  margin: 0 0 6px;
  color: #606266;
  font-size: 13px;
}
.key-usage pre {
  background: #1e1e1e;
  color: #d4d4d4;
  padding: 12px 16px;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.6;
  overflow-x: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
.key-actions {
  margin-top: 16px;
  display: flex;
  gap: 12px;
}
</style>
