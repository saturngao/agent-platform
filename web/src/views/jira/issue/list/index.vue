<template>
  <div class="page-container">
    <el-row :gutter="12" style="margin-bottom: 16px">
      <el-col :span="4" v-for="c in statCards" :key="c.label">
        <el-card shadow="never" class="page-card" style="text-align: center">
          <div style="font-size: 13px; color: #909399">{{ c.label }}</div>
          <div style="font-size: 24px; font-weight: 600; margin-top: 6px" :style="{ color: c.color }">{{ c.value }}</div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" class="page-card">
      <el-form :inline="true" :model="queryParams" class="search-form" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="queryParams.projectId" placeholder="全部" clearable filterable style="width: 220px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="queryParams.title" placeholder="请输入" clearable style="width: 170px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="queryParams.issueTypeId" placeholder="全部" clearable style="width: 120px">
            <el-option v-for="t in options.types" :key="t.typeId" :label="t.name" :value="t.typeId" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.statusId" placeholder="全部" clearable style="width: 120px">
            <el-option v-for="s in options.statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="queryParams.priority" placeholder="全部" clearable style="width: 110px">
            <el-option v-for="p in priorityOptions" :key="p.value" :label="p.label" :value="p.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="筛选器">
          <el-select v-model="selectedFilterId" placeholder="选择已保存筛选器" clearable filterable style="width: 220px" @change="onFilterChange">
            <el-option v-for="f in filters" :key="f.filterId" :label="filterLabel(f)" :value="f.filterId" />
          </el-select>
          <el-button v-if="selectedFilterId && canRemoveFilter" link type="danger" :icon="Delete" style="margin-left: 8px" @click="handleDeleteFilter">删除</el-button>
        </el-form-item>
        <el-form-item label="JQL">
          <el-input
            v-model="queryParams.jql"
            placeholder="如 project = NRM AND status in (待办, 进行中) ORDER BY priority DESC"
            clearable
            style="width: 360px"
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleQuery">搜索</el-button>
          <el-button :icon="Refresh" @click="resetQuery">重置</el-button>
          <el-button v-if="canSaveFilter" :icon="CollectionTag" :disabled="!queryParams.jql" @click="openSaveDialog">保存当前查询</el-button>
        </el-form-item>
      </el-form>

      <div class="table-toolbar">
        <el-button v-if="canAddIssue" type="primary" :icon="Plus" :disabled="!queryParams.projectId" @click="handleAdd">新建 Issue</el-button>
        <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
        <el-button
          v-if="canEditIssue"
          type="warning"
          :disabled="!selectedIssues.length"
          @click="openBulkTransition"
        >批量转迁（{{ selectedIssues.length }}）</el-button>
        <el-button v-if="canExportIssue" :icon="Download" :loading="exporting" @click="handleExport">导出 CSV</el-button>
        <el-input
          v-model="quickKeyword"
          placeholder="快速搜索：编号 / 标题 / 标签，如 NRM-12"
          clearable
          style="width: 300px; margin-left: 8px"
          @keyup.enter="handleQuickSearch"
          @clear="handleQuickClear"
        >
          <template #append>
            <el-button :icon="Search" @click="handleQuickSearch" />
          </template>
        </el-input>
      </div>

      <el-table v-loading="loading" :data="rows" border @selection-change="onSelectionChange">
        <el-table-column v-if="canEditIssue" type="selection" width="42" align="center" />
        <el-table-column label="编号" width="110" align="center">
          <template #default="{ row }">
            <el-link type="primary" @click="openDetail(row)">{{ row.issueNo }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <span style="cursor: pointer" @click="openDetail(row)">{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="typeTagType(row.typeName)">{{ row.typeName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="categoryType(row.statusCategory)">{{ row.statusName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="priorityType(row.priority)">{{ priorityLabel(row.priority) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="经办人" prop="assigneeName" width="110" />
        <el-table-column label="标签" prop="labelNames" width="130" show-overflow-tooltip />
        <el-table-column label="截止日期" width="120" align="center">
          <template #default="{ row }">
            <span :style="{ color: dueColor(row) }">{{ row.dueDate || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right" align="center">
          <template #default="{ row }">
            <el-button v-if="canEditIssue" link type="success" :icon="Position" @click="openTransition(row)">转迁</el-button>
            <el-button v-if="canEditIssue" link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button v-if="canRemoveIssue" link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无 Issue</div>
        </template>
      </el-table>

      <div class="pagination-container">
        <el-pagination
          v-model:current-page="queryParams.pageNum"
          v-model:page-size="queryParams.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next"
          @size-change="fetchList"
          @current-change="fetchList"
        />
      </div>
    </el-card>

    <el-dialog v-model="open" :title="title" width="720px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="所属项目">
          <el-select v-model="form.projectId" disabled style="width: 100%">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="类型" prop="issueTypeId">
              <el-select v-model="form.issueTypeId" style="width: 100%">
                <el-option v-for="t in options.types" :key="t.typeId" :label="t.name" :value="t.typeId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="优先级">
              <el-select v-model="form.priority" style="width: 100%">
                <el-option v-for="p in priorityOptions" :key="p.value" :label="p.label" :value="p.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="标题" prop="title">
              <div class="title-row">
                <el-input v-model="form.title" placeholder="一句话描述，如 登录页 500 报错" />
                <el-button v-if="canRunAi" :loading="aiSuggesting" @click="handleAiSuggest">AI 建议</el-button>
                <el-button v-if="canRunAi" :loading="dupChecking" @click="handleDuplicate">查重</el-button>
              </div>
              <!-- AI 建议结果：仅供参考，不自动写入表单，用户点「采纳」才生效 -->
              <el-alert v-if="aiSuggestResult" type="info" :closable="true" class="ai-result-box"
                @close="aiSuggestResult = null">
                <template #title>
                  AI 建议：
                  <el-tag size="small" type="warning">{{ aiSuggestResult.typeName }}</el-tag>
                  <el-tag size="small" type="danger" style="margin-left: 4px">{{ aiSuggestResult.priorityLabel }}</el-tag>
                  <span class="ai-reason">{{ aiSuggestResult.reason }}</span>
                  <el-button link type="primary" size="small" style="margin-left: 8px"
                    :disabled="!aiSuggestResult.typeId" @click="adoptType">采纳类型</el-button>
                  <el-button link type="primary" size="small" @click="adoptPriority">采纳优先级</el-button>
                </template>
              </el-alert>
              <!-- 疑似重复提示：列出既有编号与相似度分数，不阻塞保存 -->
              <el-alert v-if="dupResult" type="warning" :closable="true" class="ai-result-box"
                @close="dupResult = null">
                <template #title>
                  <span v-if="!dupResult.length">未发现同项目内的疑似重复 Issue，可放心保存</span>
                  <span v-else>发现 {{ dupResult.length }} 个疑似重复（可继续保存，或到详情页关联「重复」）</span>
                </template>
                <div v-for="d in dupResult" :key="d.issueId" class="dup-item">
                  <el-tag size="small" type="danger">{{ d.issueNo }}</el-tag>
                  <span>{{ d.title }}</span>
                  <span class="dup-score">相似度 {{ (d.score * 100).toFixed(0) }}%</span>
                  <span class="dup-reason">{{ d.reason }}</span>
                </div>
              </el-alert>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="经办人">
              <el-select v-model="form.assigneeId" placeholder="未指派" clearable filterable style="width: 100%">
                <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="Epic">
              <el-select v-model="form.epicId" placeholder="无" clearable style="width: 100%">
                <el-option v-for="e in options.epics" :key="e.epicId" :label="e.name" :value="e.epicId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="组件">
              <el-select v-model="form.componentId" placeholder="无" clearable style="width: 100%">
                <el-option v-for="c in options.components" :key="c.componentId" :label="c.name" :value="c.componentId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="标签">
              <el-select v-model="form.labelIdList" placeholder="可多选" multiple clearable style="width: 100%">
                <el-option v-for="l in options.labels" :key="l.labelId" :label="l.name" :value="l.labelId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="修复版本">
              <el-select v-model="form.fixVersionIdList" placeholder="可多选（归档版本不可选）" multiple clearable style="width: 100%">
                <el-option v-for="v in options.versions" :key="v.versionId" :label="v.name" :value="v.versionId" :disabled="v.status !== 'UNRELEASED'" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="影响版本">
              <el-select v-model="form.affectedVersionIdList" placeholder="可多选" multiple clearable style="width: 100%">
                <el-option v-for="v in options.versions" :key="v.versionId" :label="v.name" :value="v.versionId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="开始日期">
              <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="截止日期">
              <el-date-picker v-model="form.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="预估工时">
              <el-input-number v-model="form.estimateHours" :min="0" :step="0.5" :precision="1" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="描述">
              <el-input v-model="form.description" type="textarea" :rows="4" placeholder="Markdown 格式：现象、复现步骤、验收标准" />
            </el-form-item>
          </el-col>
          <CustomFieldItems :fields="customFields" :values="form.customValues" :members="memberOptions" />
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="open = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 单个转迁（按当前状态查可用转迁、补填必填字段后提交） -->
    <TransitionDialog v-model="transitionOpen" :issue="transitionIssue" @done="onTransitionDone" />

    <!-- 批量转迁 -->
    <el-dialog v-model="bulkOpen" title="批量转迁" width="480px" append-to-body destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="按转迁规则逐个校验（角色/条件/必填），任一失败整体回滚；成功后每人仅一条聚合通知。"
        style="margin-bottom: 12px"
      />
      <el-form label-width="90px">
        <el-form-item label="选中">
          <span>{{ selectedIssues.length }} 个 Issue</span>
        </el-form-item>
        <el-form-item label="目标状态">
          <el-select v-model="bulkToStatusId" placeholder="选择目标状态" style="width: 100%">
            <el-option v-for="s in options.statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bulkOpen = false">取 消</el-button>
        <el-button type="primary" :loading="bulkSubmitting" :disabled="!bulkToStatusId" @click="submitBulk">批量转迁</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="saveOpen" title="保存当前查询" width="520px" append-to-body destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="JQL">
          <el-input :model-value="queryParams.jql" type="textarea" :rows="2" disabled />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="saveForm.name" placeholder="如 我的待办" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="共享">
          <el-switch v-model="saveForm.shared" active-text="共享（全部可见）" inactive-text="个人（仅自己）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="saveOpen = false">取 消</el-button>
        <el-button type="primary" :loading="saveSubmitting" @click="submitSaveFilter">保 存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Plus, Edit, Delete, CollectionTag, Position, Download } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { useRoute } from 'vue-router'
import {
  listIssues, addIssue, editIssue, delIssue, issueStat, issueOptions, getIssue, fieldForm,
  searchIssues, quickSearchIssues, listFilters, addFilter, delFilter, bulkTransition, exportIssues,
  aiSuggest, aiDuplicate
} from '@/api/jira'
import { allProjects, projectMembers } from '@/api/jira'
import CustomFieldItems from '@/views/jira/issue/components/CustomFieldItems.vue'
import TransitionDialog from '@/views/jira/issue/components/TransitionDialog.vue'
import router from '@/router'
import { useUserStore } from '@/stores/modules/user'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const submitting = ref(false)
const rows = ref([])
const total = ref(0)
const stat = ref({})
const projects = ref([])
const options = reactive({ types: [], statuses: [], labels: [], epics: [], components: [], versions: [] })
const memberOptions = ref([])
const open = ref(false)
const title = ref('')
const formRef = ref()

const priorityOptions = [
  { label: '最高', value: 'HIGHEST' },
  { label: '高', value: 'HIGH' },
  { label: '中', value: 'MEDIUM' },
  { label: '低', value: 'LOW' },
  { label: '最低', value: 'LOWEST' }
]

const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  projectId: route.query.projectId ? Number(route.query.projectId) : undefined,
  title: '',
  issueTypeId: undefined,
  statusId: undefined,
  priority: '',
  jql: ''
})

// ==================== JQL 搜索 / 筛选器 / 快速搜索 ====================

const quickKeyword = ref('')
const filters = ref([])
const selectedFilterId = ref(undefined)
const saveOpen = ref(false)
const saveSubmitting = ref(false)
const saveForm = reactive({ name: '', shared: false })

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddIssue = computed(() => hasPerm('jira:issue:add'))
const canSaveFilter = computed(() => hasPerm('jira:filter:add'))
const canRemoveFilter = computed(() => hasPerm('jira:filter:remove'))
const canEditIssue = computed(() => hasPerm('jira:issue:edit'))
const canRemoveIssue = computed(() => hasPerm('jira:issue:remove'))
const canExportIssue = computed(() => hasPerm('jira:issue:export'))
const canRunAi = computed(() => hasPerm('jira:ai:run'))

/* ------------------------- AI 建议 / 查重（任务组 11） ------------------------- */

const aiSuggesting = ref(false)
const aiSuggestResult = ref(null)
const dupChecking = ref(false)
const dupResult = ref(null)

/** AI 建议：返回类型+优先级+理由，仅展示，用户点「采纳」才写入表单 */
function handleAiSuggest() {
  if (!form.value.title || !form.value.title.trim()) {
    ElMessage.warning('请先填写标题')
    return
  }
  aiSuggesting.value = true
  aiSuggestResult.value = null
  aiSuggest({ projectId: form.value.projectId, title: form.value.title, description: form.value.description })
    .then((res) => {
      aiSuggestResult.value = res
    })
    .finally(() => {
      aiSuggesting.value = false
    })
}

function adoptType() {
  if (aiSuggestResult.value?.typeId) {
    form.value.issueTypeId = aiSuggestResult.value.typeId
    ElMessage.success('已采纳建议类型（可在保存前继续调整）')
  }
}

function adoptPriority() {
  if (aiSuggestResult.value?.priorityValue) {
    form.value.priority = aiSuggestResult.value.priorityValue
    ElMessage.success('已采纳建议优先级（可在保存前继续调整）')
  }
}

/** 查重：同项目疑似重复（编号+相似度+理由），不阻塞保存 */
function handleDuplicate() {
  if (!form.value.title || !form.value.title.trim()) {
    ElMessage.warning('请先填写标题')
    return
  }
  dupChecking.value = true
  dupResult.value = null
  aiDuplicate({
    projectId: form.value.projectId,
    title: form.value.title,
    description: form.value.description,
    excludeIssueId: form.value.issueId
  })
    .then((res) => {
      dupResult.value = res || []
    })
    .finally(() => {
      dupChecking.value = false
    })
}

/* ------------------------------- 导出 CSV ------------------------------- */

const exporting = ref(false)

/** 导出与当前查询一致：筛选参数与 JQL 一并提交（后端与列表同一查询链路） */
function handleExport() {
  exporting.value = true
  const params = {}
  Object.keys(queryParams).forEach((k) => {
    if (k === 'pageNum' || k === 'pageSize') return
    if (queryParams[k] !== undefined && queryParams[k] !== '') params[k] = queryParams[k]
  })
  exportIssues(params)
    .then((res) => {
      const blob = res?.data instanceof Blob ? res.data : new Blob([res])
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `jira-issues-${dayjs().format('YYYYMMDD-HHmmss')}.csv`
      a.click()
      URL.revokeObjectURL(url)
      ElMessage.success('导出成功（UTF-8 with BOM，Excel 可直接打开）')
    })
    .finally(() => {
      exporting.value = false
    })
}

/* ------------------------------ 转迁 / 批量转迁 ------------------------------ */

const transitionOpen = ref(false)
const transitionIssue = ref(null)
const selectedIssues = ref([])
const bulkOpen = ref(false)
const bulkSubmitting = ref(false)
const bulkToStatusId = ref(undefined)

function openTransition(row) {
  transitionIssue.value = row
  transitionOpen.value = true
}

function onTransitionDone() {
  fetchList()
  fetchStat()
}

function onSelectionChange(rows) {
  selectedIssues.value = rows || []
}

function openBulkTransition() {
  if (!selectedIssues.value.length) {
    ElMessage.warning('请先勾选要转迁的 Issue')
    return
  }
  bulkToStatusId.value = undefined
  bulkOpen.value = true
}

function submitBulk() {
  if (!bulkToStatusId.value || !selectedIssues.value.length) return
  bulkSubmitting.value = true
  bulkTransition(selectedIssues.value.map((r) => r.issueId), bulkToStatusId.value)
    .then((res) => {
      ElMessage.success(`批量转迁成功：${res ?? selectedIssues.value.length} 个 Issue`)
      bulkOpen.value = false
      fetchList()
      fetchStat()
    })
    .finally(() => { bulkSubmitting.value = false })
}

function filterLabel(f) {
  return f.shared ? `${f.name}（共享）` : f.name
}

function fetchFilters() {
  listFilters()
    .then((res) => {
      filters.value = res || []
    })
    .catch(() => { /* 列表页无筛选器也可用 */ })
}

function onFilterChange(filterId) {
  if (!filterId) return
  const filter = filters.value.find((f) => f.filterId === filterId)
  if (filter?.jql) {
    queryParams.jql = filter.jql
    quickKeyword.value = ''
    handleQuery()
  }
}

function openSaveDialog() {
  if (!queryParams.jql) {
    ElMessage.warning('请先输入 JQL 查询条件')
    return
  }
  saveForm.name = ''
  saveForm.shared = false
  saveOpen.value = true
}

function submitSaveFilter() {
  if (!saveForm.name.trim()) {
    ElMessage.warning('筛选器名称不能为空')
    return
  }
  saveSubmitting.value = true
  addFilter({ name: saveForm.name.trim(), jql: queryParams.jql.trim(), shared: saveForm.shared ? 1 : 0 })
    .then((res) => {
      ElMessage.success('保存成功')
      saveOpen.value = false
      fetchFilters()
      selectedFilterId.value = res?.filterId
    })
    .finally(() => {
      saveSubmitting.value = false
    })
}

function handleDeleteFilter() {
  const filter = filters.value.find((f) => f.filterId === selectedFilterId.value)
  if (!filter) return
  ElMessageBox.confirm(`确认删除筛选器「${filter.name}」？`, '警告', { type: 'warning' }).then(() => {
    delFilter(filter.filterId).then(() => {
      ElMessage.success('删除成功')
      selectedFilterId.value = undefined
      fetchFilters()
    })
  })
}

function handleQuickSearch() {
  const kw = (quickKeyword.value || '').trim()
  if (!kw) {
    ElMessage.warning('请输入快速搜索关键字')
    return
  }
  queryParams.pageNum = 1
  fetchList()
}

function handleQuickClear() {
  quickKeyword.value = ''
  fetchList()
}

const defaultForm = () => ({
  issueId: undefined,
  projectId: queryParams.projectId,
  issueTypeId: undefined,
  title: '',
  description: '',
  assigneeId: undefined,
  priority: 'MEDIUM',
  epicId: undefined,
  componentId: undefined,
  labelIdList: [],
  fixVersionIdList: [],
  affectedVersionIdList: [],
  startDate: null,
  dueDate: null,
  estimateHours: undefined,
  customValues: {}
})
const form = ref(defaultForm())
const rules = {
  title: [{ required: true, message: '标题不能为空', trigger: 'blur' }],
  issueTypeId: [{ required: true, message: '请选择类型', trigger: 'change' }]
}

// 自定义字段：表单字段定义 + 编辑回显值（fieldId -> 原始值）
const customFields = ref([])
const editExistingValues = ref([])

const statCards = computed(() => [
  { label: '全部', value: stat.value.total ?? 0, color: '#409eff' },
  { label: '待办', value: stat.value.TODO ?? 0, color: '#909399' },
  { label: '进行中', value: stat.value.DOING ?? 0, color: '#409eff' },
  { label: '完成', value: stat.value.DONE ?? 0, color: '#67c23a' }
])

function priorityLabel(p) {
  return priorityOptions.find((o) => o.value === p)?.label || p || '中'
}
function priorityType(p) {
  return { HIGHEST: 'danger', HIGH: 'warning', MEDIUM: 'primary', LOW: 'info', LOWEST: 'info' }[p] || 'primary'
}
function typeTagType(name) {
  return { 缺陷: 'danger', 任务: 'info', 故事: 'primary', 史诗: 'warning' }[name] || 'info'
}
function categoryType(c) {
  return { TODO: 'info', DOING: 'primary', DONE: 'success' }[c] || 'info'
}
function dueColor(row) {
  if (!row.dueDate || row.statusCategory === 'DONE') return '#606266'
  const today = dayjs().format('YYYY-MM-DD')
  if (row.dueDate < today) return '#f56c6c'
  if (dayjs(row.dueDate).diff(dayjs(today), 'day') <= 2) return '#e6a23c'
  return '#606266'
}

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  })
}
function onProjectChange(projectId) {
  fetchOptions(projectId)
  fetchStat()
}
function fetchOptions(projectId) {
  options.types = []
  options.statuses = []
  options.labels = []
  options.epics = []
  options.components = []
  options.versions = []
  memberOptions.value = []
  if (!projectId) return
  issueOptions(projectId)
    .then((res) => {
      options.types = res?.types || []
      options.statuses = res?.statuses || []
      options.labels = res?.labels || []
      options.epics = res?.epics || []
      options.components = res?.components || []
      options.versions = res?.versions || []
    })
    .catch(() => { /* 无权访问时静默，列表查询仍可用 */ })
  projectMembers(projectId)
    .then((res) => {
      memberOptions.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}
function fetchList() {
  loading.value = true
  const kw = (quickKeyword.value || '').trim()
  const jql = (queryParams.jql || '').trim()
  let api
  if (kw) {
    // 快速搜索优先：编号精确 > 标题 > 标签相关度
    api = quickSearchIssues({ pageNum: queryParams.pageNum, pageSize: queryParams.pageSize, keyword: kw })
  } else if (jql) {
    api = searchIssues({ pageNum: queryParams.pageNum, pageSize: queryParams.pageSize, jql })
  } else {
    api = listIssues(queryParams)
  }
  api
    .then((res) => {
      rows.value = res.rows || []
      total.value = res.total || 0
    })
    .finally(() => {
      loading.value = false
    })
}
function fetchStat() {
  const params = queryParams.projectId ? { projectId: queryParams.projectId } : {}
  issueStat(params).then((res) => {
    stat.value = res || {}
  })
}
function handleQuery() {
  queryParams.pageNum = 1
  quickKeyword.value = ''
  fetchList()
}
function resetQuery() {
  queryParams.title = ''
  queryParams.issueTypeId = undefined
  queryParams.statusId = undefined
  queryParams.priority = ''
  queryParams.jql = ''
  quickKeyword.value = ''
  selectedFilterId.value = undefined
  handleQuery()
}
function openDetail(row) {
  router.push(`/jira/issue/detail/${row.issueId}`)
}
function handleAdd() {
  if (!queryParams.projectId) {
    ElMessage.warning('请先在搜索区选择项目')
    return
  }
  customFields.value = []
  editExistingValues.value = []
  form.value = defaultForm()
  aiSuggestResult.value = null
  dupResult.value = null
  title.value = '新建 Issue'
  open.value = true
}
function handleEdit(row) {
  customFields.value = []
  editExistingValues.value = []
  aiSuggestResult.value = null
  dupResult.value = null
  form.value = {
    ...defaultForm(),
    issueId: row.issueId,
    projectId: row.projectId,
    issueTypeId: row.issueTypeId,
    title: row.title,
    description: row.description,
    assigneeId: row.assigneeId,
    priority: row.priority,
    epicId: row.epicId,
    componentId: row.componentId,
    labelIdList: (row.labelIds || '').split(',').map((s) => s.trim()).filter(Boolean).map(Number),
    fixVersionIdList: (row.fixVersionIds || '').split(',').map((s) => s.trim()).filter(Boolean).map(Number),
    affectedVersionIdList: (row.affectedVersionIds || '').split(',').map((s) => s.trim()).filter(Boolean).map(Number),
    startDate: row.startDate,
    dueDate: row.dueDate,
    estimateHours: row.estimateHours,
    customValues: {}
  }
  title.value = `修改 ${row.issueNo}`
  open.value = true
  // 自定义字段回显值从详情接口取
  getIssue(row.issueId)
    .then((res) => {
      editExistingValues.value = res?.fieldValues || []
      loadCustomFields(row.projectId, row.issueTypeId, editExistingValues.value)
    })
    .catch(() => { /* 回显失败时基础表单仍可用 */ })
}

/** 加载表单自定义字段并初始化值（创建用默认值；编辑用已有值） */
function loadCustomFields(projectId, issueTypeId, existing) {
  customFields.value = []
  if (!projectId || !issueTypeId) {
    form.value.customValues = {}
    return
  }
  fieldForm(projectId, issueTypeId)
    .then((res) => {
      const fields = res || []
      customFields.value = fields
      const values = {}
      for (const f of fields) {
        const existingItem = existing?.find((v) => v.fieldId === f.fieldId)
        // 编辑回显取已有值（无则空）；创建取默认值
        const raw = existingItem ? existingItem.value : existing ? '' : f.defaultValue || ''
        if (f.fieldType === 'MULTI_SELECT') {
          values[f.fieldId] = (raw || '').split(',').map((s) => s.trim()).filter(Boolean)
        } else if (f.fieldType === 'NUMBER') {
          const n = raw === '' || raw == null ? undefined : Number(raw)
          values[f.fieldId] = Number.isNaN(n) ? raw : n
        } else {
          values[f.fieldId] = raw || ''
        }
      }
      form.value.customValues = values
    })
    .catch(() => {
      customFields.value = []
      form.value.customValues = {}
    })
}

/** 类型切换后按新类型重新渲染自定义字段（未保存的值重置） */
watch(
  () => form.value.issueTypeId,
  (typeId) => {
    if (!typeId || !form.value.projectId) return
    loadCustomFields(form.value.projectId, typeId, form.value.issueId ? editExistingValues.value : null)
  }
)

/** 序列化自定义字段值（多选数组转逗号分隔，统一字符串） */
function serializeFieldValues() {
  return customFields.value.map((f) => {
    const v = form.value.customValues?.[f.fieldId]
    let value = ''
    if (f.fieldType === 'MULTI_SELECT') {
      value = Array.isArray(v) ? v.join(',') : ''
    } else {
      value = v == null ? '' : String(v)
    }
    return { fieldId: f.fieldId, value }
  })
}
function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = {
      ...form.value,
      labelIds: (form.value.labelIdList || []).join(','),
      fixVersionIds: (form.value.fixVersionIdList || []).join(','),
      affectedVersionIds: (form.value.affectedVersionIdList || []).join(','),
      fieldValues: serializeFieldValues()
    }
    delete data.labelIdList
    delete data.fixVersionIdList
    delete data.affectedVersionIdList
    delete data.customValues
    const api = data.issueId ? editIssue(data) : addIssue(data)
    api
      .then(() => {
        ElMessage.success('操作成功')
        open.value = false
        fetchList()
        fetchStat()
      })
      .finally(() => {
        submitting.value = false
      })
  })
}
function handleDelete(row) {
  ElMessageBox.confirm(`确认删除「${row.issueNo} ${row.title}」？其子任务将一并删除。`, '警告', { type: 'warning' }).then(() => {
    delIssue(row.issueId).then(() => {
      ElMessage.success('删除成功')
      fetchList()
      fetchStat()
    })
  })
}

onMounted(() => {
  fetchProjects()
  fetchFilters()
  if (queryParams.projectId) {
    fetchOptions(queryParams.projectId)
  }
  fetchList()
  fetchStat()
})
</script>

<style scoped>
.title-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.ai-result-box {
  width: 100%;
  margin-top: 8px;
}
.ai-reason {
  margin-left: 8px;
  color: #606266;
}
.dup-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 0;
  font-size: 13px;
}
.dup-score {
  color: #e6a23c;
  font-size: 12px;
}
.dup-reason {
  color: #909399;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
