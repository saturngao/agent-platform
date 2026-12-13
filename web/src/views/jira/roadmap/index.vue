<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 200px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="分组">
          <el-radio-group v-model="groupBy">
            <el-radio-button value="EPIC">按 Epic</el-radio-button>
            <el-radio-button value="VERSION">按版本</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="经办人泳道">
          <el-select v-model="assigneeId" placeholder="全部" clearable filterable style="width: 160px" @change="fetchRoadmap">
            <el-option v-for="m in members" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="fetchRoadmap">刷新</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="page-card" v-loading="loading">
      <el-empty v-if="!loading && !projectId" description="请先选择项目" />
      <el-empty v-else-if="!loading && !issues.length" description="暂无有计划日期的 Issue（无日期 Issue 不出现在时间线）" />
      <div v-else class="timeline">
        <!-- 日期横轴 -->
        <div class="tl-row tl-axis">
          <div class="tl-label"></div>
          <div class="tl-track">
            <div v-for="t in axisTicks" :key="t.label" class="tl-tick" :style="{ left: t.pos + '%' }">{{ t.label }}</div>
            <div v-if="todayPos >= 0 && todayPos <= 100" class="tl-today" :style="{ left: todayPos + '%' }" />
          </div>
        </div>

        <template v-for="group in groups" :key="group.key">
          <!-- 分组标题行 -->
          <div class="tl-row tl-group">
            <div class="tl-label">
              <span class="group-dot" :style="{ background: group.color }" />
              <span class="group-name">{{ group.name }}</span>
              <span class="group-meta">{{ group.meta }}</span>
            </div>
            <div class="tl-track">
              <!-- 版本分组：发布日期竖线 -->
              <div v-if="groupBy === 'VERSION' && group.releaseDate && group.releaseDatePos != null"
                class="tl-release-line" :style="{ left: group.releaseDatePos + '%' }" />
            </div>
          </div>
          <!-- Issue 条带行 -->
          <div v-for="issue in group.issues" :key="issue.issueId" class="tl-row">
            <div class="tl-label">
              <span class="issue-no" :class="{ overdue: issue.overdue }">{{ issue.issueNo }}</span>
              <span class="issue-assignee">{{ issue.assigneeName || '未指派' }}</span>
            </div>
            <div class="tl-track">
              <el-tooltip placement="top" :disabled="!issue.title">
                <template #content>
                  <div style="max-width: 320px">
                    <div style="font-weight: 600">{{ issue.issueNo }} {{ issue.title }}</div>
                    <div>类型：{{ issue.typeName || '-' }}｜状态：{{ issue.statusName || '-' }}</div>
                    <div>计划：{{ issue.startDate || '-' }} ~ {{ issue.dueDate || '-' }}</div>
                    <div v-if="issue.overdue" style="color: #f56c6c">已逾期（截止日期已过且未完成）</div>
                  </div>
                </template>
                <div class="tl-bar" :class="{ overdue: issue.overdue, done: issue.statusCategory === 'DONE' }"
                  :style="{ left: barOf(issue).left + '%', width: barOf(issue).width + '%' }">
                  <span class="tl-bar-text">{{ issue.issueNo }} {{ issue.title }}</span>
                </div>
              </el-tooltip>
            </div>
          </div>
        </template>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import dayjs from 'dayjs'
import { allProjects, projectMembers, versionRoadmap } from '@/api/jira'

const route = useRoute()
const loading = ref(false)
const projects = ref([])
const members = ref([])
const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)
const assigneeId = ref(undefined)
const groupBy = ref('EPIC')
const versions = ref([])
const epics = ref([])
const issues = ref([])
const today = ref(dayjs().format('YYYY-MM-DD'))

// ==================== 数据加载 ====================

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  })
}

function onProjectChange() {
  members.value = []
  if (projectId.value) {
    projectMembers(projectId.value)
      .then((res) => {
        members.value = res || []
      })
      .catch(() => { /* 忽略 */ })
  }
  fetchRoadmap()
}

function fetchRoadmap() {
  issues.value = []
  versions.value = []
  epics.value = []
  if (!projectId.value) return
  loading.value = true
  versionRoadmap(projectId.value, assigneeId.value || undefined)
    .then((res) => {
      versions.value = res?.versions || []
      epics.value = res?.epics || []
      issues.value = res?.issues || []
      today.value = res?.today || today.value
    })
    .finally(() => {
      loading.value = false
    })
}

// ==================== 时间线几何计算（日期条带） ====================

/** 数据日期范围（前后各留 3 天），无 Issue 时不渲染 */
const range = computed(() => {
  if (!issues.value.length) return null
  let min = null
  let max = null
  for (const it of issues.value) {
    for (const d of [it.startDate, it.dueDate]) {
      if (!d) continue
      if (!min || d < min) min = d
      if (!max || d > max) max = d
    }
  }
  if (!min) return null
  min = dayjs(min).subtract(3, 'day').format('YYYY-MM-DD')
  max = dayjs(max).add(3, 'day').format('YYYY-MM-DD')
  return { min, max, days: dayjs(max).diff(dayjs(min), 'day') + 1 }
})

function posOf(dateStr) {
  if (!range.value || !dateStr) return 0
  return (dayjs(dateStr).diff(dayjs(range.value.min), 'day') / range.value.days) * 100
}

