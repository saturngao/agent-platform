<template>
  <div class="pm-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>Backlog</span>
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
          </div>
        </div>
      </template>

      <el-table :data="backlog" v-loading="loading" size="small" border>
        <el-table-column label="顺序" width="80">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="issueKey" label="编号" width="120" />
        <el-table-column prop="issueType" label="类型" width="100" />
        <el-table-column prop="summary" label="标题" />
        <el-table-column prop="status" label="状态" width="130" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row, $index }">
            <el-button link :disabled="$index === 0" @click="move($index, -1)">上移</el-button>
            <el-button link :disabled="$index === backlog.length - 1" @click="move($index, 1)">下移</el-button>
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <IssueDetailDrawer v-model:visible="detailVisible" :issue="currentIssue" :users="users" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { listIssues, listProjects, reorderBacklog } from '@/api/pm'
import { fetchAllUsers } from '@/views/pm/userOptions'
import IssueDetailDrawer from '@/views/pm/components/IssueDetailDrawer.vue'

const projectId = ref(Number(localStorage.getItem('pm:projectId')) || null)
const projects = ref([])
const users = ref([])
const loading = ref(false)
const issues = ref([])
const detailVisible = ref(false)
const currentIssue = ref(null)

const backlog = computed(() => issues.value.filter((issue) => issue.sprintId == null))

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
    ElMessage.warning('请先选择项目')
    return
  }
  loading.value = true
  try {
    issues.value = await listIssues({ projectId: projectId.value })
  } finally {
    loading.value = false
  }
}

async function move(index, delta) {
  const ordered = [...backlog.value]
  const target = index + delta
  if (target < 0 || target >= ordered.length) return
  const temp = ordered[index]
  ordered[index] = ordered[target]
  ordered[target] = temp
  await reorderBacklog({
    projectId: projectId.value,
    issueIds: ordered.map((issue) => issue.issueId)
  })
  await load()
}

function openDetail(row) {
  currentIssue.value = row
  detailVisible.value = true
}

onMounted(async () => {
  await Promise.all([loadProjects(), fetchAllUsers().then((list) => (users.value = list))])
  await load()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
</style>
