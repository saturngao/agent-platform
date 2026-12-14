<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 200px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="看板">
          <el-select v-model="boardId" placeholder="请选择看板" style="width: 180px" @change="fetchBoard">
            <el-option v-for="b in boards" :key="b.boardId" :label="b.name" :value="b.boardId" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="isScrum" label="Sprint">
          <el-select v-model="sprintId" placeholder="进行中" style="width: 180px" @change="fetchBoard">
            <el-option label="进行中" :value="undefined" />
            <el-option v-for="s in sprints" :key="s.sprintId" :label="sprintLabel(s)" :value="s.sprintId" />
          </el-select>
        </el-form-item>
        <el-form-item label="泳道">
          <el-select v-model="swimlane" style="width: 130px" @change="onSwimlaneChange">
            <el-option label="不分泳道" value="NONE" />
            <el-option label="按经办人" value="ASSIGNEE" />
            <el-option label="按 Epic" value="EPIC" />
            <el-option label="按优先级" value="PRIORITY" />
            <el-option label="按类型" value="TYPE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="onlyMine" label="只看我的" @change="fetchBoard" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="filterTypeId" placeholder="全部" clearable style="width: 120px" @change="fetchBoard">
            <el-option v-for="t in options.types" :key="t.typeId" :label="t.name" :value="t.typeId" />
          </el-select>
        </el-form-item>
        <el-form-item label="Epic">
          <el-select v-model="filterEpicId" placeholder="全部" clearable style="width: 140px" @change="fetchBoard">
            <el-option v-for="e in options.epics" :key="e.epicId" :label="e.name" :value="e.epicId" />
          </el-select>
        </el-form-item>
        <el-form-item label="标签">
          <el-select v-model="filterLabelId" placeholder="全部" clearable style="width: 120px" @change="fetchBoard">
            <el-option v-for="l in options.labels" :key="l.labelId" :label="l.name" :value="l.labelId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="fetchBoard">刷新</el-button>
          <el-button v-if="canEditBoard" :icon="Plus" :disabled="!projectId" @click="openCreateBoard">新建看板</el-button>
          <el-button v-if="canEditBoard" :disabled="!boardId" @click="openColumnConfig">列配置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <div v-loading="loading" class="board-wrap">
      <div v-if="!projectId" class="empty-tip board-empty">请先选择项目</div>
      <div v-else-if="!boardId" class="empty-tip board-empty">暂无看板{{ canEditBoard ? '，点击"新建看板"创建' : '' }}</div>
      <div v-else-if="isScrum && !sprintId && !activeSprintId" class="empty-tip board-empty">
        当前没有进行中的 Sprint，请选择 Sprint 或先在 Backlog 页启动
      </div>
      <template v-else>
        <div v-for="lane in lanes" :key="lane.key ?? 'ALL'" class="lane">
          <div v-if="lane.label" class="lane-header">{{ lane.label }}<span class="lane-count">{{ lane.cards.length }}</span></div>
          <div class="board-row">
            <div
              v-for="col in columns"
              :key="col.columnId"
              class="board-col"
              :class="{ 'col-over': col.overWip, 'col-hover': hoverColumnId === col.columnId }"
            >
              <div class="col-header">
                <span>{{ col.name }}</span>
                <span class="col-count" :class="{ 'over-wip': col.overWip }">
                  {{ col.cardCount }}{{ col.wipLimit ? '/' + col.wipLimit : '' }}
                </span>
              </div>
              <div
                class="col-body"
                @dragover.prevent="hoverColumnId = col.columnId"
                @dragleave="hoverColumnId === col.columnId && (hoverColumnId = null)"
                @drop.prevent="onColumnDrop($event, col, lane)"
              >
                <div
                  v-for="card in laneCards(lane, col)"
                  :key="card.issueId"
                  class="board-card"
                  :class="{ 'card-dragging': draggingId === card.issueId }"
                  draggable="true"
                  @dragstart="onCardDragStart($event, card)"
                  @dragend="onDragEnd"
                  @dragover.prevent
                  @drop.stop.prevent="onCardDrop($event, col, lane, card)"
                  @click="openDetail(card)"
                >
                  <div class="card-title">
                    <el-link type="primary" :underline="false">{{ card.issueNo }}</el-link>
                    <span class="card-priority" :class="priorityClass(card.priority)">{{ priorityShort(card.priority) }}</span>
                  </div>
                  <div class="card-desc">{{ card.title }}</div>
                  <div class="card-meta">
                    <el-tag size="small" :type="typeTagType(card.typeName)">{{ card.typeName }}</el-tag>
                    <span v-if="card.assigneeName" class="card-assignee">{{ card.assigneeName }}</span>
                  </div>
                </div>
                <div v-if="!laneCards(lane, col).length" class="col-empty">拖卡片到这里</div>
              </div>
            </div>
          </div>
        </div>
      </template>
    </div>

    <!-- 新建看板 -->
    <el-dialog v-model="boardDialog.open" title="新建看板" width="480px" append-to-body destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="看板名称">
          <el-input v-model="boardDialog.form.name" maxlength="100" placeholder="如 NRM Scrum 看板" />
        </el-form-item>
        <el-form-item label="看板类型">
          <el-radio-group v-model="boardDialog.form.type">
            <el-radio value="SCRUM">Scrum（按 Sprint）</el-radio>
            <el-radio value="KANBAN">Kanban（全项目）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="泳道">
          <el-select v-model="boardDialog.form.swimlane" style="width: 100%">
            <el-option label="不分泳道" value="NONE" />
            <el-option label="按经办人" value="ASSIGNEE" />
            <el-option label="按 Epic" value="EPIC" />
            <el-option label="按优先级" value="PRIORITY" />
            <el-option label="按类型" value="TYPE" />
          </el-select>
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="创建后将按项目状态自动生成看板列（列与状态一一映射）" />
      </el-form>
      <template #footer>
        <el-button @click="boardDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="boardDialog.submitting" @click="submitCreateBoard">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 列配置（WIP 上限 / 增删排序） -->
    <el-dialog v-model="columnDialog.open" title="看板列配置" width="640px" append-to-body destroy-on-close>
      <el-table :data="columnDialog.rows" border>
        <el-table-column label="列名" width="160">
          <template #default="{ row }">
            <el-input v-model="row.name" size="small" style="width: 140px" />
          </template>
        </el-table-column>
        <el-table-column label="映射状态" width="110" prop="statusName" />
        <el-table-column label="WIP 上限" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.wipLimit" :min="1" size="small" :controls="false" placeholder="不限" style="width: 110px" />
          </template>
        </el-table-column>
        <el-table-column label="卡片数" width="80" prop="cardCount" />
        <el-table-column label="操作">
          <template #default="{ row, $index }">
            <el-button link size="small" :disabled="$index === 0" @click="moveColumn($index, -1)">上移</el-button>
            <el-button link size="small" :disabled="$index === columnDialog.rows.length - 1" @click="moveColumn($index, 1)">下移</el-button>
            <el-button link type="danger" size="small" @click="removeColumn(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 12px">
        <el-select v-model="columnDialog.newStatusId" placeholder="选择要新增列的状态" style="width: 220px">
          <el-option v-for="s in unmappedStatuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
        </el-select>
        <el-button style="margin-left: 8px" :disabled="!columnDialog.newStatusId" @click="addColumn">新增列</el-button>
      </div>
      <template #footer>
        <el-button @click="columnDialog.open = false">关 闭</el-button>
        <el-button type="primary" :loading="columnDialog.submitting" @click="submitColumnConfig">保 存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import router from '@/router'
