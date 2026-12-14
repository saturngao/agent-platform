<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="query.projectId" placeholder="全部项目" filterable clearable style="width: 200px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="Sprint">
          <el-select v-model="query.sprintId" placeholder="全部 Sprint" clearable filterable style="width: 180px" @change="fetchReport">
            <el-option v-for="s in sprints" :key="s.sprintId" :label="s.name" :value="s.sprintId" />
          </el-select>
        </el-form-item>
        <el-form-item label="经办人">
          <el-select v-model="query.assigneeId" placeholder="全部人员" clearable filterable style="width: 160px" @change="fetchReport">
            <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期">
          <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD"
            start-placeholder="开始" end-placeholder="结束" style="width: 240px" @change="fetchReport" />
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="fetchReport">刷新</el-button>
          <el-button v-if="canEdit" type="primary" :icon="Plus" @click="openAdd">登记工时</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 汇总：总工时 / 登记数 / 同步开关 -->
    <el-row :gutter="12" style="margin-bottom: 12px">
      <el-col :span="6">
        <el-card shadow="never" class="page-card stat-card">
          <div class="stat-label">本期总工时</div>
          <div class="stat-value">{{ totalHours }} h</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="never" class="page-card stat-card">
          <div class="stat-label">登记条数</div>
          <div class="stat-value">{{ report.count ?? 0 }}</div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card shadow="never" class="page-card stat-card">
          <div class="stat-label">同步工作日志（jira.worklog.sync，关闭期间产生的登记不回补）</div>
          <div class="stat-value">
            <el-switch v-if="canEdit" :model-value="syncEnabled" @change="toggleSync" />
            <el-tag v-else size="small" :type="syncEnabled ? 'success' : 'info'">{{ syncEnabled ? '已开启' : '已关闭' }}</el-tag>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-bottom: 12px">
      <!-- 按经办人汇总（人员维度按归属 Issue 聚合） -->
      <el-col :span="12">
        <el-card shadow="never" class="page-card" header="按经办人汇总">
          <el-table :data="report.byUser || []" size="small" max-height="220">
            <el-table-column label="经办人" prop="assigneeName" min-width="120" />
            <el-table-column label="工时(h)" prop="hours" width="100" align="right" />
          </el-table>
        </el-card>
      </el-col>
      <!-- 按天分布 -->
      <el-col :span="12">
        <el-card shadow="never" class="page-card" header="按天分布">
          <el-table :data="report.byDay || []" size="small" max-height="220">
            <el-table-column label="日期" prop="workDate" min-width="120" />
            <el-table-column label="工时(h)" prop="hours" width="100" align="right" />
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" class="page-card">
      <el-table v-loading="loading" :data="report.rows || []" row-key="worklogId">
        <el-table-column label="日期" prop="workDate" width="110" align="center" />
        <el-table-column label="Issue" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ row.issueNo }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.issueTitle }}</template>
        </el-table-column>
        <el-table-column label="项目" prop="projectName" width="120" show-overflow-tooltip />
        <el-table-column label="Sprint" prop="sprintName" width="110" show-overflow-tooltip />
        <el-table-column label="经办人" prop="assigneeName" width="90" />
        <el-table-column label="登记人" prop="authorName" width="90" />
        <el-table-column label="耗时(h)" prop="hoursSpent" width="90" align="right" />
        <el-table-column label="登记后剩余(h)" width="120" align="right">
          <template #default="{ row }">{{ row.remainingAfter != null ? row.remainingAfter : '-' }}</template>
        </el-table-column>
        <el-table-column label="说明" prop="note" min-width="180" show-overflow-tooltip />
        <el-table-column label="已同步" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.syncFlag ? 'success' : 'info'">{{ row.syncFlag ? '是' : '否' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center">
          <template #default="{ row }">
            <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canRemove" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !(report.rows || []).length" description="暂无工时登记（请选择筛选条件）" />
    </el-card>

    <!-- 登记 / 编辑工时 -->
    <el-dialog v-model="dialog.open" :title="dialog.editing ? '编辑工时登记' : '登记工时'" width="520px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item v-if="!dialog.editing" label="Issue" prop="issueId">
          <el-select v-model="form.issueId" filterable remote :remote-method="searchIssues" :loading="issueSearching"
            placeholder="输入 Issue 编号/标题搜索" style="width: 100%">
            <el-option v-for="it in issueOptions" :key="it.issueId" :label="`${it.issueNo} · ${it.title}`" :value="it.issueId" />
          </el-select>
        </el-form-item>
        <el-form-item v-else label="Issue">
          <el-tag size="small">{{ dialog.issueNo }}</el-tag>
        </el-form-item>
        <el-form-item label="工作日期" prop="workDate">
          <el-date-picker v-model="form.workDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="耗时(小时)" prop="hoursSpent">
          <el-input-number v-model="form.hoursSpent" :min="0.1" :max="99999.9" :step="0.5" :precision="1" style="width: 100%" />
        </el-form-item>
        <el-form-item label="工作说明" prop="note">
          <el-input v-model="form.note" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="做了什么" />
        </el-form-item>
        <el-form-item label="剩余工时(h)">
          <el-input-number v-model="form.remainingAfter" :min="0" :max="99999.9" :step="0.5" :precision="1"
            placeholder="留空=自动扣减本次耗时" style="width: 100%" />
          <div class="form-tip">留空则自动从 Issue 剩余工时中扣减本次耗时（下限 0）</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="dialog.submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/modules/user'
