<template>
  <div class="page-container">
    <el-alert
      v-if="!loading && rows.length === 0"
      type="info"
      :closable="false"
      show-icon
      title="暂无工具注册"
      description="工具是智能体 function calling 与工作流 tool 节点的统一能力来源：可注册内置知识库检索、已发布工作流、技能脚本，或按声明式配置自定义 HTTP 插件、批量导入 OpenAPI 文档。"
      style="margin-bottom: 16px"
    />

    <el-card shadow="never" class="page-card">
      <el-form :inline="true" :model="queryParams" class="search-form">
        <el-form-item label="关键词">
          <el-input v-model="queryParams.keyword" placeholder="名称/编码" clearable style="width: 180px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="queryParams.toolType" placeholder="全部" clearable style="width: 150px">
            <el-option v-for="t in TOOL_TYPES" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 120px">
            <el-option label="正常" :value="0" />
            <el-option label="停用" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleQuery">搜索</el-button>
          <el-button :icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="table-toolbar">
        <el-button type="primary" :icon="Plus" @click="handleAdd">注册工具</el-button>
        <el-button :icon="Upload" @click="handleImport">导入 OpenAPI</el-button>
        <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" border>
        <el-table-column label="工具" min-width="220">
          <template #default="{ row }">
            <span style="margin-right: 6px">{{ row.icon || '🔧' }}</span>
            <span>{{ row.toolName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="编码" prop="toolCode" width="150" show-overflow-tooltip />
        <el-table-column label="类型" width="130" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.toolType)" size="small" effect="plain">
              {{ typeLabel(row.toolType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="用途说明" prop="description" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.description">{{ row.description }}</span>
            <span v-else class="empty-tip">-</span>
          </template>
        </el-table-column>
        <el-table-column label="来源" width="140" align="center" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.toolType === 'WORKFLOW'">工作流 #{{ row.refId }}</span>
            <span v-else-if="row.toolType === 'SKILL_SCRIPT'">脚本 #{{ row.refId }}</span>
            <span v-else-if="row.toolType === 'CUSTOM_HTTP'">HTTP 插件</span>
            <span v-else>内置</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.status" :active-value="0" :inactive-value="1" @change="(val) => handleStatusChange(row, val)" />
          </template>
        </el-table-column>
        <el-table-column label="创建时间" prop="createTime" width="160" align="center" />
        <el-table-column label="操作" width="200" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="VideoPlay" @click="handleTest(row)">测试</el-button>
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无工具</div>
        </template>
      </el-table>

      <div class="pagination-container">
        <el-pagination
          v-model:current-page="queryParams.pageNum"
          v-model:page-size="queryParams.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="fetchList"
          @current-change="fetchList"
        />
      </div>
    </el-card>

    <!-- 新增/编辑弹窗（按类型动态字段） -->
    <el-dialog v-model="open" :title="title" width="760px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="工具类型" prop="toolType">
              <el-select v-model="form.toolType" style="width: 100%" :disabled="!!form.toolId">
                <el-option v-for="t in TOOL_TYPES" :key="t.value" :label="t.label" :value="t.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="图标">
              <el-input v-model="form.icon" placeholder="emoji，如 🔍" maxlength="8" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="工具编码" prop="toolCode">
              <el-input v-model="form.toolCode" placeholder="全局唯一，如 knowledge_search" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="工具名称" prop="toolName">
              <el-input v-model="form.toolName" placeholder="如 知识库检索" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="用途说明">
              <el-input v-model="form.description" type="textarea" :rows="2"
                placeholder="给大模型看的功能说明，决定它何时调用该工具" />
            </el-form-item>
          </el-col>

          <!-- BUILTIN：系统注册，仅可改描述/状态 -->
          <el-col v-if="form.toolType === 'BUILTIN'" :span="24">
            <el-alert type="info" :closable="false" show-icon
              title="内置工具由系统自动注册（如知识库检索），仅支持调整描述与启停状态" />
          </el-col>

          <!-- WORKFLOW：选择已发布工作流 -->
          <template v-if="form.toolType === 'WORKFLOW'">
            <el-col :span="24">
              <el-form-item label="来源工作流" prop="refId">
                <el-select v-model="form.refId" filterable placeholder="仅可选择已发布工作流" style="width: 100%">
                  <el-option v-for="w in workflows" :key="w.defId" :label="w.defName" :value="w.defId">
                    <span>{{ w.defName }}</span>
                    <span class="empty-tip" style="float: right">v{{ w.publishedVersion || 1 }}</span>
                  </el-option>
                </el-select>
              </el-form-item>
            </el-col>
          </template>

          <!-- SKILL_SCRIPT：技能 → 脚本二级选择 -->
          <template v-if="form.toolType === 'SKILL_SCRIPT'">
            <el-col :span="12">
              <el-form-item label="所属技能">
                <el-select v-model="skillId" filterable placeholder="选择技能" style="width: 100%" @change="loadScripts">
                  <el-option v-for="s in skillList" :key="s.skillId" :label="s.skillName" :value="s.skillId" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="来源脚本" prop="refId">
                <el-select v-model="form.refId" filterable placeholder="选择脚本" style="width: 100%">
                  <el-option v-for="s in scripts" :key="s.scriptId" :label="s.scriptName || s.scriptCode" :value="s.scriptId" />
                </el-select>
              </el-form-item>
            </el-col>
          </template>

          <!-- CUSTOM_HTTP：声明式插件配置 -->
          <template v-if="form.toolType === 'CUSTOM_HTTP'">
            <el-col :span="6">
              <el-form-item label="请求方法">
                <el-select v-model="httpConfig.method" style="width: 100%">
                  <el-option v-for="m in ['GET', 'POST', 'PUT', 'DELETE', 'PATCH']" :key="m" :label="m" :value="m" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="18">
              <el-form-item label="请求地址" prop="httpUrl">
                <el-input v-model="httpConfig.url" placeholder="https://api.example.com/weather/{city}（{var} 为路径变量）" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="请求头">
                <el-input v-model="httpConfig.headersText" type="textarea" :rows="2"
                  placeholder='JSON 常量请求头，如 {"X-Token": "abc"}' />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="认证方式">
                <el-select v-model="httpConfig.authType" style="width: 100%">
                  <el-option label="无" value="none" />
                  <el-option label="Bearer Token" value="bearer" />
                  <el-option label="API Key" value="apiKey" />
                  <el-option label="Basic" value="basic" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="16">
              <el-form-item label="认证凭据">
                <el-input v-if="httpConfig.authType === 'apiKey'"
                  v-model="httpConfig.authToken" placeholder="X-Api-Key: <token>" />
                <el-input v-else-if="httpConfig.authType === 'basic'"
                  v-model="httpConfig.authToken" placeholder="username:password" />
                <el-input v-else v-model="httpConfig.authToken" placeholder="Token" :disabled="httpConfig.authType === 'none'" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="参数声明">
                <el-table :data="httpConfig.params" size="small" border>
                  <el-table-column label="参数名" width="140">
                    <template #default="{ row }">
                      <el-input v-model="row.name" placeholder="如 city" size="small" />
                    </template>
                  </el-table-column>
                  <el-table-column label="位置" width="110">
                    <template #default="{ row }">
                      <el-select v-model="row.in" size="small">
                        <el-option v-for="p in ['path', 'query', 'body', 'header']" :key="p" :label="p" :value="p" />
                      </el-select>
                    </template>
                  </el-table-column>
                  <el-table-column label="必填" width="70" align="center">
                    <template #default="{ row }">
                      <el-switch v-model="row.required" size="small" />
                    </template>
                  </el-table-column>
                  <el-table-column label="类型" width="100">
                    <template #default="{ row }">
                      <el-select v-model="row.type" size="small">
                        <el-option v-for="t in ['string', 'integer', 'number', 'boolean']" :key="t" :label="t" :value="t" />
                      </el-select>
                    </template>
                  </el-table-column>
                  <el-table-column label="说明" min-width="140">
                    <template #default="{ row }">
                      <el-input v-model="row.description" size="small" />
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="70" align="center">
                    <template #default="{ $index }">
                      <el-button link type="danger" :icon="Delete" size="small" @click="httpConfig.params.splice($index, 1)" />
                    </template>
                  </el-table-column>
                </el-table>
                <el-button :icon="Plus" size="small" style="margin-top: 6px; width: 100%" @click="httpConfig.params.push({ name: '', in: 'query', required: false, type: 'string', description: '' })">
                  添加参数
                </el-button>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="提取路径">
                <el-input v-model="httpConfig.extractPath" placeholder="如 data.temp（缺省返回整个响应体）" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="超时(毫秒)">
                <el-input-number v-model="httpConfig.timeoutMs" :min="1000" :max="600000" :step="1000" style="width: 100%" />
              </el-form-item>
            </el-col>
          </template>

          <el-col :span="24">
            <el-form-item label="状态">
              <el-switch v-model="form.status" :active-value="0" :inactive-value="1" active-text="正常" inactive-text="停用" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="open = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 试运行抽屉 -->
    <el-drawer v-model="testOpen" :title="`试运行：${testToolName}`" size="520px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="输入参数">
          <el-input v-model="testArgs" type="textarea" :rows="6" placeholder='JSON 入参，如 {"query": "周报"}' />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="testing" :icon="VideoPlay" @click="doTest">执 行</el-button>
        </el-form-item>
      </el-form>
      <el-alert v-if="testResult" :type="testResult.success ? 'success' : 'error'" :closable="false" show-icon
        :title="testResult.success ? '执行成功' : '执行失败'" style="margin-bottom: 12px" />
      <el-descriptions v-if="testResult" :column="2" border size="small">
        <el-descriptions-item label="工具">{{ testResult.toolName }}</el-descriptions-item>
        <el-descriptions-item label="耗时">{{ testResult.costMs }} ms</el-descriptions-item>
        <el-descriptions-item label="结果/错误" :span="2">
          <div style="white-space: pre-wrap; max-height: 320px; overflow: auto; font-size: 12px">{{ testResult.result || testResult.errorMsg }}</div>
        </el-descriptions-item>
      </el-descriptions>
    </el-drawer>

    <!-- OpenAPI 导入 -->
    <el-dialog v-model="importOpen" title="导入 OpenAPI 3.x 文档" width="680px" append-to-body>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="每个 operation 生成一个 CUSTOM_HTTP 工具"
        description="文档需包含 paths 与各 operation 的 responses；已存在相同编码（operationId）的工具会跳过。" />
      <el-input v-model="openApiContent" type="textarea" :rows="12"
        placeholder="粘贴 openapi: 3.0.x 的 YAML 或 JSON 文档" />
      <el-descriptions v-if="importResult" :column="3" border size="small" style="margin-top: 12px">
        <el-descriptions-item label="导入">{{ importResult.count }}</el-descriptions-item>
        <el-descriptions-item label="跳过">{{ (importResult.skipped || []).length }}</el-descriptions-item>
        <el-descriptions-item label="明细" :span="1">
          <span class="empty-tip">{{ (importResult.skipped || []).join('、') || '-' }}</span>
        </el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="importOpen = false">关 闭</el-button>
        <el-button type="primary" :loading="importing" :disabled="!openApiContent || !openApiContent.trim()" @click="doImport">开始导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Plus, Edit, Delete, Upload, VideoPlay } from '@element-plus/icons-vue'
import { listTools, getTool, addTool, editTool, delTool, changeToolStatus, testTool, importOpenApi } from '@/api/tools'
import { listDefs } from '@/api/workflow'
import { skillOptions, listSkillScripts } from '@/api/skill'

const TOOL_TYPES = [
  { label: '内置工具', value: 'BUILTIN', tag: 'success' },
  { label: '已发布工作流', value: 'WORKFLOW', tag: 'primary' },
  { label: '技能脚本', value: 'SKILL_SCRIPT', tag: 'warning' },
  { label: '自定义 HTTP 插件', value: 'CUSTOM_HTTP', tag: 'danger' }
]

const loading = ref(false)
const submitting = ref(false)
const testing = ref(false)
const importing = ref(false)
const rows = ref([])
const total = ref(0)
const open = ref(false)
const title = ref('')
const formRef = ref()

const queryParams = reactive({ pageNum: 1, pageSize: 10, keyword: '', toolType: '', status: undefined })

// 来源选项
const workflows = ref([])
const skillList = ref([])
const scripts = ref([])
const skillId = ref(undefined)

// 试运行
const testOpen = ref(false)
const testToolName = ref('')
const testToolId = ref(null)
const testArgs = ref('{}')
const testResult = ref(null)

// OpenAPI 导入
const importOpen = ref(false)
const openApiContent = ref('')
const importResult = ref(null)

const defaultHttpConfig = () => ({
  method: 'GET',
  url: '',
  headersText: '',
  authType: 'none',
  authToken: '',
  params: [],
  extractPath: '',
  timeoutMs: 30000
})
const httpConfig = reactive(defaultHttpConfig())

const defaultForm = () => ({
  toolId: undefined,
  toolCode: '',
  toolName: '',
  toolType: 'CUSTOM_HTTP',
  description: '',
  icon: '',
  refId: undefined,
  configJson: '',
  status: 0
})
const form = ref(defaultForm())

const rules = {
  toolCode: [{ required: true, message: '工具编码不能为空', trigger: 'blur' }],
  toolName: [{ required: true, message: '工具名称不能为空', trigger: 'blur' }],
  toolType: [{ required: true, message: '工具类型不能为空', trigger: 'change' }],
  refId: [{ required: true, message: '请选择来源对象', trigger: 'change' }],
  httpUrl: [{ required: true, message: '请求地址不能为空', trigger: 'blur' }]
}

function typeLabel(type) {
  return (TOOL_TYPES.find((t) => t.value === type) || {}).label || type
}

function typeTag(type) {
  return (TOOL_TYPES.find((t) => t.value === type) || {}).tag || 'info'
}

function fetchList() {
  loading.value = true
  listTools(queryParams)
    .then((res) => {
      rows.value = res.rows || []
      total.value = res.total || 0
    })
    .finally(() => {
      loading.value = false
    })
}

function loadWorkflowOptions() {
  listDefs({ pageNum: 1, pageSize: 100 }).then((res) => {
    // 仅已发布工作流可注册为工具（后端同样强校验）
    workflows.value = (res.rows || []).filter((w) => w.published === 1)
  })
}

function loadSkillOptions() {
  skillOptions().then((res) => {
    skillList.value = Array.isArray(res) ? res : []
  })
}

async function loadScripts() {
  scripts.value = []
  if (!skillId.value) return
  try {
    scripts.value = (await listSkillScripts(skillId.value)) || []
  } catch (e) {
    scripts.value = []
  }
}

function handleQuery() {
  queryParams.pageNum = 1
  fetchList()
}

function resetQuery() {
  queryParams.keyword = ''
  queryParams.toolType = ''
  queryParams.status = undefined
  handleQuery()
}

function resetHttpConfig() {
  Object.assign(httpConfig, defaultHttpConfig())
}

function handleAdd() {
  form.value = defaultForm()
  resetHttpConfig()
  skillId.value = undefined
  scripts.value = []
  title.value = '注册工具'
  open.value = true
}

function handleEdit(row) {
  getTool(row.toolId).then((detail) => {
    form.value = { ...defaultForm(), ...detail }
    title.value = '修改工具'
    open.value = true
    if (form.value.toolType === 'CUSTOM_HTTP') {
      parseHttpConfig(form.value.configJson)
    }
  })
}

function parseHttpConfig(configJson) {
  resetHttpConfig()
  let config = {}
  try {
    config = JSON.parse(configJson || '{}') || {}
  } catch (e) {
    config = {}
  }
  httpConfig.method = config.method || 'GET'
  httpConfig.url = config.url || ''
  httpConfig.headersText = config.headers ? JSON.stringify(config.headers) : ''
  const auth = config.auth || {}
  httpConfig.authType = auth.type || 'none'
  httpConfig.authToken = auth.type === 'basic' ? `${auth.username || ''}:${auth.password || ''}` : (auth.token || '')
  httpConfig.params = (config.params || []).map((p) => ({
    name: p.name || '',
    in: p.in || 'query',
    required: !!p.required,
    type: p.type || 'string',
    description: p.description || ''
  }))
  httpConfig.extractPath = config.extractPath || ''
  httpConfig.timeoutMs = config.timeoutMs || 30000
}

function buildConfigJson() {
  if (form.value.toolType !== 'CUSTOM_HTTP') return ''
  const config = {
    method: httpConfig.method,
    url: httpConfig.url,
    params: httpConfig.params.filter((p) => p.name),
    extractPath: httpConfig.extractPath || undefined,
    timeoutMs: httpConfig.timeoutMs
  }
  if (httpConfig.headersText.trim()) {
    try {
      config.headers = JSON.parse(httpConfig.headersText)
    } catch (e) {
      ElMessage.warning('请求头不是合法 JSON，已忽略')
    }
  }
  if (httpConfig.authType !== 'none' && httpConfig.authToken) {
    if (httpConfig.authType === 'basic') {
      const idx = httpConfig.authToken.indexOf(':')
      const username = httpConfig.authToken.substring(0, idx)
      const password = httpConfig.authToken.substring(idx + 1)
      config.auth = { type: 'basic', username, password }
    } else if (httpConfig.authType === 'apiKey') {
      const idx = httpConfig.authToken.indexOf(':')
      config.auth = idx > 0
        ? { type: 'apiKey', headerName: httpConfig.authToken.substring(0, idx), token: httpConfig.authToken.substring(idx + 1) }
        : { type: 'apiKey', token: httpConfig.authToken }
    } else {
      config.auth = { type: httpConfig.authType, token: httpConfig.authToken }
    }
  }
  return JSON.stringify(config)
}

function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    if (form.value.toolType === 'CUSTOM_HTTP' && !httpConfig.url) {
      ElMessage.warning('请填写 HTTP 请求地址')
      return
    }
    submitting.value = true
    const payload = { ...form.value, configJson: buildConfigJson() }
    const api = payload.toolId ? editTool(payload) : addTool(payload)
    api
      .then(() => {
        ElMessage.success(payload.toolId ? '修改成功' : '注册成功')
        open.value = false
        fetchList()
      })
      .finally(() => {
        submitting.value = false
      })
  })
}

