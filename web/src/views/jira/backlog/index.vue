<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 220px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="loadAll">刷新</el-button>
          <el-button v-if="canEditSprint" type="primary" :icon="Plus" :disabled="!projectId" @click="openCreateSprint">新建 Sprint</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <div v-loading="loading">
      <!-- Sprint 列表（倒序：新的在前） -->
      <el-card v-for="s in sprints" :key="s.sprintId" shadow="never" class="page-card sprint-card" style="margin-bottom: 12px">
        <template #header>
          <div class="sprint-header">
            <div>
              <span style="font-weight: 600">{{ s.name }}</span>
              <el-tag size="small" :type="sprintTagType(s.status)" style="margin-left: 8px">{{ sprintStatusLabel(s.status) }}</el-tag>
              <span v-if="s.startDate || s.endDate" class="sprint-dates">{{ s.startDate || '?' }} ~ {{ s.endDate || '?' }}</span>
              <span class="sprint-count">{{ s.issueCount || 0 }} 个 Issue，未完成 {{ s.openCount || 0 }}</span>
              <span v-if="s.goal" class="sprint-goal">目标：{{ s.goal }}</span>
            </div>
            <div>
              <el-button v-if="canEditSprint && s.status === 'PLANNED'" link type="primary" @click="openEditSprint(s)">编辑</el-button>
              <el-button v-if="canEditSprint && s.status === 'PLANNED'" link type="success" @click="handleStart(s)">启动</el-button>
              <el-button v-if="canEditSprint && s.status !== 'CLOSED'" link type="warning" @click="openCloseSprint(s)">关闭</el-button>
              <el-button v-if="canEditSprint && s.status === 'PLANNED'" link type="danger" @click="handleDeleteSprint(s)">删除</el-button>
              <!-- 已关闭 Sprint：生成/查看 AI 总结（spec Sprint 摘要） -->
              <el-button v-if="canRunAi && s.status === 'CLOSED'" link type="primary"
                @click="openSprintSummary(s)">{{ s.summaryMd ? '查看总结' : '生成总结' }}</el-button>
            </div>
          </div>
        </template>
        <div
          class="issue-list"
          :class="{ 'drop-target': dropZone === 'sprint-' + s.sprintId }"
          @dragover.prevent="dropZone = 'sprint-' + s.sprintId"
          @dragleave="dropZone === 'sprint-' + s.sprintId && (dropZone = null)"
          @drop.prevent="onSprintDrop($event, s)"
        >
          <div
            v-for="issue in sprintIssues[s.sprintId] || []"
            :key="issue.issueId"
            class="issue-row"
            :class="{ dragging: draggingId === issue.issueId }"
            draggable="true"
            @dragstart="onIssueDragStart($event, issue, 'sprint')"
            @dragend="onDragEnd"
            @dragover.prevent
            @drop.stop.prevent="onIssueDrop($event, 'sprint', s.sprintId, issue)"
            @click="openDetail(issue)"
          >
            <el-link type="primary" :underline="false">{{ issue.issueNo }}</el-link>
            <span class="issue-title">{{ issue.title }}</span>
            <el-tag size="small" :type="typeTagType(issue.typeName)">{{ issue.typeName }}</el-tag>
            <el-tag size="small" :type="categoryType(issue.statusCategory)">{{ issue.statusName }}</el-tag>
            <span class="issue-assignee">{{ issue.assigneeName || '未分配' }}</span>
            <el-button
              v-if="s.status !== 'CLOSED'"
              link
              type="danger"
              size="small"
              style="margin-left: auto"
              @click.stop="handlePlan(issue, s, 'REMOVE')"
            >移出</el-button>
          </div>
          <div v-if="!(sprintIssues[s.sprintId] || []).length" class="empty-tip">拖 Backlog 卡片到这里移入 Sprint</div>
        </div>
      </el-card>

      <!-- Backlog -->
      <el-card shadow="never" class="page-card" :class="{ 'drop-target': dropZone === 'backlog' }">
        <template #header>
          <div class="sprint-header">
            <span style="font-weight: 600">Backlog</span>
            <span class="sprint-count">{{ backlog.length }} 个 Issue（拖拽调整顺序，顺序自动保存）</span>
          </div>
        </template>
        <div
          class="issue-list"
          @dragover.prevent="dropZone = 'backlog'"
          @dragleave="dropZone === 'backlog' && (dropZone = null)"
          @drop.prevent="onBacklogAreaDrop"
        >
          <div
            v-for="issue in backlog"
            :key="issue.issueId"
            class="issue-row"
            :class="{ dragging: draggingId === issue.issueId }"
            draggable="true"
            @dragstart="onIssueDragStart($event, issue, 'backlog')"
            @dragend="onDragEnd"
            @dragover.prevent
            @drop.stop.prevent="onIssueDrop($event, 'backlog', null, issue)"
            @click="openDetail(issue)"
          >
            <el-link type="primary" :underline="false">{{ issue.issueNo }}</el-link>
            <span class="issue-title">{{ issue.title }}</span>
            <el-tag size="small" :type="typeTagType(issue.typeName)">{{ issue.typeName }}</el-tag>
            <el-tag size="small" :type="categoryType(issue.statusCategory)">{{ issue.statusName }}</el-tag>
            <span class="issue-assignee">{{ issue.assigneeName || '未分配' }}</span>
          </div>
          <div v-if="!backlog.length" class="empty-tip">Backlog 暂无 Issue</div>
        </div>
      </el-card>
    </div>

    <!-- 新建 / 编辑 Sprint -->
    <el-dialog v-model="sprintDialog.open" :title="sprintDialog.form.sprintId ? '编辑 Sprint' : '新建 Sprint'" width="520px" append-to-body destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="名称">
          <el-input v-model="sprintDialog.form.name" maxlength="100" placeholder="如 迭代一" />
        </el-form-item>
        <el-form-item label="目标">
          <el-input v-model="sprintDialog.form.goal" type="textarea" :rows="2" maxlength="1000" placeholder="本迭代要达成什么" />
        </el-form-item>
        <el-form-item label="开始日期">
          <el-date-picker v-model="sprintDialog.form.startDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="结束日期">
          <el-date-picker v-model="sprintDialog.form.endDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sprintDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="sprintDialog.submitting" @click="submitSprint">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 关闭 Sprint：处理未完成 Issue -->
    <el-dialog v-model="closeDialog.open" title="关闭 Sprint" width="480px" append-to-body destroy-on-close>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        :title="`该 Sprint 有 ${closeDialog.sprint?.openCount || 0} 个未完成 Issue，关闭时需处理其去向`"
        style="margin-bottom: 12px"
      />
      <el-form label-width="110px">
        <el-form-item label="未完成 Issue">
          <el-radio-group v-model="closeDialog.moveTo">
            <el-radio value="BACKLOG">移回 Backlog</el-radio>
            <el-radio v-if="closeDialog.targetSprintId != null" :value="String(closeDialog.targetSprintId)">移入指定 Sprint</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="closeDialog.moveTo !== 'BACKLOG'" label="目标 Sprint">
          <el-select v-model="closeDialog.targetSprintId" style="width: 100%">
            <el-option v-for="t in openSprintTargets(closeDialog.sprint)" :key="t.sprintId" :label="t.name" :value="t.sprintId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="closeDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="closeDialog.submitting" @click="submitClose">关 闭</el-button>
      </template>
    </el-dialog>

    <!-- Sprint AI 总结：markdown-it html:false 渲染（禁执行脚本），可重新生成 -->
    <el-dialog v-model="summaryDialog.open" :title="`Sprint 总结 · ${summaryDialog.sprint?.name || ''}`" width="720px" append-to-body destroy-on-close>
      <div v-if="summaryDialog.loading" v-loading="summaryDialog.loading" style="min-height: 160px" />
      <div v-else-if="summaryDialog.markdown" class="md-content" v-html="renderedSummary"></div>
      <div v-else class="empty-tip">尚未生成总结</div>
      <template #footer>
        <el-button @click="summaryDialog.open = false">关 闭</el-button>
        <el-button v-if="canRunAi" type="primary" :loading="summaryDialog.loading"
          @click="generateSummary(summaryDialog.sprint)">{{ summaryDialog.markdown ? '重新生成' : '生成总结' }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import MarkdownIt from 'markdown-it'
import router from '@/router'
import { useUserStore } from '@/stores/modules/user'
import {
  allProjects, listSprints, addSprint, editSprint, delSprint, startSprint, closeSprint,
  planSprint, listBacklog, backlogRank, listIssues, aiSprintSummary
} from '@/api/jira'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const projects = ref([])
const sprints = ref([])
const backlog = ref([])
const sprintIssues = reactive({})

const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)
const draggingId = ref(null)
const dragFrom = ref(null)
const dropZone = ref(null)

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canEditSprint = computed(() => hasPerm('jira:sprint:edit'))
const canRunAi = computed(() => hasPerm('jira:ai:run'))