import {
  allProjects, listSprints, listIssues, projectMembers,
  worklogReport, addWorklog, editWorklog, delWorklog,
  worklogSyncStatus, setWorklogSync
} from '@/api/jira'

const userStore = useUserStore()
const loading = ref(false)
const projects = ref([])
const sprints = ref([])
const memberOptions = ref([])
const query = reactive({ projectId: undefined, sprintId: undefined, assigneeId: undefined })
const dateRange = ref(null)
const report = ref({})
const syncEnabled = ref(false)

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canEdit = computed(() => hasPerm('jira:worklog:edit'))
const canRemove = computed(() => hasPerm('jira:worklog:remove'))
const totalHours = computed(() => {
  const v = report.value.totalHours
  return v == null ? '0' : String(v)
})

// ==================== 列表与筛选 ====================

async function fetchReport() {
  loading.value = true
  try {
    const params = { ...query }
    if (dateRange.value && dateRange.value.length === 2) {
      params.beginDate = dateRange.value[0]
      params.endDate = dateRange.value[1]
    }
    report.value = await worklogReport(params) || {}
  } finally {
    loading.value = false
  }
}

async function onProjectChange() {
  query.sprintId = undefined
  query.assigneeId = undefined
  sprints.value = []
  memberOptions.value = []
  if (query.projectId) {
    sprints.value = await listSprints(query.projectId) || []
    memberOptions.value = await projectMembers(query.projectId) || []
  }
  fetchReport()
}

async function toggleSync(enabled) {
  await setWorklogSync(enabled)
  syncEnabled.value = enabled
  ElMessage.success(enabled ? '已开启：新登记将同步生成工作日志' : '已关闭：关闭期间产生的登记不会回补')
  fetchReport()
}

// ==================== 登记 / 编辑 ====================

const dialog = reactive({ open: false, editing: false, submitting: false, issueNo: '' })
const formRef = ref()
const form = reactive({ issueId: undefined, worklogId: undefined, workDate: '', hoursSpent: 1, note: '', remainingAfter: undefined })
const issueSearching = ref(false)
const issueOptions = ref([])

const rules = {
  issueId: [{ required: true, message: '请选择 Issue', trigger: 'change' }],
  workDate: [{ required: true, message: '请选择工作日期', trigger: 'change' }],
  hoursSpent: [{ required: true, message: '请填写耗时', trigger: 'change' }],
  note: [{ required: true, message: '请填写工作说明', trigger: 'blur' }]
}

function openAdd() {
  dialog.editing = false
  dialog.issueNo = ''
  Object.assign(form, { issueId: undefined, worklogId: undefined, workDate: today(), hoursSpent: 1, note: '', remainingAfter: undefined })
  issueOptions.value = []
  dialog.open = true
}

function openEdit(row) {
  dialog.editing = true
  dialog.issueNo = row.issueNo
  Object.assign(form, {
    issueId: row.issueId, worklogId: row.worklogId, workDate: row.workDate,
    hoursSpent: Number(row.hoursSpent), note: row.note, remainingAfter: undefined
  })
  dialog.open = true
}

async function searchIssues(keyword) {
  if (!keyword || !keyword.trim()) { issueOptions.value = []; return }
  issueSearching.value = true
  try {
    const params = { pageNum: 1, pageSize: 20, title: keyword.trim() }
    if (query.projectId) params.projectId = query.projectId
    const res = await listIssues(params)
    issueOptions.value = res?.rows || []
  } finally {
    issueSearching.value = false
  }
}

async function submitForm() {
  await formRef.value.validate()
  dialog.submitting = true
  try {
    const data = {
      workDate: form.workDate,
      hoursSpent: form.hoursSpent,
      note: form.note,
      remainingAfter: form.remainingAfter != null ? form.remainingAfter : undefined
    }
    if (dialog.editing) {
      data.worklogId = form.worklogId
      await editWorklog(data)
      ElMessage.success('修改成功（重算剩余工时差额）')
    } else {
      data.issueId = form.issueId
      await addWorklog(data)
      ElMessage.success('登记成功')
    }
    dialog.open = false
    fetchReport()
  } finally {
    dialog.submitting = false
  }
}

async function handleDelete(row) {
  await ElMessageBox.confirm(`删除「${row.issueNo}」在 ${row.workDate} 的 ${row.hoursSpent}h 登记？已同步的工作日志不受影响。`, '删除确认', { type: 'warning' })
  await delWorklog(row.worklogId)
  ElMessage.success('删除成功（不再计入汇总）')
  fetchReport()
}

function today() {
  return new Date().toISOString().slice(0, 10)
}

// ==================== 初始化 ====================

onMounted(async () => {
  projects.value = await allProjects() || []
  const status = await worklogSyncStatus()
  syncEnabled.value = !!status?.enabled
  fetchReport()
})
</script>

<style scoped>
.stat-card .stat-label {
  color: #909399;
  font-size: 12px;
  margin-bottom: 6px;
}
.stat-card .stat-value {
  font-size: 20px;
  font-weight: 600;
}
.form-tip {
  color: #909399;
  font-size: 12px;
  line-height: 1.4;
  margin-top: 4px;
}
</style>
