<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <div class="store-header">
        <div>
          <h2 class="store-title">应用广场</h2>
          <p class="store-sub">浏览与使用已发布的工作流与智能体应用</p>
        </div>
        <el-radio-group v-model="onlyFavorites" @change="fetchApps">
          <el-radio-button :value="false">全部应用</el-radio-button>
          <el-radio-button :value="true">我的收藏</el-radio-button>
        </el-radio-group>
      </div>

      <el-form :inline="true" class="search-form">
        <el-form-item label="分类">
          <el-select v-model="category" placeholder="全部分类" clearable style="width: 160px" @change="fetchApps">
            <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="搜索">
          <el-input v-model="keyword" placeholder="名称 / 描述" clearable style="width: 220px" @keyup.enter="fetchApps" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="fetchApps">搜索</el-button>
        </el-form-item>
      </el-form>

      <el-row :gutter="16" v-loading="loading">
        <el-col :span="6" v-for="app in apps" :key="app.bizType + '-' + app.bizId" style="margin-bottom: 16px">
          <el-card shadow="hover" class="app-card" @click="goDetail(app)">
            <div class="app-head">
              <div class="app-icon">{{ app.icon || (app.bizType === 'WORKFLOW' ? '⚙️' : '🤖') }}</div>
              <div class="app-meta">
                <div class="app-name">{{ app.name }}</div>
                <div class="app-author">{{ app.author || '匿名' }} · v{{ app.version }}</div>
              </div>
              <el-button
                :icon="app.favorited ? StarFilled : Star"
                circle
                :type="app.favorited ? 'warning' : ''"
                @click.stop="toggleFavorite(app)" />
            </div>
            <div class="app-desc">{{ app.description || '暂无描述' }}</div>
            <div class="app-foot">
              <el-tag size="small" :type="app.bizType === 'WORKFLOW' ? 'primary' : 'success'">
                {{ app.bizType === 'WORKFLOW' ? '工作流' : '智能体' }}
              </el-tag>
              <el-tag v-if="app.category" size="small" type="info">{{ app.category }}</el-tag>
              <span class="app-usage">{{ app.useCount || 0 }} 次使用</span>
            </div>
            <div class="app-actions">
              <el-button size="small" type="primary" @click.stop="useApp(app)">使用</el-button>
            </div>
          </el-card>
        </el-col>
      </el-row>
      <el-empty v-if="!loading && apps.length === 0" description="暂无应用" />
    </el-card>

    <!-- 工作流入参运行弹窗 -->
    <el-dialog v-model="runOpen" :title="`运行：${currentApp?.name || ''}`" width="640px" append-to-body destroy-on-close>
      <el-form v-if="formItems.length" label-width="120px">
        <el-form-item v-for="f in formItems" :key="f.field" :label="f.label" :required="f.required">
          <el-input v-if="f.type !== 'number'" v-model="runParams[f.field]" :placeholder="f.description || ('请输入' + f.label)" />
          <el-input-number v-else v-model="runParams[f.field]" style="width: 200px" />
        </el-form-item>
      </el-form>
      <el-empty v-else description="该工作流无入参，可直接运行" :image-size="60" />
      <template #footer>
        <el-button @click="runOpen = false">取消</el-button>
        <el-button type="primary" :loading="running" @click="handleRun">运行</el-button>
      </template>
    </el-dialog>

    <!-- 运行结果 -->
    <el-dialog v-model="resultOpen" title="执行结果" width="640px" append-to-body>
      <el-descriptions v-if="runResult" :column="2" border>
        <el-descriptions-item label="实例ID">{{ runResult.instanceId }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="runResult.status === 'SUCCESS' ? 'success' : 'danger'">{{ runResult.status }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="耗时">{{ runResult.costMs }}ms</el-descriptions-item>
        <el-descriptions-item label="版本">v{{ runResult.defVersion }}</el-descriptions-item>
      </el-descriptions>
      <div v-if="runResult?.errorMsg" class="result-error">{{ runResult.errorMsg }}</div>
      <div v-if="runResult?.output" class="result-output">
        <p>输出：</p>
        <pre>{{ typeof runResult.output === 'object' ? JSON.stringify(runResult.output, null, 2) : runResult.output }}</pre>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, Star, StarFilled } from '@element-plus/icons-vue'
import { listStoreApps, favoriteApp, runStoreWorkflow, useStoreAgent } from '@/api/publish'

defineOptions({ name: 'StoreIndex' })

const router = useRouter()
const loading = ref(false)
const apps = ref([])
const category = ref(null)
const keyword = ref('')
const onlyFavorites = ref(false)

const categories = computed(() => [...new Set(apps.value.map(a => a.category).filter(Boolean))])

async function fetchApps() {
  loading.value = true
  try {
    const res = await listStoreApps({
      category: category.value || undefined,
      keyword: keyword.value || undefined,
      myFavorites: onlyFavorites.value ? true : undefined
    })
    apps.value = res.data?.apps || []
  } finally {
    loading.value = false
  }
}

async function toggleFavorite(app) {
  await favoriteApp(app.bizType, app.bizId, !app.favorited)
  app.favorited = !app.favorited
  if (onlyFavorites.value && !app.favorited) {
    apps.value = apps.value.filter(a => a !== app)
  }
}

function goDetail(app) {
  router.push(`/store/detail/${app.bizType}/${app.bizId}`)
}

async function useApp(app) {
  if (app.bizType === 'AGENT') {
    // 智能体：记使用 + 跳对话页（Open agent chat from store）
    await useStoreAgent(app.bizId)
    router.push(`/agent/chat/${app.bizId}`)
  } else {
    // 工作流：弹入参表单运行（Run workflow from store）
    currentApp.value = app
    parseInputSchema(app.inputSchema)
    runParams.value = {}
    runOpen.value = true
  }
}

// ====================== 工作流运行 ======================
const runOpen = ref(false)
const running = ref(false)
const currentApp = ref(null)
const formItems = ref([])
const runParams = ref({})
const resultOpen = ref(false)
const runResult = ref(null)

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
          type: def.type || 'string',
          required: required.includes(field),
          description: def.description
        })
      }
    }
  } catch (e) {
    formItems.value = []
  }
}