/** AI 总结渲染：html 关闭，含 <script> 的模型输出不会执行（11.5 安全边界） */
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

/* ------------------------- Sprint AI 总结（任务组 11.4） ------------------------- */

const summaryDialog = reactive({ open: false, loading: false, sprint: null, markdown: '' })
const renderedSummary = computed(() =>
  summaryDialog.markdown ? md.render(summaryDialog.markdown) : '')

function openSprintSummary(s) {
  summaryDialog.sprint = s
  summaryDialog.markdown = s.summaryMd || ''
  summaryDialog.open = true
}

/** 生成/重新生成：后端聚合本期完成/遗留/转迁/工时并保存到 summary_md */
function generateSummary(s) {
  if (!s) return
  summaryDialog.loading = true
  aiSprintSummary(s.sprintId)
    .then((res) => {
      summaryDialog.markdown = res?.summaryMd || ''
      // 刷新列表（按钮文案在「生成总结/查看总结」间切换）
      ElMessage.success('Sprint 总结已生成')
      fetchSprints()
    })
    .finally(() => {
      summaryDialog.loading = false
    })
}

function sprintStatusLabel(status) {
  return { PLANNED: '未启动', ACTIVE: '进行中', CLOSED: '已关闭' }[status] || status
}
function sprintTagType(status) {
  return { PLANNED: 'info', ACTIVE: 'success', CLOSED: 'danger' }[status] || 'info'
}
function typeTagType(name) {
  return { 缺陷: 'danger', 任务: 'info', 故事: 'primary', 史诗: 'warning' }[name] || 'info'
}
function categoryType(c) {
  return { TODO: 'info', DOING: 'primary', DONE: 'success' }[c] || 'info'
}

