<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 220px" @change="fetchStat">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="fetchStat">刷新</el-button>
          <el-button :icon="DataLine" :disabled="!projectId" @click="goBoard()">打开看板</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <div v-loading="loading" class="epic-grid">
      <el-empty v-if="!loading && !projectId" description="请先选择项目" />
      <el-empty v-else-if="!loading && !rows.length" description="暂无 Epic 分组数据（未创建 Epic 或项目无 Issue）" />
      <el-card
        v-for="row in rows"
        :key="row.epicId ?? 'none'"
        shadow="hover"
        class="page-card epic-card"
        :style="{ borderTop: `3px solid ${row.color || '#409eff'}` }"
      >
        <div class="epic-name">
          <span class="epic-dot" :style="{ background: row.color || '#409eff' }" />
          <span>{{ row.name }}</span>
          <el-tag v-if="row.epicId == null" size="small" type="info">未分组</el-tag>
        </div>
        <div class="epic-stat">
          <div class="stat-num">
            <span class="num done">{{ row.done }}</span>
            <span class="sep">/</span>
            <span class="num total">{{ row.total }}</span>
            <span class="rate" :class="{ full: row.doneRate >= 100 }">{{ row.doneRate }}%</span>
          </div>
          <el-progress
            :percentage="row.doneRate"
            :status="row.doneRate >= 100 ? 'success' : undefined"
            :stroke-width="10"
            :show-text="false"
          />
        </div>
        <div class="epic-actions">
          <el-link type="primary" :underline="false" @click="goBoard(row)">在看板中查看 {{ row.epicId == null ? '无 Epic' : '该 Epic' }} 的 Issue</el-link>
        </div>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { Refresh, DataLine } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import router from '@/router'
import { allProjects, epicStat } from '@/api/jira'

const route = useRoute()
const loading = ref(false)
const projects = ref([])
const rows = ref([])
const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)

const projectKey = computed(() => {
  const p = projects.value.find((x) => x.projectId === projectId.value)
  return p?.projectKey
})

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  })
}

function fetchStat() {
  rows.value = []
  if (!projectId.value) return
  loading.value = true
  epicStat(projectId.value)
    .then((res) => {
      rows.value = res || []
    })
    .finally(() => {
      loading.value = false
    })
}

/** 联动看板：带 epic 筛选跳转（“无 Epic”分组不带 epicId） */
function goBoard(row) {
  const query = { projectId: projectId.value }
  if (row && row.epicId != null) {
    query.epicId = row.epicId
  }
  router.push({ path: '/jira/board', query })
}

onMounted(() => {
  fetchProjects()
  if (projectId.value) {
    fetchStat()
  }
})
</script>

<style scoped>
.epic-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 12px;
}
.epic-card {
  cursor: default;
}
.epic-name {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  font-size: 14px;
  margin-bottom: 12px;
}
.epic-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  display: inline-block;
}
.epic-stat {
  margin-bottom: 10px;
}
.stat-num {
  display: flex;
  align-items: baseline;
  gap: 4px;
  margin-bottom: 6px;
}
.num {
  font-size: 22px;
  font-weight: 600;
}
.num.done {
  color: #67c23a;
}
.num.total {
  color: #303133;
}
.sep {
  color: #c0c4cc;
}
.rate {
  margin-left: auto;
  color: #409eff;
  font-weight: 600;
}
.rate.full {
  color: #67c23a;
}
.epic-actions {
  font-size: 13px;
}
</style>