async function handleRun() {
  const missing = formItems.value.filter(f => f.required && !runParams.value[f.field])
  if (missing.length) {
    ElMessage.warning(`请填写必填项：${missing.map(m => m.label).join('、')}`)
    return
  }
  running.value = true
  try {
    const res = await runStoreWorkflow(currentApp.value.bizId, runParams.value)
    runResult.value = res.data
    runOpen.value = false
    resultOpen.value = true
    fetchApps()
  } finally {
    running.value = false
  }
}

onMounted(() => fetchApps())
</script>

<style scoped>
.store-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 16px;
}
.store-title {
  margin: 0;
  font-size: 20px;
}
.store-sub {
  margin: 4px 0 0;
  color: #909399;
  font-size: 13px;
}
.app-card {
  cursor: pointer;
  height: 100%;
}
.app-card :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
  height: 100%;
}
.app-head {
  display: flex;
  align-items: center;
  gap: 12px;
}
.app-icon {
  width: 44px;
  height: 44px;
  border-radius: 8px;
  background: #f0f2f5;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 24px;
  flex-shrink: 0;
}
.app-meta {
  flex: 1;
  min-width: 0;
}
.app-name {
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.app-author {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}
.app-desc {
  margin: 12px 0;
  color: #606266;
  font-size: 13px;
  min-height: 40px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.app-foot {
  display: flex;
  align-items: center;
  gap: 8px;
}
.app-usage {
  margin-left: auto;
  font-size: 12px;
  color: #909399;
}
.app-actions {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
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
