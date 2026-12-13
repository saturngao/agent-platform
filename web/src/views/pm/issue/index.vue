<template>
  <div class="pm-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>议题查询</span>
          <el-button type="primary" size="small" @click="openCreate">新建议题</el-button>
        </div>
      </template>

      <el-form :inline="true" size="small" class="filter-bar">
        <el-form-item label="项目">
          <el-select v-model="query.projectId" filterable placeholder="全部" clearable style="width: 200px">
            <el-option
              v-for="project in projects"
              :key="project.projectId"
              :label="`${project.projectKey} ${project.projectName}`"
              :value="project.projectId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="query.issueType" clearable placeholder="全部">
            <el-option v-for="type in issueTypes" :key="type" :label="type" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" clearable placeholder="全部">
            <el-option v-for="status in statuses" :key="status" :label="status" :value="status" />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="query.assigneeId" filterable clearable placeholder="全部" style="width: 140px">
            <el-option
              v-for="user in users"
              :key="user.userId"
              :label="userNicknames(user.userId)"
              :value="user.userId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="Sprint">
          <el-select v-model="query.sprintId" filterable clearable placeholder="全部" style="width: 160px">
            <el-option
              v-for="sprint in sprints"
              :key="sprint.sprintId"
              :label="sprint.sprintName"
              :value="sprint.sprintId"
            />
          </el-select>
        </el-form-item>
        <el-form-item><el-button type="primary" @click="load">查询</el-button></el-form-item>
      </el-form>

      <el-table :data="issues" v-loading="loading" size="small" border>
        <el-table-column prop="issueKey" label="编号" width="120" />
        <el-table-column prop="issueType" label="类型" width="100" />
        <el-table-column prop="summary" label="标题" />
        <el-table-column prop="status" label="状态" width="130" />
        <el-table-column prop="severity" label="严重级别" width="110" />
        <el-table-column label="负责人" width="110">
          <template #default="{ row }">{{ userNicknames(row.assigneeId) || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" title="新建议题" width="520px" @open="resetCreateForm">
      <el-form label-width="100px">
        <el-form-item label="项目" required>
          <el-select v-model="createForm.projectId" filterable placeholder="选择项目" style="width: 100%">
            <el-option
              v-for="project in projects"
              :key="project.projectId"
              :label="`${project.projectKey} ${project.projectName}`"
              :value="project.projectId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型" required>
          <el-select v-model="createForm.issueType">
            <el-option v-for="type in issueTypes" :key="type" :label="type" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" required><el-input v-model="createForm.summary" /></el-form-item>
        <el-form-item label="父议题">
          <el-select v-model="createForm.parentIssueId" filterable clearable placeholder="无" style="width: 100%">
            <el-option
              v-for="issue in parentCandidates"
              :key="issue.issueId"
              :label="`${issue.issueKey} ${issue.summary}`"
              :value="issue.issueId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="createForm.assigneeId" filterable clearable placeholder="未指派" style="width: 100%">
            <el-option
              v-for="user in users"
              :key="user.userId"
              :label="userNicknames(user.userId)"
              :value="user.userId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="严重级别">
          <el-select v-model="createForm.severity" clearable>
            <el-option label="CRITICAL" value="CRITICAL" />
            <el-option label="MAJOR" value="MAJOR" />
            <el-option label="MINOR" value="MINOR" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述"><el-input v-model="createForm.description" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">确定</el-button>
      </template>
    </el-dialog>

    <IssueDetailDrawer v-model:visible="detailVisible" :issue="currentIssue" :users="users" />
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { addIssue, listIssues, listProjects, listSprints } from '@/api/pm'
import { fetchAllUsers, buildUserNicknameResolver } from '@/views/pm/userOptions'
import IssueDetailDrawer from '@/views/pm/components/IssueDetailDrawer.vue'

const issueTypes = ['EPIC', 'STORY', 'TASK', 'BUG']
const statuses = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'DONE']
const loading = ref(false)
const issues = ref([])
const projects = ref([])
const users = ref([])
const sprints = ref([])
const query = reactive({
  projectId: Number(localStorage.getItem('pm:projectId')) || null,
  issueType: '',
  status: '',
  assigneeId: null,
  sprintId: null
})
const dialogVisible = ref(false)
const createForm = reactive({
  projectId: null,
  issueType: 'EPIC',
  summary: '',
  parentIssueId: null,
  assigneeId: null,
  severity: '',
  description: ''
})
const detailVisible = ref(false)
const currentIssue = ref(null)

// 父议题候选：同项目议题（排除自身场景不存在——创建时无自身）
const parentCandidates = computed(() =>
  issues.value.filter((issue) => issue.projectId === createForm.projectId)
)

function userNicknames(userId) {
  return buildUserNicknameResolver(users.value)(userId)
}

watch(() => query.projectId, (value) => {
  localStorage.setItem('pm:projectId', value ? String(value) : '')
  query.sprintId = null
  loadSprints(value)
})

async function loadProjects() {
  const list = await listProjects({})
  projects.value = Array.isArray(list) ? list : []
}

async function loadSprints(projectId) {
  if (!projectId) {
    sprints.value = []
    return
  }
  try {
    sprints.value = await listSprints(projectId)
  } catch {
    sprints.value = []
  }
}

async function load() {
  loading.value = true
  try {
    const params = {}
    Object.entries(query).forEach(([key, value]) => {
      if (value !== null && value !== '') params[key] = value
    })
    issues.value = await listIssues(params)
  } finally {
    loading.value = false
  }
}

function resetCreateForm() {
  Object.assign(createForm, {
    projectId: query.projectId || null,
    issueType: 'EPIC',
    summary: '',
    parentIssueId: null,
    assigneeId: null,
    severity: '',
    description: ''
  })
}

function openCreate() {
  resetCreateForm()
  dialogVisible.value = true
}

async function submit() {
  if (!createForm.projectId) {
    ElMessage.warning('请选择项目')
    return
  }
  if (!createForm.summary || !createForm.summary.trim()) {
    ElMessage.warning('请填写标题')
    return
  }
  const data = {}
  Object.entries(createForm).forEach(([key, value]) => {
    if (value !== null && value !== '') data[key] = value
  })
  await addIssue(data)
  dialogVisible.value = false
  await load()
  ElMessage.success('议题已创建')
}

function openDetail(row) {
  currentIssue.value = row
  detailVisible.value = true
}

onMounted(async () => {
  await Promise.all([loadProjects(), fetchAllUsers().then((list) => (users.value = list))])
  await loadSprints(query.projectId)
  await load()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
.filter-bar { margin-bottom: 8px; }
</style>