import { useUserStore } from '@/stores/modules/user'
import {
  allProjects, issueOptions, listSprints, listBoards, addBoard, editBoardColumn,
  addBoardColumn, delBoardColumn, boardData, moveBoardCard
} from '@/api/jira'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const projects = ref([])
const boards = ref([])
const sprints = ref([])
const options = reactive({ types: [], statuses: [], labels: [], epics: [], components: [] })

const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)
const boardId = ref(undefined)
const sprintId = ref(undefined)
const swimlane = ref('NONE')
const onlyMine = ref(false)
const filterTypeId = ref(undefined)
const filterEpicId = ref(route.query.epicId ? Number(route.query.epicId) : undefined)
const filterLabelId = ref(undefined)

const data = ref({ board: null, sprint: null, columns: [], cards: [] })
const activeSprintId = ref(null)

const draggingId = ref(null)
const hoverColumnId = ref(null)

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canEditBoard = computed(() => hasPerm('jira:sprint:edit'))

const isScrum = computed(() => data.value.board?.type === 'SCRUM')

function sprintLabel(s) {
  const label = { PLANNED: '未启动', ACTIVE: '进行中', CLOSED: '已关闭' }[s.status] || s.status
  return `${s.name}（${label}）`
}

const priorityMap = { HIGHEST: '最高', HIGH: '高', MEDIUM: '中', LOW: '低', LOWEST: '最低' }
function priorityShort(p) {
  return { HIGHEST: 'P0', HIGH: 'P1', MEDIUM: 'P2', LOW: 'P3', LOWEST: 'P4' }[p] || 'P2'
}
function priorityClass(p) {
  return { HIGHEST: 'p0', HIGH: 'p1', MEDIUM: 'p2', LOW: 'p3', LOWEST: 'p4' }[p] || 'p2'
}
function typeTagType(name) {
  return { 缺陷: 'danger', 任务: 'info', 故事: 'primary', 史诗: 'warning' }[name] || 'info'
}

