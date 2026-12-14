<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" :model="queryParams" class="search-form" @submit.prevent>
        <el-form-item label="项目名称">
          <el-input v-model="queryParams.name" placeholder="请输入" clearable style="width: 180px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="项目键">
          <el-input v-model="queryParams.projectKey" placeholder="如 NRM" clearable style="width: 120px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 130px">
            <el-option v-for="s in statusOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleQuery">搜索</el-button>
          <el-button :icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="table-toolbar">
        <el-button v-if="canAddProject" type="primary" :icon="Plus" @click="handleAdd">新建项目</el-button>
        <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" border>
        <el-table-column label="项目键" prop="projectKey" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ row.projectKey }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="项目名称" prop="name" min-width="180" show-overflow-tooltip />
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">{{ typeLabel(row.type) }}</template>
        </el-table-column>
        <el-table-column label="负责人" prop="ownerName" width="110" />
        <el-table-column label="成员数" prop="memberCount" width="90" align="center" />
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" prop="createTime" width="170" align="center" />
        <el-table-column label="操作" width="300" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="View" @click="openIssues(row)">Issue</el-button>
            <el-button link type="primary" :icon="User" @click="openMembers(row)">成员</el-button>
            <el-button v-if="canEditProject" link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button v-if="canEditProject && row.status !== 'ARCHIVED'" link type="warning" :icon="Box" @click="handleArchive(row)">归档</el-button>
            <el-button v-else link type="success" :icon="RefreshRight" @click="handleUnarchive(row)">恢复</el-button>
            <el-button v-if="canRemoveProject" link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无项目</div>
        </template>
      </el-table>

      <div class="pagination-container">
        <el-pagination
          v-model:current-page="queryParams.pageNum"
          v-model:page-size="queryParams.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next"
          @size-change="fetchList"
          @current-change="fetchList"
        />
      </div>
    </el-card>

    <el-dialog v-model="open" :title="title" width="620px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="项目键" prop="projectKey">
          <el-input v-model="form.projectKey" placeholder="字母数字 2-10，如 NRM" :disabled="!!form.projectId" />
        </el-form-item>
        <el-form-item label="项目名称" prop="name">
          <el-input v-model="form.name" placeholder="如 新零售中台" />
        </el-form-item>
        <el-form-item label="项目类型">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="t in typeOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="form.ownerId" placeholder="默认当前登录人" clearable filterable style="width: 100%">
            <el-option v-for="u in users" :key="u.userId" :label="u.nickname || u.username" :value="u.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="项目描述">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="open = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="memberOpen" :title="`项目成员 - ${currentProject?.name || ''}`" width="640px" append-to-body>
      <div class="table-toolbar" style="margin-bottom: 8px">
        <el-select v-model="memberForm.userId" placeholder="选择用户" filterable style="width: 220px">
          <el-option v-for="u in users" :key="u.userId" :label="`${u.nickname || u.username} (${u.username})`" :value="u.userId" />
        </el-select>
        <el-select v-model="memberForm.role" style="width: 150px; margin-left: 8px">
          <el-option v-for="r in roleOptions" :key="r.value" :label="r.label" :value="r.value" />
        </el-select>
        <el-button type="primary" :icon="Plus" style="margin-left: 8px" @click="submitMember">添加成员</el-button>
      </div>
      <el-table :data="members" border>
        <el-table-column label="用户" min-width="140">
          <template #default="{ row }">{{ row.nickname || row.username }}</template>
        </el-table-column>
        <el-table-column label="账号" prop="username" width="120" />
        <el-table-column label="角色" width="170" align="center">
          <template #default="{ row }">
            <el-select :model-value="row.role" size="small" @change="(v) => changeRole(row, v)">
              <el-option v-for="r in roleOptions" :key="r.value" :label="r.label" :value="r.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="danger" :icon="Delete" @click="removeMember(row)">移除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无成员</div>
        </template>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Plus, Edit, Delete, User, View, Box, RefreshRight } from '@element-plus/icons-vue'
import {
  listProjects, addProject, editProject, delProject, archiveProject, unarchiveProject,
  projectMembers, addProjectMember, editProjectMember, delProjectMember
} from '@/api/jira'
import { summaryMembers } from '@/api/work'
import router from '@/router'
import { useUserStore } from '@/stores/modules/user'

const userStore = useUserStore()

const loading = ref(false)
const submitting = ref(false)
const rows = ref([])
const total = ref(0)
const users = ref([])
const open = ref(false)
const title = ref('')
const formRef = ref()
const memberOpen = ref(false)
const currentProject = ref(null)
const members = ref([])
const memberForm = reactive({ userId: undefined, role: 'MEMBER' })