// ==================== 数据加载 ====================

function loadAll() {
  if (!projectId.value) {
    sprints.value = []
    backlog.value = []
    return
  }
  loading.value = true
  Promise.all([fetchSprints(), fetchBacklog(), fetchSprintIssues()])
    .finally(() => {
      loading.value = false
    })
}

function fetchSprints() {
  return listSprints(projectId.value)
    .then((res) => {
      sprints.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function fetchBacklog() {
  return listBacklog(projectId.value)
    .then((res) => {
      backlog.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function fetchSprintIssues() {
  for (const k of Object.keys(sprintIssues)) {
    delete sprintIssues[k]
  }
  const tasks = (sprints.value || []).map((s) =>
    listIssues({ projectId: projectId.value, sprintId: s.sprintId, pageNum: 0, pageSize: 0 })
      .then((res) => {
        sprintIssues[s.sprintId] = res?.rows || []
      })
      .catch(() => {
        sprintIssues[s.sprintId] = []
      })
  )
  return Promise.all(tasks)
}

function onProjectChange() {
  loadAll()
}

function openDetail(issue) {
  router.push(`/jira/issue/detail/${issue.issueId}`)
}

// ==================== 拖拽：Backlog 排序 + Sprint 规划 ====================

function onIssueDragStart(event, issue, from) {
  draggingId.value = issue.issueId
  dragFrom.value = from
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('text/plain', String(issue.issueId))
}

function onDragEnd() {
  draggingId.value = null
  dragFrom.value = null
  dropZone.value = null
}

/** 拖到某行上：上半区插前、下半区插后 */
function onIssueDrop(event, zone, sprintId, targetIssue) {
  event.stopPropagation()
  const issueId = draggingId.value
  if (!issueId || issueId === targetIssue.issueId) return

  if (zone === 'backlog') {
    // Backlog 内排序：落点相邻卡
    const list = backlog.value
    const idx = list.findIndex((i) => i.issueId === targetIssue.issueId)
    const before = event.clientY < event.currentTarget.getBoundingClientRect().top + event.currentTarget.offsetHeight / 2
    const prev = before ? (idx > 0 ? list[idx - 1] : null) : targetIssue
    const next = before ? targetIssue : idx < list.length - 1 ? list[idx + 1] : null
    if (dragFrom.value === 'backlog') {
      // 列内排序持久化
      backlogRank(issueId, prev?.issueId ?? null, next?.issueId ?? null)
        .catch(() => { /* 失败提示已由拦截器弹出 */ })
        .finally(fetchBacklog)
    } else {
      // 从 Sprint 拖回 Backlog = 移出
      handlePlanById(issueId, 'REMOVE')
    }
    return
  }

  // 拖到 Sprint 内某行
  const s = sprints.value.find((x) => x.sprintId === sprintId)
  if (s && s.status !== 'CLOSED') {
    handlePlanById(issueId, 'ADD', s)
  }
}

/** 拖到 Sprint 空白区：移入 */
function onSprintDrop(event, sprint) {
  const issueId = draggingId.value
  if (!issueId || sprint.status === 'CLOSED') return
  handlePlanById(issueId, 'ADD', sprint)
}

/** 拖到 Backlog 空白区：从 Sprint 移出（追加到尾部） */
function onBacklogAreaDrop() {
  const issueId = draggingId.value
  if (!issueId || dragFrom.value !== 'sprint') return
  handlePlanById(issueId, 'REMOVE')
}

function handlePlan(issue, sprint, action) {
  handlePlanById(issue.issueId, action, sprint)
}

function handlePlanById(issueId, action, sprint) {
  // 目标 Sprint：ADD 时指定；REMOVE 时从所在 Sprint 移出（后端校验权限与状态）
  const targetSprint = action === 'ADD' ? sprint : findSprintOfIssue(issueId)
  if (!targetSprint) {
    ElMessage.warning(action === 'ADD' ? '请拖入有效的 Sprint' : '该 Issue 不在任何 Sprint 中')
    return
  }
  planSprint(targetSprint.sprintId, [issueId], action)
    .catch(() => { /* 失败提示已由拦截器弹出（如进行中移出需权限） */ })
    .finally(loadAll)
}

function findSprintOfIssue(issueId) {
  for (const s of sprints.value) {
    if ((sprintIssues[s.sprintId] || []).some((i) => i.issueId === issueId)) {
      return s
    }
  }
  return null
}

// ==================== Sprint 生命周期 ====================

const sprintDialog = reactive({ open: false, submitting: false, form: {} })

function openCreateSprint() {
  sprintDialog.form = { sprintId: null, name: '', goal: '', startDate: null, endDate: null }
  sprintDialog.open = true
}

function openEditSprint(s) {
  sprintDialog.form = {
    sprintId: s.sprintId,
    name: s.name,
    goal: s.goal,
    startDate: s.startDate,
    endDate: s.endDate
  }
  sprintDialog.open = true
}

function submitSprint() {
  if (!sprintDialog.form.name.trim()) {
    ElMessage.warning('Sprint 名称不能为空')
    return
  }
  if (sprintDialog.form.startDate && sprintDialog.form.endDate
    && sprintDialog.form.endDate < sprintDialog.form.startDate) {
    ElMessage.warning('结束日期不能早于开始日期')
    return
  }
  sprintDialog.submitting = true
  const api = sprintDialog.form.sprintId ? editSprint(sprintDialog.form) : addSprint({ projectId: projectId.value, ...sprintDialog.form })
  api
    .then(() => {
      ElMessage.success('保存成功')
      sprintDialog.open = false
      loadAll()
    })
    .finally(() => {
      sprintDialog.submitting = false
    })
}

function handleStart(s) {
  ElMessageBox.confirm(`确认启动 Sprint「${s.name}」？启动后项目内同时只能有一个进行中的 Sprint。`, '提示', { type: 'info' }).then(() => {
    startSprint(s.sprintId).then(() => {
      ElMessage.success('Sprint 已启动')
      loadAll()
    })
  })
}

function handleDeleteSprint(s) {
  ElMessageBox.confirm(`确认删除 Sprint「${s.name}」？其 Issue 将移回 Backlog。`, '警告', { type: 'warning' }).then(() => {
    delSprint(s.sprintId).then(() => {
      ElMessage.success('删除成功')
      loadAll()
    })
  })
}

const closeDialog = reactive({ open: false, submitting: false, sprint: null, moveTo: 'BACKLOG', targetSprintId: null })

function openSprintTargets(closingSprint) {
  return sprints.value.filter((s) => s.sprintId !== closingSprint?.sprintId && s.status !== 'CLOSED')
}

function openCloseSprint(s) {
  closeDialog.sprint = s
  closeDialog.moveTo = 'BACKLOG'
  const targets = openSprintTargets(s)
  closeDialog.targetSprintId = targets.length ? targets[0].sprintId : null
  closeDialog.open = true
}

function submitClose() {
  const moveTo = closeDialog.moveTo === 'BACKLOG' || !closeDialog.targetSprintId
    ? 'BACKLOG'
    : String(closeDialog.targetSprintId)
  closeDialog.submitting = true
  closeSprint(closeDialog.sprint.sprintId, moveTo)
    .then(() => {
      ElMessage.success('Sprint 已关闭')
      closeDialog.open = false
      loadAll()
    })
    .finally(() => {
      closeDialog.submitting = false
    })
}

onMounted(() => {
  allProjects().then((res) => {
    projects.value = res || []
  })
  if (projectId.value) {
    loadAll()
  }
})
</script>

<style scoped>
.sprint-card :deep(.el-card__header) {
  padding: 10px 16px;
}
.sprint-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.sprint-dates {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}
.sprint-count {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}
.sprint-goal {
  margin-left: 10px;
  color: #606266;
  font-size: 12px;
}
.issue-list {
  min-height: 56px;
  border-radius: 4px;
  transition: background 0.2s;
}
.drop-target .issue-list,
.issue-list.drop-target {
  background: #ecf5ff;
}
.issue-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 10px;
  border-bottom: 1px dashed #ebeef5;
  cursor: grab;
}
.issue-row:hover {
  background: #f5f7fa;
}
.issue-row.dragging {
  opacity: 0.5;
}
.issue-title {
  flex: 1;
  min-width: 200px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.issue-assignee {
  color: #909399;
  font-size: 12px;
  min-width: 70px;
  text-align: right;
}
</style>

<style scoped>
.md-content {
  padding: 12px;
  background: #fafafa;
  border-radius: 4px;
  min-height: 120px;
  line-height: 1.7;
  max-height: 480px;
  overflow: auto;
}
.md-content :deep(pre) {
  background: #282c34;
  color: #abb2bf;
  padding: 12px;
  border-radius: 4px;
  overflow: auto;
}
.md-content :deep(code) {
  font-family: Consolas, Monaco, monospace;
  font-size: 13px;
}
.md-content :deep(p code) {
  background: #eef1f6;
  color: #c7254e;
  padding: 2px 4px;
  border-radius: 3px;
}
.empty-tip {
  color: #909399;
  font-size: 13px;
  padding: 16px 0;
  text-align: center;
}
</style>