const columns = computed(() => data.value.columns || [])
/** 列内卡片（按 rank 升序，null 排尾——与后端一致），按状态分组 */
const cardsByStatus = computed(() => {
  const map = {}
  const cards = [...(data.value.cards || [])].sort(
    (a, b) => (a.sprintRank ?? Number.MAX_SAFE_INTEGER) - (b.sprintRank ?? Number.MAX_SAFE_INTEGER)
      || a.issueId - b.issueId
  )
  for (const c of cards) {
    ;(map[c.statusId] ||= []).push(c)
  }
  return map
})

/** 泳道：lane.cards 为该泳道全部卡片；NONE 时单泳道 */
const lanes = computed(() => {
  const mode = swimlane.value
  if (mode === 'NONE') {
    return [{ key: null, label: null, cards: data.value.cards || [] }]
  }
  const keyFn = {
    ASSIGNEE: (c) => c.assigneeName || '未分配',
    EPIC: (c) => c.epicName || '无 Epic',
    PRIORITY: (c) => priorityMap[c.priority] || c.priority,
    TYPE: (c) => c.typeName || '-'
  }[mode]
  const groups = new Map()
  for (const c of data.value.cards || []) {
    const k = keyFn(c)
    if (!groups.has(k)) groups.set(k, [])
    groups.get(k).push(c)
  }
  // “未分配 / 无 Epic”泳道排最后
  return [...groups.entries()]
    .sort((a, b) => (a[0] === '未分配' || a[0] === '无 Epic' ? 1 : 0) - (b[0] === '未分配' || b[0] === '无 Epic' ? 1 : 0))
    .map(([label, cards]) => ({ key: label, label, cards }))
})

function laneCards(lane, col) {
  return (cardsByStatus.value[col.statusId] || []).filter((c) => lane.cards.includes(c))
}

// ==================== 数据加载 ====================

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  })
}

function onProjectChange() {
  boardId.value = undefined
  sprintId.value = undefined
  activeSprintId.value = null
  data.value = { board: null, sprint: null, columns: [], cards: [] }
  fetchBoards()
  fetchSprints()
  fetchOptions()
}

function fetchBoards() {
  boards.value = []
  if (!projectId.value) return
  listBoards(projectId.value)
    .then((res) => {
      boards.value = res || []
      if (boards.value.length) {
        boardId.value = boards.value[0].boardId
        swimlane.value = boards.value[0].swimlane || 'NONE'
        fetchBoard()
      }
    })
    .catch(() => { /* 无看板时页面提示 */ })
}

