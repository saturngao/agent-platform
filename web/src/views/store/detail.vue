<template>
  <div class="page-container" v-loading="loading">
    <el-card shadow="never" class="page-card" v-if="app">
      <el-page-header @back="goBack" :content="app.name" />

      <div class="detail-head">
        <div class="detail-icon">{{ app.icon || (app.bizType === 'WORKFLOW' ? '⚙️' : '🤖') }}</div>
        <div class="detail-meta">
          <h2>{{ app.name }} <el-tag size="small">v{{ app.version }}</el-tag></h2>
          <p class="detail-author">作者：{{ app.author || '匿名' }} · 分类：{{ app.category || '未分类' }}</p>
          <p class="detail-stats">
            使用 {{ app.useCount || 0 }} 次 · 收藏 {{ app.favoriteCount || 0 }} 人
            <span v-if="app.lastUsedTime">· 最近使用 {{ app.lastUsedTime }}</span>
          </p>
        </div>
        <div class="detail-actions">
          <el-button :icon="app.favorited ? StarFilled : Star" :type="app.favorited ? 'warning' : ''"
            @click="toggleFavorite">
            {{ app.favorited ? '已收藏' : '收藏' }}
          </el-button>
          <el-button type="primary" @click="useApp">使用</el-button>
        </div>
      </div>

      <el-divider />

      <el-descriptions title="应用信息" :column="2" border>
        <el-descriptions-item label="类型">
          <el-tag :type="app.bizType === 'WORKFLOW' ? 'primary' : 'success'">
            {{ app.bizType === 'WORKFLOW' ? '工作流' : '智能体' }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="标识">{{ app.code }}</el-descriptions-item>
        <el-descriptions-item label="使用次数">{{ app.useCount || 0 }}</el-descriptions-item>
        <el-descriptions-item label="收藏数">{{ app.favoriteCount || 0 }}</el-descriptions-item>
        <el-descriptions-item label="当前版本">v{{ app.version }}</el-descriptions-item>
        <el-descriptions-item label="最近使用">{{ app.lastUsedTime || '—' }}</el-descriptions-item>
        <el-descriptions-item label="描述" :span="2">{{ app.description || '暂无描述' }}</el-descriptions-item>
        <el-descriptions-item v-if="app.modelName" label="模型">{{ app.modelName }}</el-descriptions-item>
      </el-descriptions>

      <div v-if="app.bizType === 'WORKFLOW' && formItems.length" class="input-section">
        <h3>入参定义</h3>
        <el-form label-width="120px">
          <el-form-item v-for="f in formItems" :key="f.field" :label="f.label" :required="f.required">
            <el-input v-model="runParams[f.field]" :placeholder="f.description || ('请输入' + f.label)" />
          </el-form-item>
        </el-form>
        <el-button type="primary" :loading="running" @click="handleRun">运行工作流</el-button>
      </div>
    </el-card>

    <el-dialog v-model="resultOpen" title="执行结果" width="640px" append-to-body>
      <el-descriptions v-if="runResult" :column="2" border>
        <el-descriptions-item label="实例ID">{{ runResult.instanceId }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="runResult.status === 'SUCCESS' ? 'success' : 'danger'">{{ runResult.status }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="耗时">{{ runResult.costMs }}ms</el-descriptions-item>
      </el-descriptions>
      <div v-if="runResult?.errorMsg" class="result-error">{{ runResult.errorMsg }}</div>
      <div v-if="runResult?.output" class="result-output">
        <pre>{{ typeof runResult.output === 'object' ? JSON.stringify(runResult.output, null, 2) : runResult.output }}</pre>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Star, StarFilled } from '@element-plus/icons-vue'
import { storeAppDetail, favoriteApp, runStoreWorkflow, useStoreAgent } from '@/api/publish'

defineOptions({ name: 'StoreDetail' })

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const app = ref(null)
const formItems = ref([])
const runParams = ref({})
const running = ref(false)
const resultOpen = ref(false)
const runResult = ref(null)

async function fetchDetail() {
  loading.value = true
  try {
    const res = await storeAppDetail(route.params.bizType, route.params.bizId)
    app.value = res.data
    parseInputSchema(app.value.inputSchema)
  } finally {
    loading.value = false
  }
}

function parseInputSchema(schemaJson) {
  formItems.value = []
  try {
    const schema = schemaJson ? JSON.parse(schemaJson) : null
    if (schema?.properties) {
      const required = schema.required || []
      for (const [field, def] of Object.entries(schema.properties)) {
        formItems.value.push({
          field,
          label: def.title || field,
          required: required.includes(field),
          description: def.description
        })
      }
    }
  } catch (e) {
    formItems.value = []
  }
}

async function toggleFavorite() {
  await favoriteApp(app.value.bizType, app.value.bizId, !app.value.favorited)
  app.value.favorited = !app.value.favorited
  app.value.favoriteCount += app.value.favorited ? 1 : -1
}

function goBack() {
  router.push('/store/apps')
}

async function useApp() {
  if (app.value.bizType === 'AGENT') {
    await useStoreAgent(app.value.bizId)
    router.push(`/agent/chat/${app.value.bizId}`)
  } else if (formItems.value.length) {
    ElMessage.info('请在下方填写入参后运行')
  } else {
    handleRun()
  }
}

async function handleRun() {
  running.value = true
  try {
    const res = await runStoreWorkflow(app.value.bizId, runParams.value)
    runResult.value = res.data
    resultOpen.value = true
    fetchDetail()
  } finally {
    running.value = false
  }
}

onMounted(() => fetchDetail())
</script>

<style scoped>
.detail-head {
  display: flex;
  align-items: center;
  gap: 20px;
  margin-top: 20px;
}
.detail-icon {
  width: 72px;
  height: 72px;
  border-radius: 12px;
  background: #f0f2f5;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 40px;
  flex-shrink: 0;
}
.detail-meta {
  flex: 1;
}
.detail-meta h2 {
  margin: 0 0 8px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.detail-author {
  margin: 0 0 4px;
  color: #909399;
  font-size: 13px;
}
.detail-stats {
  margin: 0;
  color: #606266;
  font-size: 13px;
}
.input-section {
  margin-top: 24px;
}
.input-section h3 {
  margin: 0 0 12px;
}
.result-error {
  margin-top: 12px;
  color: #f56c6c;
}
.result-output pre {
  background: #f5f7fa;
  padding: 12px;
  border-radius: 6px;
  font-size: 12px;
  overflow-x: auto;
  white-space: pre-wrap;
}
</style>