const todayPos = computed(() => (range.value ? posOf(today.value) : -1))

const axisTicks = computed(() => {
  if (!range.value) return []
  const ticks = []
  const count = 5
  for (let i = 0; i <= count; i++) {
    const d = dayjs(range.value.min).add(
      Math.round((range.value.days - 1) * (i / count)), 'day'
    ).format('YYYY-MM-DD')
    ticks.push({ label: d, pos: posOf(d) })
  }
  return ticks
})

/** 条带位置：计划开始 → 截止（单端日期给最小宽度 1.2%） */
function barOf(issue) {
  if (!range.value) return { left: 0, width: 0 }
  const start = issue.startDate || issue.dueDate
  const end = issue.dueDate || issue.startDate
  const left = posOf(start)
  const right = posOf(dayjs(end).add(1, 'day').format('YYYY-MM-DD'))
  return { left, width: Math.max(right - left, 1.2) }
}

// ==================== 分组（Epic / 版本） ====================

const groups = computed(() => {
  if (!issues.value.length) return []
  if (groupBy.value === 'VERSION') {
    const map = new Map()
    for (const v of versions.value) {
      map.set(v.versionId, {
        key: 'v' + v.versionId,
        name: v.name,
        color: '#409eff',
        meta: v.releaseDate ? `发布日期 ${v.releaseDate}` : (v.status === 'RELEASED' ? '已发布' : '未发布'),
        releaseDate: v.releaseDate,
        releaseDatePos: v.releaseDate ? posOf(v.releaseDate) : null,
        issues: []
      })
    }
    const none = { key: 'none', name: '无版本', color: '#909399', meta: '', issues: [] }
    for (const it of issues.value) {
      const firstId = (it.fixVersionIds || '').split(',').map((s) => s.trim()).filter(Boolean)[0]
      const g = firstId ? map.get(Number(firstId)) : null
      ;(g || none).issues.push(it)
    }
    const list = [...map.values()].filter((g) => g.issues.length)
    // 版本按发布日期升序排（无日期的排最后），"无版本"垫底
    list.sort((a, b) => {
      if (a.releaseDate && b.releaseDate) return a.releaseDate < b.releaseDate ? -1 : 1
      if (a.releaseDate) return -1
      if (b.releaseDate) return 1
      return 0
    })
    if (none.issues.length) list.push(none)
    return list
  }
  // Epic 分组（默认）
  const map = new Map()
  for (const e of epics.value) {
    map.set(e.epicId, {
      key: 'e' + e.epicId,
      name: e.name,
      color: e.color || '#409eff',
      meta: `${e.done ? '已完成' : '进行中'}`,
      issues: []
    })
  }
  const none = { key: 'none', name: '无 Epic', color: '#909399', meta: '', issues: [] }
  for (const it of issues.value) {
    const g = it.epicId ? map.get(it.epicId) : null
    ;(g || none).issues.push(it)
  }
  const list = [...map.values()].filter((g) => g.issues.length)
  if (none.issues.length) list.push(none)
  return list
})

onMounted(() => {
  fetchProjects()
  if (projectId.value) {
    onProjectChange()
  }
})
</script>

<style scoped>
.timeline {
  overflow-x: auto;
}
.tl-row {
  display: flex;
  align-items: stretch;
  min-width: 720px;
  height: 34px;
  border-bottom: 1px solid #f0f2f5;
}
.tl-axis {
  height: 26px;
  border-bottom: 1px solid #dcdfe6;
}
.tl-label {
  flex: 0 0 210px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 0 8px;
  font-size: 13px;
  overflow: hidden;
  white-space: nowrap;
  border-right: 1px solid #f0f2f5;
}
.tl-track {
  position: relative;
  flex: 1 1 auto;
}
.tl-tick {
  position: absolute;
  top: 2px;
  transform: translateX(-50%);
  font-size: 12px;
  color: #909399;
}
.tl-tick::after {
  content: '';
  position: absolute;
  top: 16px;
  left: 50%;
  height: 2000px;
  border-left: 1px dashed #f0f2f5;
  pointer-events: none;
}
.tl-today {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 0;
  border-left: 2px solid #f56c6c;
  pointer-events: none;
}
.tl-group {
  background: #fafafa;
  height: 30px;
}
.tl-group .tl-track {
  border-bottom: none;
}
.group-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: 0 0 auto;
}
.group-name {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
}
.group-meta {
  font-size: 12px;
  color: #909399;
  flex: 0 0 auto;
}
.issue-no {
  color: #409eff;
  font-size: 12px;
  flex: 0 0 auto;
}
.issue-no.overdue {
  color: #f56c6c;
  font-weight: 600;
}
.issue-assignee {
  color: #909399;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tl-bar {
  position: absolute;
  top: 6px;
  height: 22px;
  line-height: 22px;
  border-radius: 4px;
  background: #409eff;
  color: #fff;
  font-size: 12px;
  padding: 0 8px;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  cursor: default;
  min-width: 4px;
}
.tl-bar.done {
  background: #67c23a;
}
.tl-bar.overdue {
  background: #f56c6c;
}
.tl-bar-text {
  pointer-events: none;
}
.tl-release-line {
  position: absolute;
  top: -4px;
  bottom: 0;
  border-left: 1px solid #409eff;
}
</style>