function fetchSprints() {
  sprints.value = []
  if (!projectId.value) return
  listSprints(projectId.value)
    .then((res) => {
      sprints.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function fetchOptions() {
  options.types = []
  options.statuses = []
  options.labels = []
  options.epics = []
  if (!projectId.value) return
  issueOptions(projectId.value)
    .then((res) => {
      options.types = res?.types || []
      options.statuses = res?.statuses || []
      options.labels = res?.labels || []
      options.epics = res?.epics || []
    })
    .catch(() => { /* 忽略 */ })
}

function fetchBoard() {
  if (!projectId.value || !boardId.value) {
    data.value = { board: null, sprint: null, columns: [], cards: [] }
    return
  }
  loading.value = true
  const params = { boardId: boardId.value }
  if (isScrum && sprintId.value) params.sprintId = sprintId.value
  if (onlyMine.value) params.assigneeId = userStore.userId
  if (filterTypeId.value) params.issueTypeId = filterTypeId.value
  if (filterEpicId.value) params.epicId = filterEpicId.value
  if (filterLabelId.value) params.labelId = filterLabelId.value
  boardData(params)
    .then((res) => {
      data.value = res || { board: null, sprint: null, columns: [], cards: [] }
      if (data.value.board) {
        swimlane.value = data.value.board.swimlane || 'NONE'
      }
      // Sprint 选择：未显式选择时展示后端解析出的进行中 Sprint
      if (isScrum.value) {
        const active = sprints.value.find((s) => s.status === 'ACTIVE')
        activeSprintId.value = data.value.sprint?.sprintId || active?.sprintId || null
      } else {
        activeSprintId.value = null
      }
    })
    .finally(() => {
      loading.value = false
    })
}

function onSwimlaneChange() {
  // 切换泳道只影响展示；有权限时同步保存到看板配置（失败不影响本地切换）
  if (canEditBoard.value && boardId.value) {
    editBoard({ boardId: boardId.value, swimlane: swimlane.value }).catch(() => { /* 无权限时静默 */ })
  }
}

// ==================== 原生 HTML5 拖拽（跨列=转迁 / 列内=排序） ====================

function onCardDragStart(event, card) {
  draggingId.value = card.issueId
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('text/plain', String(card.issueId))
}

function onDragEnd() {
  draggingId.value = null
  hoverColumnId.value = null
}

/** 拖到某张卡上：上半区插到其前、下半区插到其后（落点相邻卡即 prev/next） */
function onCardDrop(event, col, lane, targetCard) {
  event.stopPropagation()
  const list = laneCards(lane, col)
  const idx = list.findIndex((c) => c.issueId === targetCard.issueId)
  const before = event.clientY < event.currentTarget.getBoundingClientRect().top + event.currentTarget.offsetHeight / 2
  const prev = before ? (idx > 0 ? list[idx - 1] : null) : targetCard
  const next = before ? targetCard : (idx >= 0 && idx < list.length - 1 ? list[idx + 1] : null)
  doMove(col, prev?.issueId ?? null, next?.issueId ?? null)
}

/** 拖到列空白处：追加到列尾 */
function onColumnDrop(event, col, lane) {
  event.preventDefault()
  const list = laneCards(lane, col)
  const prev = list.length ? list[list.length - 1].issueId : null
  doMove(col, prev, null)
}

/**
 * 执行拖拽落点：跨列=状态转迁（后端走 Issue 更新链路，被拒时接口报错），
 * 失败/成功后都重新拉取看板数据（失败即回弹到真实位置）
 */
function doMove(col, prevIssueId, nextIssueId) {
  const issueId = draggingId.value
  if (!issueId || !col) return
  moveBoardCard(issueId, col.columnId, prevIssueId, nextIssueId)
    .catch(() => { /* 业务错误已由拦截器提示 */ })
    .finally(() => {
      draggingId.value = null
      hoverColumnId.value = null
      fetchBoard()
    })
}

function openDetail(card) {
  router.push(`/jira/issue/detail/${card.issueId}`)
}

// ==================== 看板 / 列配置弹窗 ====================

const boardDialog = reactive({ open: false, submitting: false, form: { name: '', type: 'SCRUM', swimlane: 'NONE' } })

function openCreateBoard() {
  boardDialog.form = { name: '', type: 'SCRUM', swimlane: 'NONE' }
  boardDialog.open = true
}

function submitCreateBoard() {
  if (!boardDialog.form.name.trim()) {
    ElMessage.warning('看板名称不能为空')
    return
  }
  boardDialog.submitting = true
  addBoard({ projectId: projectId.value, ...boardDialog.form, name: boardDialog.form.name.trim() })
    .then(() => {
      ElMessage.success('看板创建成功')
      boardDialog.open = false
      fetchBoards()
    })
    .finally(() => {
      boardDialog.submitting = false
    })
}

const columnDialog = reactive({
  open: false, submitting: false, rows: [], newStatusId: undefined, removed: []
})

const unmappedStatuses = computed(() =>
  options.statuses.filter((s) => !columnDialog.rows.some((r) => r.statusId === s.statusId))
)

function openColumnConfig() {
  columnDialog.rows = columns.value.map((c) => ({ ...c }))
  columnDialog.removed = []
  columnDialog.newStatusId = undefined
  columnDialog.open = true
}

function moveColumn(index, delta) {
  const rows = columnDialog.rows
  const target = index + delta
  if (target < 0 || target >= rows.length) return
  const sortA = rows[target].sort
  rows[target].sort = rows[index].sort
  rows[index].sort = sortA
  rows.sort((a, b) => a.sort - b.sort)
}

function removeColumn(row) {
  ElMessageBox.confirm(`确认删除列「${row.name}」？列配置变更不影响 Issue 本身。`, '警告', { type: 'warning' }).then(() => {
    columnDialog.removed.push(row)
    columnDialog.rows = columnDialog.rows.filter((r) => r.columnId !== row.columnId)
  })
}

function addColumn() {
  const status = options.statuses.find((s) => s.statusId === columnDialog.newStatusId)
  if (!status) return
  columnDialog.rows.push({
    columnId: null,
    statusId: status.statusId,
    statusName: status.name,
    name: status.name,
    wipLimit: null,
    sort: Math.max(0, ...columnDialog.rows.map((r) => r.sort || 0)) + 1,
    cardCount: 0
  })
  columnDialog.newStatusId = undefined
}

function submitColumnConfig() {
  columnDialog.submitting = true
  const tasks = []
  for (const row of columnDialog.removed) {
    tasks.push(delBoardColumn(row.columnId))
  }
  for (const [i, row] of columnDialog.rows.entries()) {
    row.sort = i + 1
    if (row.columnId) {
      tasks.push(editBoardColumn({ columnId: row.columnId, name: row.name, wipLimit: row.wipLimit ?? null, sort: row.sort }))
    } else {
      tasks.push(addBoardColumn({ boardId: boardId.value, statusId: row.statusId, name: row.name, wipLimit: row.wipLimit ?? null, sort: row.sort }))
    }
  }
  Promise.all(tasks)
    .then(() => {
      ElMessage.success('列配置已保存')
      columnDialog.open = false
      fetchBoard()
      fetchBoards()
    })
    .finally(() => {
      columnDialog.submitting = false
    })
}

onMounted(() => {
  fetchProjects()
  if (projectId.value) {
    onProjectChange()
  }
})
</script>

<style scoped>
.board-wrap {
  min-height: 300px;
  overflow-x: auto;
}
.board-empty {
  padding: 80px 0;
  text-align: center;
  color: #909399;
}
.lane {
  margin-bottom: 16px;
}
.lane-header {
  font-size: 13px;
  font-weight: 600;
  color: #606266;
  margin-bottom: 6px;
}
.lane-count {
  margin-left: 8px;
  color: #909399;
  font-weight: normal;
}
.board-row {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.board-col {
  flex: 1 1 280px;
  min-width: 280px;
  background: #f5f7fa;
  border-radius: 6px;
  border: 1px solid #e4e7ed;
  display: flex;
  flex-direction: column;
}
.board-col.col-hover {
  border-color: #409eff;
}
.board-col.col-over {
  border-color: #f56c6c;
}
.col-header {
  display: flex;
  justify-content: space-between;
  padding: 8px 10px;
  font-weight: 600;
  font-size: 13px;
  color: #303133;
  border-bottom: 1px solid #e4e7ed;
}
.col-count {
  color: #909399;
  font-weight: normal;
}
.col-count.over-wip {
  color: #f56c6c;
  font-weight: 600;
}
.col-body {
  padding: 8px;
  min-height: 120px;
  max-height: 640px;
  overflow-y: auto;
}
.col-empty {
  color: #c0c4cc;
  text-align: center;
  font-size: 12px;
  padding: 24px 0;
}
.board-card {
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 8px 10px;
  margin-bottom: 8px;
  cursor: grab;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
}
.board-card:hover {
  border-color: #409eff;
}
.board-card.card-dragging {
  opacity: 0.5;
}
.card-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
}
.card-priority {
  font-size: 11px;
  padding: 0 4px;
  border-radius: 3px;
  color: #fff;
}
.card-priority.p0 {
  background: #f56c6c;
}
.card-priority.p1 {
  background: #e6a23c;
}
.card-priority.p2 {
  background: #909399;
}
.card-priority.p3,
.card-priority.p4 {
  background: #c0c4cc;
}
.card-desc {
  font-size: 13px;
  color: #303133;
  margin: 4px 0;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.card-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.card-assignee {
  font-size: 12px;
  color: #909399;
}
</style>