const statusOptions = [
  { label: '启用', value: 'ENABLED' },
  { label: '停用', value: 'DISABLED' },
  { label: '已归档', value: 'ARCHIVED' }
]
const typeOptions = [
  { label: '软件项目', value: 'SOFTWARE' },
  { label: '业务项目', value: 'BUSINESS' },
  { label: '通用项目', value: 'GENERAL' }
]
const roleOptions = [
  { label: '项目管理员', value: 'ADMIN' },
  { label: '普通成员', value: 'MEMBER' },
  { label: '访客(只读)', value: 'GUEST' }
]

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddProject = computed(() => hasPerm('jira:project:add'))
const canEditProject = computed(() => hasPerm('jira:project:edit'))
const canRemoveProject = computed(() => hasPerm('jira:project:remove'))

const queryParams = reactive({ pageNum: 1, pageSize: 10, name: '', projectKey: '', status: '' })
const defaultForm = () => ({
  projectId: undefined,
  projectKey: '',
  name: '',
  type: 'SOFTWARE',
  ownerId: undefined,
  description: ''
})
const form = ref(defaultForm())
const rules = {
  projectKey: [{ required: true, message: '项目键不能为空', trigger: 'blur' }],
  name: [{ required: true, message: '项目名称不能为空', trigger: 'blur' }]
}

function statusLabel(s) {
  return statusOptions.find((o) => o.value === s)?.label || s
}
function statusType(s) {
  return { ENABLED: 'success', DISABLED: 'info', ARCHIVED: 'warning' }[s] || 'info'
}
function typeLabel(t) {
  return typeOptions.find((o) => o.value === t)?.label || t
}

function fetchList() {
  loading.value = true
  listProjects(queryParams)
    .then((res) => {
      rows.value = res.rows || []
      total.value = res.total || 0
    })
    .finally(() => {
      loading.value = false
    })
}
function fetchUsers() {
  summaryMembers().then((res) => {
    users.value = res || []
  })
}
function handleQuery() {
  queryParams.pageNum = 1
  fetchList()
}
function resetQuery() {
  queryParams.name = ''
  queryParams.projectKey = ''
  queryParams.status = ''
  handleQuery()
}
function handleAdd() {
  form.value = defaultForm()
  title.value = '新建项目'
  open.value = true
}
function handleEdit(row) {
  form.value = { ...defaultForm(), ...row }
  title.value = '修改项目'
  open.value = true
}
function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const api = form.value.projectId ? editProject(form.value) : addProject(form.value)
    api
      .then(() => {
        ElMessage.success('操作成功')
        open.value = false
        fetchList()
      })
      .finally(() => {
        submitting.value = false
      })
  })
}
function handleArchive(row) {
  ElMessageBox.confirm(`归档后项目「${row.name}」将变为只读，确认归档？`, '提示', { type: 'warning' }).then(() => {
    archiveProject(row.projectId).then(() => {
      ElMessage.success('已归档')
      fetchList()
    })
  })
}
function handleUnarchive(row) {
  unarchiveProject(row.projectId).then(() => {
    ElMessage.success('已恢复')
    fetchList()
  })
}
function handleDelete(row) {
  ElMessageBox.confirm(`确认删除项目「${row.name}」吗？`, '警告', { type: 'warning' }).then(() => {
    delProject(row.projectId).then(() => {
      ElMessage.success('删除成功')
      fetchList()
    })
  })
}
function openIssues(row) {
  router.push({ path: '/jira/issue', query: { projectId: row.projectId } })
}

/* ---------------------------------- 成员 ---------------------------------- */

function openMembers(row) {
  currentProject.value = row
  memberOpen.value = true
  fetchMembers(row.projectId)
}
function fetchMembers(projectId) {
  projectMembers(projectId).then((res) => {
    members.value = res || []
  })
}
function submitMember() {
  if (!memberForm.userId) {
    ElMessage.warning('请选择用户')
    return
  }
  addProjectMember({ projectId: currentProject.value.projectId, userId: memberForm.userId, role: memberForm.role })
    .then(() => {
      ElMessage.success('已添加')
      memberForm.userId = undefined
      fetchMembers(currentProject.value.projectId)
    })
}
function changeRole(row, role) {
  editProjectMember({ memberId: row.memberId, role }).then(() => {
    ElMessage.success('角色已更新')
    fetchMembers(currentProject.value.projectId)
  })
}
function removeMember(row) {
  ElMessageBox.confirm(`确认将「${row.nickname || row.username}」移出项目？`, '提示', { type: 'warning' }).then(() => {
    delProjectMember(row.memberId).then(() => {
      ElMessage.success('已移除')
      fetchMembers(currentProject.value.projectId)
    })
  })
}

onMounted(() => {
  fetchUsers()
  fetchList()
})
</script>