function handleStatusChange(row, val) {
  changeToolStatus(row.toolId, val).then(() => {
    ElMessage.success(val === 0 ? '已启用' : '已停用')
  })
}

function handleDelete(row) {
  ElMessageBox.confirm(`确认删除工具「${row.toolName}」吗？删除后智能体将无法再调用该工具。`, '提示', { type: 'warning' }).then(() => {
    delTool(row.toolId).then(() => {
      ElMessage.success('删除成功')
      fetchList()
    })
  })
}

function handleTest(row) {
  testToolId.value = row.toolId
  testToolName.value = row.toolName
  testResult.value = null
  testArgs.value = '{}'
  testOpen.value = true
}

function doTest() {
  testing.value = true
  testResult.value = null
  testTool(testToolId.value, testArgs.value)
    .then((res) => {
      testResult.value = res
    })
    .catch((e) => {
      testResult.value = { success: false, errorMsg: e?.message || '执行失败', costMs: 0, toolName: testToolName.value }
    })
    .finally(() => {
      testing.value = false
    })
}

function handleImport() {
  importResult.value = null
  importOpen.value = true
}

function doImport() {
  importing.value = true
  importOpenApi(openApiContent.value)
    .then((res) => {
      importResult.value = res
      ElMessage.success(`导入完成：${res.count} 个工具`)
      fetchList()
    })
    .finally(() => {
      importing.value = false
    })
}

onMounted(() => {
  fetchList()
  loadWorkflowOptions()
  loadSkillOptions()
})
</script>

<style scoped>
.search-form {
  margin-bottom: 0;
}
</style>
