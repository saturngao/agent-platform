<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card" style="margin-bottom: 12px">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="请选择项目" filterable style="width: 220px" @change="fetchList">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="includeArchived" @change="fetchList">含归档</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
          <el-button v-if="canAdd" type="primary" :icon="Plus" :disabled="!projectId" @click="openAdd">新建版本</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never" class="page-card">
      <el-table v-loading="loading" :data="rows" row-key="versionId">
        <el-table-column label="版本" prop="name" min-width="120">
          <template #default="{ row }">
            <span class="version-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布日期" prop="releaseDate" width="110" align="center" />
        <el-table-column label="发布时间" prop="releasedAt" width="160" align="center" />
        <el-table-column label="修复 Issue" width="120" align="center">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">已完成 {{ row.doneCount ?? 0 }} / 共 {{ row.issueCount ?? 0 }}</el-link>
            <div v-if="row.openCount > 0" class="open-hint">未完成 {{ row.openCount }}</div>
          </template>
        </el-table-column>
        <el-table-column label="影响 Issue" prop="affectedCount" width="90" align="center" />
        <el-table-column label="描述" prop="description" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作" width="270" align="center">
          <template #default="{ row }">
            <el-button v-if="canEdit && row.status === 'UNRELEASED'" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canEdit && row.status === 'UNRELEASED'" link type="success" @click="openRelease(row)">发布</el-button>
            <el-button v-if="canEdit && row.status !== 'ARCHIVED'" link type="warning" @click="handleArchive(row)">归档</el-button>
            <el-button v-if="canEdit" link type="primary" @click="openNotes(row)">发布说明</el-button>
            <el-button v-if="canRemove" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !rows.length" description="暂无版本（未选择项目或项目尚未创建版本）" />
    </el-card>

    <!-- 新建 / 编辑版本 -->
    <el-dialog v-model="dialog.open" :title="dialog.title" width="520px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="版本名称" prop="name">
          <el-input v-model="form.name" placeholder="如 v1.2.0" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="发布日期">
          <el-date-picker v-model="form.releaseDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="版本目标 / 范围说明" maxlength="2000" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="dialog.submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 发布：列出未完成修复 Issue，可选择允许遗留 -->
    <el-dialog v-model="releaseDialog.open" title="发布版本" width="640px" append-to-body destroy-on-close>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="发布校验：修复版本为该版本且未完成的 Issue 必须已移出，或勾选允许遗留；发布后版本与发布说明均只读。" />
      <div v-if="releaseDialog.loading" v-loading="releaseDialog.loading" style="min-height: 120px" />
      <template v-else>
        <el-descriptions :column="2" border size="small" style="margin-bottom: 12px">
          <el-descriptions-item label="版本">{{ releaseDialog.version?.name }}</el-descriptions-item>
          <el-descriptions-item label="未完成">{{ releaseDialog.unfinished.length }} 个</el-descriptions-item>
        </el-descriptions>
        <div v-if="releaseDialog.unfinished.length" class="unfinished-box">
          <div class="unfinished-title">未完成的修复 Issue：</div>
          <div v-for="it in releaseDialog.unfinished" :key="it.issueId" class="unfinished-item">
            <el-tag size="small" :type="{ TODO: 'info', DOING: 'primary', DONE: 'success' }[it.statusCategory] || 'info'">
              {{ it.issueNo }}
            </el-tag>
            <span>{{ it.title }}</span>
          </div>
          <el-checkbox v-model="releaseDialog.allowLeftover" style="margin-top: 8px">允许遗留这些未完成 Issue（继续发布）</el-checkbox>
        </div>
        <div v-else style="color: #67c23a">该版本无未完成的修复 Issue，可直接发布。</div>
      </template>
      <template #footer>
        <el-button @click="releaseDialog.open = false">取 消</el-button>
        <el-button type="success" :loading="releaseDialog.submitting"
          :disabled="releaseDialog.unfinished.length > 0 && !releaseDialog.allowLeftover"
          @click="submitRelease">发 布</el-button>
      </template>
    </el-dialog>

    <!-- 版本详情（修复版本聚合统计） -->
    <el-dialog v-model="detailDialog.open" :title="`${detailDialog.version?.name || ''} · 修复版本聚合`" width="640px" append-to-body>
      <div v-if="detailDialog.loading" v-loading="detailDialog.loading" style="min-height: 120px" />
      <template v-else>
        <el-descriptions :column="4" border size="small" style="margin-bottom: 12px">
          <el-descriptions-item label="总计">{{ detailDialog.stat.total ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="待办">{{ detailDialog.stat.TODO ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="进行中">{{ detailDialog.stat.DOING ?? 0 }}</el-descriptions-item>
          <el-descriptions-item label="已完成">{{ detailDialog.stat.DONE ?? 0 }}</el-descriptions-item>
        </el-descriptions>
        <el-table :data="detailDialog.fixIssues" size="small" max-height="320">
          <el-table-column label="编号" prop="issueNo" width="90" />
          <el-table-column label="标题" prop="title" min-width="160" show-overflow-tooltip />
          <el-table-column label="类型" prop="typeName" width="80" align="center" />
          <el-table-column label="状态" prop="statusName" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="{ TODO: 'info', DOING: 'primary', DONE: 'success' }[row.statusCategory] || 'info'">
                {{ row.statusName }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>

    <!-- 发布说明：生成草稿 / 编辑 / 只读快照 -->
    <el-dialog v-model="notesDialog.open" :title="`发布说明 · ${notesDialog.version?.name || ''}`" width="720px" append-to-body destroy-on-close>
      <el-alert v-if="notesDialog.version?.status === 'RELEASED'" type="warning" :closable="false" show-icon
        title="版本已发布，发布说明为只读快照，不可修改。" style="margin-bottom: 12px" />
      <el-input v-model="notesDialog.notes" type="textarea" :rows="14"
        :readonly="notesDialog.version?.status === 'RELEASED'" placeholder="可点击「生成草稿」按 Issue 类型自动生成，再编辑保存" />
      <template #footer>
        <el-button v-if="canEdit && notesDialog.version?.status !== 'RELEASED'" :loading="notesDialog.generating"
          @click="handleGenerateNotes">生成草稿</el-button>
        <!-- AI 润色：以草稿与 Issue 汇总为输入，替换编辑器文本（可继续手工修改后保存） -->
        <el-button v-if="canRunAi && notesDialog.version?.status !== 'RELEASED'" :loading="notesDialog.polishing"
          @click="handlePolishNotes">AI 润色</el-button>
        <el-button @click="notesDialog.open = false">关 闭</el-button>
        <el-button v-if="canEdit && notesDialog.version?.status !== 'RELEASED'" type="primary"
          :loading="notesDialog.submitting" @click="submitNotes">保 存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/modules/user'
import {
  allProjects, listVersions, getVersion, addVersion, editVersion, delVersion,
  releaseVersion, archiveVersion, saveVersionNotes, generateVersionNotes, aiPolishNotes
} from '@/api/jira'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const projects = ref([])
const rows = ref([])
const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)
const includeArchived = ref(false)

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAdd = computed(() => hasPerm('jira:release:add'))
const canEdit = computed(() => hasPerm('jira:release:edit'))
const canRemove = computed(() => hasPerm('jira:release:remove'))
const canRunAi = computed(() => hasPerm('jira:ai:run'))

function statusLabel(status) {
  return { UNRELEASED: '未发布', RELEASED: '已发布', ARCHIVED: '已归档' }[status] || status
}
function statusTagType(status) {
  return { UNRELEASED: 'info', RELEASED: 'success', ARCHIVED: 'warning' }[status] || 'info'
}

// ==================== 列表 ====================

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  })
}

function fetchList() {
  rows.value = []
  if (!projectId.value) return
  loading.value = true
  listVersions(projectId.value, includeArchived.value)
    .then((res) => {
      rows.value = res || []
    })
    .finally(() => {
      loading.value = false
    })
}

// ==================== 新建 / 编辑 ====================

const formRef = ref()
const dialog = reactive({ open: false, title: '', submitting: false })
const form = ref({ versionId: undefined, name: '', releaseDate: null, description: '' })
const rules = {
  name: [{ required: true, message: '版本名称不能为空', trigger: 'blur' }]
}

function openAdd() {
  form.value = { versionId: undefined, name: '', releaseDate: null, description: '' }
  dialog.title = '新建版本'
  dialog.open = true
}

function openEdit(row) {
  form.value = {
    versionId: row.versionId,
    name: row.name,
    releaseDate: row.releaseDate,
    description: row.description
  }
  dialog.title = `编辑 ${row.name}`
  dialog.open = true
}

function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    dialog.submitting = true
    const api = form.value.versionId ? editVersion(form.value) : addVersion({ ...form.value, projectId: projectId.value })
    api
      .then(() => {
        ElMessage.success('操作成功')
        dialog.open = false
        fetchList()
      })
      .finally(() => {
        dialog.submitting = false
      })
  })
}

