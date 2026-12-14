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
          <el-button v-if="canAddEpic" type="primary" :icon="Plus" :disabled="!projectId" @click="openAdd">新建 Epic</el-button>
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
          <span v-if="row.epicId != null && (canEditEpic || canRemoveEpic)" class="epic-manage">
            <el-link v-if="canEditEpic" type="primary" :underline="false" @click="openEdit(row)">编辑</el-link>
            <el-link v-if="canRemoveEpic" type="danger" :underline="false" @click="handleDelete(row)">删除</el-link>
          </span>
        </div>
      </el-card>
    </div>

    <!-- 新建/编辑 Epic -->
    <el-dialog v-model="epicOpen" :title="epicForm.epicId ? '编辑 Epic' : '新建 Epic'" width="460px" append-to-body destroy-on-close>
      <el-form ref="epicRef" :model="epicForm" :rules="epicRules" label-width="90px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="epicForm.name" maxlength="200" show-word-limit placeholder="如 支付域" />
        </el-form-item>
        <el-form-item label="颜色">
          <el-color-picker v-model="epicForm.color" />
        </el-form-item>
        <el-form-item v-if="epicForm.epicId" label="状态">
          <el-select v-model="epicForm.status" style="width: 100%">
            <el-option label="进行中（OPEN）" value="OPEN" />
            <el-option label="已关闭（CLOSED）" value="CLOSED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="epicOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEpic">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, DataLine, Plus } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import router from '@/router'
import { allProjects, epicStat, addEpic, editEpic, delEpic } from '@/api/jira'
import { useUserStore } from '@/stores/modules/user'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const submitting = ref(false)
const projects = ref([])
const rows = ref([])
const projectId = ref(route.query.projectId ? Number(route.query.projectId) : undefined)

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddEpic = computed(() => hasPerm('jira:epic:add'))
const canEditEpic = computed(() => hasPerm('jira:epic:edit'))
const canRemoveEpic = computed(() => hasPerm('jira:epic:remove'))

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

/* ------------------------------ Epic 维护（G4） ------------------------------ */

const epicOpen = ref(false)
const epicRef = ref()
const defaultEpicForm = () => ({ epicId: undefined, name: '', color: '#409eff', status: 'OPEN' })
const epicForm = ref(defaultEpicForm())
const epicRules = { name: [{ required: true, message: 'Epic 名称不能为空', trigger: 'blur' }] }

function openAdd() {
  epicForm.value = { ...defaultEpicForm() }
  epicOpen.value = true
}

function openEdit(row) {
  epicForm.value = {
    epicId: row.epicId,
    name: row.name,
    color: row.color || '#409eff',
    status: 'OPEN'
  }
  epicOpen.value = true
}

function submitEpic() {
  epicRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = epicForm.value
    const api = f.epicId
      ? editEpic({ epicId: f.epicId, name: f.name, color: f.color, status: f.status })
      : addEpic({ projectId: projectId.value, name: f.name, color: f.color })
    api
      .then(() => {
        ElMessage.success(f.epicId ? '已保存' : '新增成功')
        epicOpen.value = false
        fetchStat()
      })
      .finally(() => { submitting.value = false })
  })
}

function handleDelete(row) {
  ElMessageBox.confirm(
    `确认删除 Epic「${row.name}」？挂在其下的 Issue 将移出该分组（Issue 本身不受影响）。`,
    '警告',
    { type: 'warning' }
  ).then(() => {
    delEpic(row.epicId).then(() => {
      ElMessage.success('删除成功')
      fetchStat()
    })
  })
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
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.epic-manage {
  display: inline-flex;
  gap: 10px;
}
</style>
