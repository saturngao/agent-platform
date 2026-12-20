<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" :model="queryParams" class="search-form" @submit.prevent>
        <el-form-item label="空间名称">
          <el-input v-model="queryParams.name" placeholder="请输入" clearable style="width: 180px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-select v-model="queryParams.visibility" placeholder="全部" clearable style="width: 130px">
            <el-option label="公开" value="PUBLIC" />
            <el-option label="私有" value="PRIVATE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleQuery">搜索</el-button>
          <el-button :icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="table-toolbar">
        <el-button v-if="canAddSpace" type="primary" :icon="Plus" @click="handleAdd">创建空间</el-button>
        <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
      </div>

      <div v-loading="loading" class="space-grid">
        <el-card v-for="s in rows" :key="s.spaceId" shadow="hover" class="space-card" @click="openSpace(s)">
          <div class="space-card-head">
            <el-icon :size="28" class="space-icon"><Collection /></el-icon>
            <div class="space-card-title">
              <span class="space-name">{{ s.name }}</span>
              <el-tag size="small" :type="s.visibility === 'PUBLIC' ? 'success' : 'info'" style="margin-left: 8px">
                {{ s.visibility === 'PUBLIC' ? '公开' : '私有' }}
              </el-tag>
              <el-tag v-if="s.myRole" size="small" type="warning" style="margin-left: 4px">{{ roleLabel(s.myRole) }}</el-tag>
            </div>
            <el-tag size="small">{{ s.spaceKey }}</el-tag>
          </div>
          <div class="space-desc">{{ s.description || '暂无描述' }}</div>
          <div class="space-card-foot">
            <span>{{ s.pageCount ?? 0 }} 个页面 · {{ s.memberCount ?? 0 }} 位成员</span>
            <span v-if="s.jiraProjectKey" class="space-jira">
              <el-divider direction="vertical" />关联 JIRA：{{ s.jiraProjectKey }}
            </span>
          </div>
          <div class="space-card-actions" @click.stop>
            <el-button link type="primary" :icon="View" @click="openSpace(s)">进入空间</el-button>
            <el-button v-if="canAdminSpace(s)" link type="primary" :icon="Setting" @click="openSetting(s)">设置</el-button>
            <el-button v-if="canRemoveSpace && canAdminSpace(s)" link type="danger" :icon="Delete" @click="handleDelete(s)">删除</el-button>
          </div>
        </el-card>
        <div v-if="!loading && !rows.length" class="empty-tip">暂无知识空间</div>
      </div>

      <div class="pagination-container">
        <el-pagination
          v-model:current-page="queryParams.pageNum"
          v-model:page-size="queryParams.pageSize"
          :page-sizes="[9, 18, 36]"
          :total="total"
          layout="total, sizes, prev, pager, next"
          @size-change="fetchList"
          @current-change="fetchList"
        />
      </div>
    </el-card>

    <el-dialog v-model="open" :title="title" width="620px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="空间键" prop="spaceKey">
          <el-input v-model="form.spaceKey" placeholder="字母数字 2-16，如 DEV" :disabled="!!form.spaceId" />
        </el-form-item>
        <el-form-item label="空间名称" prop="name">
          <el-input v-model="form.name" placeholder="如 研发知识库" />
        </el-form-item>
        <el-form-item label="可见性">
          <el-radio-group v-model="form.visibility">
            <el-radio value="PUBLIC">公开（全员可读）</el-radio>
            <el-radio value="PRIVATE">私有（仅成员）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="!form.spaceId" label="关联 JIRA 项目">
          <el-select v-model="form.jiraProjectId" placeholder="可选；一个项目至多被一个空间关联" clearable filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.name} (${p.projectKey})`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item label="空间描述">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="open = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Plus, View, Delete, Setting, Collection } from '@element-plus/icons-vue'
import { listSpaces, addSpace, editSpace, delSpace } from '@/api/wiki'
import { allProjects } from '@/api/jira'
import router from '@/router'
import { useUserStore } from '@/stores/modules/user'

const userStore = useUserStore()

const loading = ref(false)
const submitting = ref(false)
const rows = ref([])
const total = ref(0)
const projects = ref([])
const open = ref(false)
const title = ref('')
const formRef = ref()

const queryParams = reactive({ pageNum: 1, pageSize: 9, name: '', visibility: '' })
const defaultForm = () => ({
  spaceId: undefined,
  spaceKey: '',
  name: '',
  visibility: 'PUBLIC',
  jiraProjectId: undefined,
  description: ''
})
const form = ref(defaultForm())
const rules = {
  spaceKey: [{ required: true, message: '空间键不能为空', trigger: 'blur' }],
  name: [{ required: true, message: '空间名称不能为空', trigger: 'blur' }]
}

function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddSpace = computed(() => hasPerm('wiki:space:add'))
const canRemoveSpace = computed(() => hasPerm('wiki:space:remove'))

/** 空间管理员或超管可进入设置 */
function canAdminSpace(s) {
  return userStore.roles?.includes('admin') || s.myRole === 'ADMIN'
}

function roleLabel(role) {
  return { ADMIN: '管理员', MEMBER: '成员', GUEST: '访客' }[role] || role
}

function fetchList() {
  loading.value = true
  listSpaces(queryParams)
    .then((res) => {
      rows.value = res.rows || []
      total.value = res.total || 0
    })
    .finally(() => {
      loading.value = false
    })
}

function fetchProjects() {
  allProjects().then((res) => {
    projects.value = res || []
  }).catch(() => { projects.value = [] })
}

function handleQuery() {
  queryParams.pageNum = 1
  fetchList()
}
function resetQuery() {
  queryParams.name = ''
  queryParams.visibility = ''
  handleQuery()
}
function handleAdd() {
  form.value = defaultForm()
  title.value = '创建空间'
  open.value = true
}
function handleEdit(s) {
  form.value = {
    spaceId: s.spaceId,
    spaceKey: s.spaceKey,
    name: s.name,
    visibility: s.visibility,
    jiraProjectId: s.jiraProjectId || undefined,
    description: s.description
  }
  title.value = '编辑空间'
  open.value = true
}
function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = { ...form.value }
    if (data.spaceId) {
      delete data.spaceKey // 键不可修改
    }
    const api = data.spaceId ? editSpace(data) : addSpace(data)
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
function handleDelete(s) {
  ElMessageBox.confirm(
    `删除空间「${s.name}」将级联删除其全部页面、版本与附件记录，确认删除？`,
    '警告',
    { type: 'warning' }
  ).then(() => {
    delSpace(s.spaceId).then(() => {
      ElMessage.success('删除成功')
      fetchList()
    })
  })
}

/** 进入空间：跳到首页（或空间页面视图） */
function openSpace(s) {
  router.push(`/wiki/page/${s.spaceKey}`)
}

/** 空间设置（隐藏路由经菜单 component 注入，这里用 query 传 spaceKey） */
function openSetting(s) {
  router.push({ path: '/wiki/setting', query: { spaceKey: s.spaceKey } })
}

onMounted(() => {
  fetchList()
  fetchProjects()
})
</script>

<style scoped>
.space-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
  min-height: 120px;
}
.space-card {
  cursor: pointer;
}
.space-card-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.space-icon {
  color: #409eff;
  flex-shrink: 0;
}
.space-card-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}
.space-name {
  font-weight: 600;
  font-size: 15px;
}
.space-desc {
  color: #909399;
  font-size: 13px;
  margin: 10px 0;
  min-height: 36px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.space-card-foot {
  color: #909399;
  font-size: 12px;
}
.space-jira {
  color: #e6a23c;
}
.space-card-actions {
  margin-top: 10px;
  border-top: 1px solid #f0f0f0;
  padding-top: 8px;
}
</style>