function handleDelete(row) {
  const refCount = (row.issueCount ?? 0) + (row.affectedCount ?? 0)
  if (refCount > 0) {
    ElMessageBox.confirm(
      `「${row.name}」仍被 ${refCount} 个 Issue 关联，确认后执行逻辑删除（历史数据在“含归档”视图可查）。`,
      '确认删除', { type: 'warning' }
    ).then(() => {
      delVersion(row.versionId, true).then(() => {
        ElMessage.success('删除成功')
        fetchList()
      })
    })
  } else {
    ElMessageBox.confirm(`确认删除版本「${row.name}」？`, '警告', { type: 'warning' }).then(() => {
      delVersion(row.versionId, false).then(() => {
        ElMessage.success('删除成功')
        fetchList()
      })
    })
  }
}

// ==================== 发布 ====================

const releaseDialog = reactive({
  open: false, loading: false, submitting: false,
  version: null, unfinished: [], allowLeftover: false
})

function openRelease(row) {
  releaseDialog.version = row
  releaseDialog.allowLeftover = false
  releaseDialog.unfinished = []
  releaseDialog.open = true
  releaseDialog.loading = true
  getVersion(row.versionId)
    .then((res) => {
      releaseDialog.unfinished = (res?.fixIssues || []).filter((i) => i.statusCategory !== 'DONE')
    })
    .finally(() => {
      releaseDialog.loading = false
    })
}

