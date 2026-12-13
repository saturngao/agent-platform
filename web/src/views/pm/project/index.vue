<template>
  <div class="pm-page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>项目列表</span>
          <el-button type="primary" size="small" @click="openCreate">新增项目</el-button>
        </div>
      </template>

      <el-table :data="projects" v-loading="loading" size="small" border>
        <el-table-column prop="projectKey" label="标识" width="120" />
        <el-table-column prop="projectName" label="名称" />
        <el-table-column label="负责人" width="110">
          <template #default="{ row }">{{ nickname(row.leadUserId) || '-' }}</template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="110" />
        <el-table-column prop="issueSeq" label="议题序号" width="110" />
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openMember(row)">成员</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.projectId ? '编辑项目' : '新增项目'" width="480px">
      <el-form label-width="90px">
        <el-form-item label="项目标识">
          <el-input v-model="form.projectKey" :disabled="!!form.projectId" placeholder="PROJ" />
        </el-form-item>
        <el-form-item label="项目名称">
          <el-input v-model="form.projectName" placeholder="研发项目" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">确定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="memberVisible" title="添加项目成员" width="420px">
      <el-form label-width="100px">
        <el-form-item label="用户" required>
          <el-select v-model="memberForm.userId" filterable placeholder="选择用户" style="width: 100%">
            <el-option
              v-for="user in users"
              :key="user.userId"
              :label="`${user.userId} ${user.nickname || user.username}`"
              :value="user.userId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="memberForm.role">
            <el-option label="OWNER" value="OWNER" />
            <el-option label="ADMIN" value="ADMIN" />
            <el-option label="MEMBER" value="MEMBER" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="memberVisible = false">取消</el-button>
        <el-button type="primary" @click="submitMember">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { addProject, addProjectMember, editProject, listProjects, removeProject } from '@/api/pm'
import { fetchAllUsers, buildUserNicknameResolver } from '@/views/pm/userOptions'

const loading = ref(false)
const projects = ref([])
const users = ref([])
const dialogVisible = ref(false)
const memberVisible = ref(false)
const form = reactive({ projectId: null, projectKey: '', projectName: '', description: '' })
const memberForm = reactive({ projectId: null, userId: null, role: 'MEMBER' })

function nickname(userId) {
  return buildUserNicknameResolver(users.value)(userId)
}

async function loadUsers() {
  try {
    users.value = await fetchAllUsers()
  } catch {
    users.value = []
  }
}

async function load() {
  loading.value = true
  try {
    projects.value = await listProjects({})
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, { projectId: null, projectKey: '', projectName: '', description: '' })
  dialogVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    projectId: row.projectId,
    projectKey: row.projectKey,
    projectName: row.projectName,
    description: row.description
  })
  dialogVisible.value = true
}

async function submit() {
  if (form.projectId) {
    await editProject({ ...form })
  } else {
    await addProject({ ...form })
  }
  dialogVisible.value = false
  await load()
  ElMessage.success('已保存')
}

async function remove(row) {
  await ElMessageBox.confirm(`确认删除项目 ${row.projectName}？`, '提示', { type: 'warning' })
  await removeProject(row.projectId)
  await load()
}

function openMember(row) {
  Object.assign(memberForm, { projectId: row.projectId, userId: null, role: 'MEMBER' })
  memberVisible.value = true
}

async function submitMember() {
  if (!memberForm.userId) {
    ElMessage.warning('请选择用户')
    return
  }
  await addProjectMember(memberForm.projectId, { userId: memberForm.userId, role: memberForm.role })
  memberVisible.value = false
  ElMessage.success('成员已添加')
}

onMounted(async () => {
  await Promise.all([load(), loadUsers()])
})
</script>

<style scoped>
.card-header { display: flex; align-items: center; justify-content: space-between; }
</style>
