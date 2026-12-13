<template>
  <div class="pm-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>项目看板</span>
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

      <el-row :gutter="12">
        <el-col v-for="column in BOARD_COLUMNS" :key="column.key" :span="6">
          <div class="board-column">
            <div class="board-column-title">{{ column.label }}（{{ grouped[column.key].length }}）</div>
            <div
              v-for="issue in grouped[column.key]"
              :key="issue.issueId"
              class="board-card"
            >
              <div class="board-key">{{ issue.issueKey }}</div>
              <div class="board-summary">{{ issue.summary }}</div>
              <div class="board-footer">
                <el-select
                  :model-value="issue.status"
                  size="small"
                  @change="handleMove(issue, $event)"
                >
                  <el-option v-for="col in BOARD_COLUMNS" :key="col.key" :label="col.label" :value="col.key" />
                </el-select>
                <el-button link type="primary" size="small" @click="openDetail(issue)">详情</el-button>
              </div>
            </div>
            <el-empty v-if="!grouped[column.key].length" description="暂无议题" :image-size="50" />
          </div>
        </el-col>
      </el-row>
    </el-card>

    <IssueDetailDrawer v-model:visible="detailVisible" :issue="currentIssue" />
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { listIssues, listProjects, moveIssueStatus } from '@/api/pm'
import { BOARD_COLUMNS, moveIssue } from '@/views/pm/board/boardState'
import IssueDetailDrawer from '@/views/pm/components/IssueDetailDrawer.vue'

const projectId = ref(Number(localStorage.getItem('pm:projectId')) || null)
const projects = ref([])
const issues = ref([])
const detailVisible = ref(false)
const currentIssue = ref(null)

const grouped = computed(() => {
  const result = Object.fromEntries(BOARD_COLUMNS.map((column) => [column.key, []]))
  issues.value.forEach((issue) => {
    if (result[issue.status]) result[issue.status].push(issue)
  })
  return result
})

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
  issues.value = await listIssues({ projectId: projectId.value })
}

async function handleMove(issue, status) {
  if (issue.status === status) return
  await moveIssueStatus(issue.issueId, status)
  issues.value = moveIssue(issues.value, issue.issueId, status)
  ElMessage.success('状态已更新')
}

function openDetail(issue) {
  currentIssue.value = issue
  detailVisible.value = true
}

onMounted(async () => {
  await loadProjects()
  await load()
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.board-column { min-height: 360px; padding: 8px; background: #f5f7fa; border-radius: 4px; }
.board-column-title { font-weight: 600; margin-bottom: 8px; }
.board-card { background: #fff; border: 1px solid #e4e7ed; border-radius: 4px; padding: 10px; margin-bottom: 8px; }
.board-key { color: #409eff; font-size: 12px; }
.board-summary { margin: 6px 0; line-height: 1.5; }
.board-footer { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
</style>
