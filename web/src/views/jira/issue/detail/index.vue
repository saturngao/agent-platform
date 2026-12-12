<template>
  <div class="page-container" v-loading="loading">
    <el-card shadow="never" class="page-card" v-if="issue">
      <div class="issue-header">
        <div class="issue-title">
          <el-tag size="small" :type="typeTagType(issue.typeName)" style="margin-right: 8px">{{ issue.typeName }}</el-tag>
          <span style="font-weight: 600; font-size: 16px">{{ issue.title }}</span>
        </div>
        <div class="issue-no">{{ issue.issueNo }}</div>
        <div class="table-toolbar" style="margin-top: 4px">
          <el-button size="small" :icon="Edit" @click="openEdit">编辑</el-button>
          <el-button size="small" :icon="ArrowLeft" @click="goBack">返回列表</el-button>
        </div>
      </div>

      <el-divider style="margin: 12px 0" />

      <el-row :gutter="24">
        <el-col :span="16">
          <h4 class="section-title">描述</h4>
          <div class="md-content" v-html="renderedDescription"></div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">子任务（{{ (issue.children || []).length }}）</h4>
          <el-table :data="issue.children || []" border size="small">
            <el-table-column label="编号" width="110" align="center">
              <template #default="{ row }">
                <el-link type="primary" @click="loadIssue(row.issueId)">{{ row.issueNo }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="标题" prop="title" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="categoryType(row.statusCategory)">{{ row.statusName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="经办人" prop="assigneeName" width="100" />
          </el-table>
        </el-col>

        <el-col :span="8">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="状态">
              <el-tag size="small" :type="categoryType(issue.statusCategory)">{{ issue.statusName }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="优先级">
              <el-tag size="small" :type="priorityType(issue.priority)">{{ priorityLabel(issue.priority) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="经办人">{{ issue.assigneeName || '未指派' }}</el-descriptions-item>
            <el-descriptions-item label="报告人">{{ issue.reporterName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="所属项目">{{ issue.projectName }}</el-descriptions-item>
            <el-descriptions-item label="Epic">{{ issue.epicName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="组件">{{ issue.componentName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="标签">{{ issue.labelNames || '-' }}</el-descriptions-item>
            <el-descriptions-item label="开始日期">{{ issue.startDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="截止日期">{{ issue.dueDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="预估工时">{{ issue.estimateHours != null ? issue.estimateHours + ' h' : '-' }}</el-descriptions-item>
            <el-descriptions-item label="剩余工时">{{ issue.remainingHours != null ? issue.remainingHours + ' h' : '-' }}</el-descriptions-item>
            <el-descriptions-item v-for="fv in issue.fieldValues || []" :key="fv.fieldId" :label="fv.name">
              {{ fv.display || fv.value || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ issue.createTime || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-col>
      </el-row>
    </el-card>

    <el-dialog v-model="editOpen" :title="`编辑 ${issue?.issueNo || ''}`" width="680px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="优先级">
              <el-select v-model="form.priority" style="width: 100%">
                <el-option v-for="p in priorityOptions" :key="p.value" :label="p.label" :value="p.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-select v-model="form.statusId" style="width: 100%">
                <el-option v-for="s in options.statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="经办人">
              <el-select v-model="form.assigneeId" placeholder="未指派" clearable filterable style="width: 100%">
                <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="截止日期">
              <el-date-picker v-model="form.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="描述">
              <el-input v-model="form.description" type="textarea" :rows="5" />
            </el-form-item>
          </el-col>
          <CustomFieldItems :fields="customFields" :values="form.customValues" :members="memberOptions" />
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="editOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Edit, ArrowLeft } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import MarkdownIt from 'markdown-it'
import { getIssue, editIssue, issueOptions, fieldForm } from '@/api/jira'
import { projectMembers } from '@/api/jira'
import CustomFieldItems from '@/views/jira/issue/components/CustomFieldItems.vue'
import router from '@/router'

const route = useRoute()
const loading = ref(false)
const submitting = ref(false)
const issue = ref(null)
const editOpen = ref(false)
const formRef = ref()
const options = reactive({ types: [], statuses: [], labels: [], epics: [], components: [] })
const memberOptions = ref([])

const priorityOptions = [
  { label: '最高', value: 'HIGHEST' },
  { label: '高', value: 'HIGH' },
  { label: '中', value: 'MEDIUM' },
  { label: '低', value: 'LOW' },
  { label: '最低', value: 'LOWEST' }
]

const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

const renderedDescription = computed(() => {
  const src = issue.value?.description || ''
  return src ? md.render(src) : '<div class="empty-tip">暂无描述</div>'
})

const defaultForm = () => ({
  issueId: undefined,
  title: '',
  description: '',
  priority: 'MEDIUM',
  statusId: undefined,
  assigneeId: undefined,
  dueDate: null,
  customValues: {}
})
const form = ref(defaultForm())
const rules = { title: [{ required: true, message: '标题不能为空', trigger: 'blur' }] }

// 自定义字段：表单字段定义 + 回显值
const customFields = ref([])

function priorityLabel(p) {
  return priorityOptions.find((o) => o.value === p)?.label || p || '中'
}
function priorityType(p) {
  return { HIGHEST: 'danger', HIGH: 'warning', MEDIUM: 'primary', LOW: 'info', LOWEST: 'info' }[p] || 'primary'
}
function typeTagType(name) {
  return { 缺陷: 'danger', 任务: 'info', 故事: 'primary', 史诗: 'warning' }[name] || 'info'
}
function categoryType(c) {
  return { TODO: 'info', DOING: 'primary', DONE: 'success' }[c] || 'info'
}

function loadIssue(issueId) {
  loading.value = true
  getIssue(issueId)
    .then((res) => {
      issue.value = res
      fetchOptions(res.projectId)
    })
    .finally(() => {
      loading.value = false
    })
}
function fetchOptions(projectId) {
  if (!projectId) return
  issueOptions(projectId)
    .then((res) => {
      Object.assign(options, {
        types: res?.types || [],
        statuses: res?.statuses || [],
        labels: res?.labels || [],
        epics: res?.epics || [],
        components: res?.components || []
      })
    })
    .catch(() => { /* 忽略 */ })
  projectMembers(projectId)
    .then((res) => {
      memberOptions.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}
function openEdit() {
  form.value = {
    issueId: issue.value.issueId,
    title: issue.value.title,
    description: issue.value.description,
    priority: issue.value.priority,
    statusId: issue.value.statusId,
    assigneeId: issue.value.assigneeId,
    dueDate: issue.value.dueDate,
    customValues: {}
  }
  editOpen.value = true
  loadCustomFields(issue.value.projectId, issue.value.issueTypeId, issue.value.fieldValues)
}

/** 加载编辑表单的自定义字段并回显已有值 */
function loadCustomFields(projectId, issueTypeId, existing) {
  customFields.value = []
  if (!projectId || !issueTypeId) {
    form.value.customValues = {}
    return
  }
  fieldForm(projectId, issueTypeId)
    .then((res) => {
      const fields = res || []
      customFields.value = fields
      const values = {}
      for (const f of fields) {
        const existingItem = existing?.find((v) => v.fieldId === f.fieldId)
        const raw = existingItem ? existingItem.value : ''
        if (f.fieldType === 'MULTI_SELECT') {
          values[f.fieldId] = (raw || '').split(',').map((s) => s.trim()).filter(Boolean)
        } else if (f.fieldType === 'NUMBER') {
          const n = raw === '' || raw == null ? undefined : Number(raw)
          values[f.fieldId] = Number.isNaN(n) ? raw : n
        } else {
          values[f.fieldId] = raw || ''
        }
      }
      form.value.customValues = values
    })
    .catch(() => {
      customFields.value = []
      form.value.customValues = {}
    })
}

/** 序列化自定义字段值提交 */
function serializeFieldValues() {
  return customFields.value.map((f) => {
    const v = form.value.customValues?.[f.fieldId]
    let value = ''
    if (f.fieldType === 'MULTI_SELECT') {
      value = Array.isArray(v) ? v.join(',') : ''
    } else {
      value = v == null ? '' : String(v)
    }
    return { fieldId: f.fieldId, value }
  })
}

function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = { ...form.value, fieldValues: serializeFieldValues() }
    delete data.customValues
    editIssue(data)
      .then(() => {
        ElMessage.success('已保存')
        editOpen.value = false
        loadIssue(issue.value.issueId)
      })
      .finally(() => {
        submitting.value = false
      })
  })
}
function goBack() {
  router.push({ path: '/jira/issue', query: issue.value ? { projectId: issue.value.projectId } : {} })
}

onMounted(() => {
  loadIssue(route.params.issueId)
})
watch(
  () => route.params.issueId,
  (id) => {
    if (id && route.path.startsWith('/jira/issue/detail')) loadIssue(id)
  }
)
</script>

<style scoped>
.issue-header {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.issue-no {
  color: #909399;
  font-size: 13px;
}
.section-title {
  margin: 8px 0;
  color: #303133;
}
.md-content {
  padding: 12px;
  background: #fafafa;
  border-radius: 4px;
  min-height: 60px;
  line-height: 1.7;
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
</style>
