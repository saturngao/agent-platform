<template>
  <div class="page-container" v-loading="loading">
    <el-card shadow="never" class="page-card" v-if="space">
      <div class="setting-head">
        <h3>空间设置 - {{ space.name }}</h3>
        <el-button :icon="ArrowLeft" @click="goBack">返回列表</el-button>
      </div>

      <el-divider />

      <el-row :gutter="24">
        <el-col :span="12">
          <h4 class="section-title">基本信息</h4>
          <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
            <el-form-item label="空间键">
              <el-input :model-value="space.spaceKey" disabled />
            </el-form-item>
            <el-form-item label="空间名称" prop="name">
              <el-input v-model="form.name" />
            </el-form-item>
            <el-form-item label="可见性">
              <el-radio-group v-model="form.visibility">
                <el-radio value="PUBLIC">公开（全员可读）</el-radio>
                <el-radio value="PRIVATE">私有（仅成员）</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="关联 JIRA 项目">
              <el-select v-model="form.jiraProjectId" placeholder="可选" clearable filterable style="width: 100%">
                <el-option v-for="p in projects" :key="p.projectId" :label="`${p.name} (${p.projectKey})`" :value="p.projectId" />
              </el-select>
            </el-form-item>
            <el-form-item label="空间描述">
              <el-input v-model="form.description" type="textarea" :rows="3" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="submitting" @click="submitForm">保存设置</el-button>
            </el-form-item>
          </el-form>
          <el-alert v-if="space.jiraProjectKey" type="info" :closable="false" style="margin-top: 4px">
            当前关联 JIRA 项目：{{ space.jiraProjectName }}（{{ space.jiraProjectKey }}），
            <el-link type="primary" @click="gotoJiraProject">跳转到项目</el-link>
          </el-alert>
        </el-col>

        <el-col :span="12">
          <h4 class="section-title">成员管理</h4>
          <div class="table-toolbar">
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
          <div class="member-tip">
            管理员可管理空间与成员；成员可读写页面；访客只读。
          </div>
        </el-col>
      </el-row>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Delete, ArrowLeft } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import {
  getSpaceByKey, editSpace, spaceMembers, addSpaceMember, editSpaceMember, delSpaceMember
} from '@/api/wiki'
import { allProjects } from '@/api/jira'
import { summaryMembers } from '@/api/work'
import router from '@/router'

const route = useRoute()
const loading = ref(false)
const submitting = ref(false)
const space = ref(null)
const members = ref([])
const users = ref([])
const projects = ref([])
const formRef = ref()
const memberForm = reactive({ userId: undefined, role: 'MEMBER' })

const roleOptions = [
  { label: '空间管理员', value: 'ADMIN' },
  { label: '普通成员', value: 'MEMBER' },
  { label: '访客(只读)', value: 'GUEST' }
]

const form = ref({ spaceId: undefined, name: '', visibility: 'PUBLIC', jiraProjectId: undefined, description: '' })
const rules = {
  name: [{ required: true, message: '空间名称不能为空', trigger: 'blur' }]
}

function loadSpace(spaceKey) {
  loading.value = true
  getSpaceByKey(spaceKey)
    .then((res) => {
      space.value = res
      form.value = {
        spaceId: res.spaceId,
        name: res.name,
        visibility: res.visibility,
        jiraProjectId: res.jiraProjectId || undefined,
        description: res.description
      }
      fetchMembers(res.spaceId)
    })
    .finally(() => {
      loading.value = false
    })
}

function fetchMembers(spaceId) {
  spaceMembers(spaceId).then((res) => {
    members.value = res || []
  })
}

function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    editSpace(form.value)
      .then(() => {
        ElMessage.success('保存成功')
        loadSpace(space.value.spaceKey)
      })
      .finally(() => {
        submitting.value = false
      })
  })
}

function submitMember() {
  if (!memberForm.userId) {
    ElMessage.warning('请选择用户')
    return
  }
  addSpaceMember({ spaceId: space.value.spaceId, userId: memberForm.userId, role: memberForm.role })
    .then(() => {
      ElMessage.success('已添加')
      memberForm.userId = undefined
      fetchMembers(space.value.spaceId)
    })
}

function changeRole(row, role) {
  editSpaceMember({ memberId: row.memberId, role }).then(() => {
    ElMessage.success('角色已更新')
    fetchMembers(space.value.spaceId)
  })
}

function removeMember(row) {
  ElMessageBox.confirm(`确认将「${row.nickname || row.username}」移出空间？`, '提示', { type: 'warning' }).then(() => {
    delSpaceMember(row.memberId).then(() => {
      ElMessage.success('已移除')
      fetchMembers(space.value.spaceId)
    })
  })
}

function gotoJiraProject() {
  router.push({ path: '/jira/issue', query: { projectId: space.value.jiraProjectId } })
}

function goBack() {
  router.push('/wiki/space')
}

onMounted(() => {
  const key = route.query.spaceKey
  if (!key) {
    router.replace('/wiki/space')
    return
  }
  loadSpace(key)
  summaryMembers().then((res) => { users.value = res || [] })
  allProjects().then((res) => { projects.value = res || [] }).catch(() => { projects.value = [] })
})
</script>

<style scoped>
.setting-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.setting-head h3 {
  margin: 0;
}
.section-title {
  margin: 0 0 12px;
}
.member-tip {
  color: #909399;
  font-size: 12px;
  margin-top: 8px;
}
</style>