function submitRelease() {
  releaseDialog.submitting = true
  releaseVersion(releaseDialog.version.versionId, releaseDialog.allowLeftover)
    .then(() => {
      ElMessage.success('发布成功')
      releaseDialog.open = false
      fetchList()
    })
    .finally(() => {
      releaseDialog.submitting = false
    })
}

function handleArchive(row) {
  ElMessageBox.confirm(
    `确认归档「${row.name}」？归档后该版本在版本下拉与路线图中隐藏（历史数据在“含归档”视图可查）。`,
    '归档版本', { type: 'warning' }
  ).then(() => {
    archiveVersion(row.versionId).then(() => {
      ElMessage.success('已归档')
      fetchList()
    })
  })
}

// ==================== 详情（聚合统计） ====================

const detailDialog = reactive({ open: false, loading: false, version: null, stat: {}, fixIssues: [] })

function openDetail(row) {
  detailDialog.version = row
  detailDialog.stat = {}
  detailDialog.fixIssues = []
  detailDialog.open = true
  detailDialog.loading = true
  getVersion(row.versionId)
    .then((res) => {
      detailDialog.version = res
      detailDialog.stat = res?.fixStat || {}
      detailDialog.fixIssues = res?.fixIssues || []
    })
    .finally(() => {
      detailDialog.loading = false
    })
}

// ==================== 发布说明 ====================

const notesDialog = reactive({ open: false, version: null, notes: '', submitting: false, generating: false, polishing: false })

function openNotes(row) {
  notesDialog.version = row
  notesDialog.notes = row.notesMd || ''
  notesDialog.open = true
  // 重新拉取最新说明（列表未含 notes_md 大字段时以详情为准）
  getVersion(row.versionId)
    .then((res) => {
      notesDialog.version = res
      notesDialog.notes = res?.notesMd || ''
    })
    .catch(() => { /* 列表值兜底 */ })
}

/** AI 润色：仅替换编辑器文本（覆盖草稿），保存仍由用户显式触发（spec：仅覆盖草稿文本，不动 Issue 数据） */
function handlePolishNotes() {
  notesDialog.polishing = true
  aiPolishNotes(notesDialog.version.versionId)
    .then((res) => {
      notesDialog.notes = res || ''
      ElMessage.success('已润色（可继续手工修改后保存）')
    })
    .finally(() => {
      notesDialog.polishing = false
    })
}

function handleGenerateNotes() {
  notesDialog.generating = true
  generateVersionNotes(notesDialog.version.versionId)
    .then((res) => {
      notesDialog.notes = res?.notesMd || ''
      ElMessage.success('草稿已生成，可继续编辑后保存')
    })
    .finally(() => {
      notesDialog.generating = false
    })
}

function submitNotes() {
  notesDialog.submitting = true
  saveVersionNotes(notesDialog.version.versionId, notesDialog.notes)
    .then(() => {
      ElMessage.success('保存成功')
      notesDialog.open = false
      fetchList()
    })
    .finally(() => {
      notesDialog.submitting = false
    })
}

onMounted(() => {
  fetchProjects()
  if (projectId.value) {
    fetchList()
  }
})
</script>

<style scoped>
.version-name {
  font-weight: 600;
}
.open-hint {
  font-size: 12px;
  color: #e6a23c;
  margin-top: 2px;
}
.unfinished-box {
  border: 1px solid #fde2e2;
  background: #fef0f0;
  border-radius: 4px;
  padding: 10px 12px;
}
.unfinished-title {
  font-size: 13px;
  color: #f56c6c;
  margin-bottom: 8px;
}
.unfinished-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 0;
  font-size: 13px;
}
</style>
