<template>
  <div class="pm-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>Sprint 迭代</span>
          <div>
            <el-select
              v-model="projectId"
              filterable
              placeholder="选择项目"
              size="small"
              style="width: 220px"
            >
              <el-option
                v-for="project in projects"
                :key="project.projectId"
                :label="`${project.projectKey} ${project.projectName}`"
                :value="project.projectId"
              />
            </el-select>
            <el-button size="small" @click="load">刷新</el-button>
            <el-button type="primary" size="small" @click="sprintDialog = true">新建 Sprint</el-button>
          </div>
        </div>
      </template>

      <el-table :data="sprints" v-loading="loading" size="small" border>
        <el-table-column prop="sprintId" label="ID" width="80" />
        <el-table-column prop="sprintName" label="名称" />
        <el-table-column prop="startDate" label="开始" width="130" />
        <el-table-column prop="endDate" label="结束" width="130" />
        <el-table-column prop="status" label="状态" width="120" />
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="row.status !== 'PLANNED'" @click="start(row)">启动</el-button>
            <el-button link type="warning" :disabled="row.status !== 'ACTIVE'" @click="complete(row)">完成</el-button>
            <el-button link @click="openAddIssue(row)">加入议题</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="sprintDialog" title="新建 Sprint" width="460px">
      <el-form label-width="90px">
        <el-form-item label="名称"><el-input v-model="sprintForm.sprintName" /></el-form-item>
        <el-form-item label="开始日期"><el-date-picker v-model="sprintForm.startDate" type="date" value-format="YYYY-MM-DD" /></el-form-item>
        <el-form-item label="结束日期"><el-date-picker v-model="sprintForm.endDate" type="date" value-format="YYYY-MM-DD" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sprintDialog = false">取消</el-button>
        <el-button type="primary" @click="submitSprint">确定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="issueDialog" title="加入议题" width="460px">
      <el-select v-model="selectedIssueId" filterable placeholder="选择 Backlog 议题" style="width: 100%">
        <el-option
          v-for="issue in backlog"
          :key="issue.issueId"
          :label="`${issue.issueKey} ${issue.summary}`"
          :value="issue.issueId"
        />
      </el-select>
      <template #footer>
        <el-button @click="issueDialog = false">取消</el-button>
        <el-button type="primary" @click="submitIssue">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  addIssueToSprint,
  addSprint,
  completeSprint,
  listIssues,
  listProjects,
  listSprints,
  startSprint
} from '@/api/pm'
import { validateSprintForm } from '@/views/pm/sprint/sprintForm'

const projectId = ref(Number(localStorage.getItem('pm:projectId')) || null)
const projects = ref([])
const loading = ref(false)
const sprints = ref([])
const backlog = ref([])
const sprintDialog = ref(false)
const issueDialog = ref(false)
const selectedIssueId = ref(null)
const currentSprintId = ref(null)
const sprintForm = reactive({ sprintName: '', startDate: '', endDate: '' })

watch(projectId, (value) => localStorage.setItem('pm:projectId', value ? String(value) : ''))

async function loadProjects() {
  try {
    const list = await listProjects({})
    projects.value = Array.isArray(list) ? list : []
    if (!projects.value.length) {
      return
    }
    const exists = projects.value.some((project) => project.projectId === projectId.value)
    if (!exists) {
      // 无值或已不在列表中：自动选中第一个项目（watch 负责写入 localStorage）
      projectId.value = projects.value[0].projectId
    }
  } catch (error) {
    ElMessage.error('加载项目列表失败')
  }
}

async function load() {
  if (!projectId.value) {
    ElMessage.warning('请先填写项目ID')
    return
  }
  loading.value = true
  try {
    sprints.value = await listSprints(projectId.value)
    const issues = await listIssues({ projectId: projectId.value })
    backlog.value = issues.filter((issue) => issue.sprintId == null)
  } finally {
    loading.value = false
  }
}

async function submitSprint() {
  const result = validateSprintForm({
    projectId: projectId.value,
    sprintName: sprintForm.sprintName
  })
  if (!result.ok) {
    ElMessage.warning(result.message)
    return
  }
  await addSprint({ ...sprintForm, projectId: projectId.value })
  sprintDialog.value = false
  await load()
  ElMessage.success('Sprint 已创建')
}

async function start(row) {
  await startSprint(row.sprintId)
  await load()
}

async function complete(row) {
  await completeSprint(row.sprintId)
  await load()
  ElMessage.success('Sprint 已完成，未完成议题已回到 Backlog')
}

function openAddIssue(row) {
  currentSprintId.value = row.sprintId
  selectedIssueId.value = null
  issueDialog.value = true
}

async function submitIssue() {
  if (!selectedIssueId.value) {
    ElMessage.warning('请选择议题')
    return
  }
  await addIssueToSprint(currentSprintId.value, selectedIssueId.value)
  issueDialog.value = false
  await load()
}

onMounted(async () => {
  await loadProjects()
  await load()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
</style>
