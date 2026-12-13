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
          <el-button size="small" type="success" :icon="Position" @click="openTransition">转迁</el-button>
          <el-button size="small" :icon="Edit" @click="openEdit">编辑</el-button>
          <el-button size="small" :type="watching ? 'warning' : 'primary'" plain @click="toggleWatch">
            {{ watching ? '已关注' : '关注' }}
          </el-button>
          <el-popover placement="bottom" :width="220" trigger="hover">
            <template #reference>
              <el-tag size="small" type="info" style="cursor: pointer">关注者 {{ watchers.length }}</el-tag>
            </template>
            <div class="watcher-list">
              <div v-for="w in watchers" :key="w.userId" class="watcher-item">
                {{ w.nickname || w.userName || w.userId }}
              </div>
              <div v-if="!watchers.length" class="watcher-item" style="color: #909399">暂无关注者</div>
            </div>
          </el-popover>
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

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">变更历史（{{ histories.length }}）</h4>
          <el-timeline v-if="histories.length" style="padding-left: 4px">
            <el-timeline-item
              v-for="h in histories"
              :key="h.historyId"
              :timestamp="`${h.operator || '-'} · ${h.createTime || ''} · ${h.sourceLabel || h.source}`"
              placement="top"
            >
              <span class="history-field">{{ h.fieldName }}</span>
              <span class="history-change">
                <span class="history-old">{{ h.oldValue || '空' }}</span>
                →
                <span class="history-new">{{ h.newValue || '空' }}</span>
              </span>
            </el-timeline-item>
          </el-timeline>
          <div v-else class="empty-tip">暂无变更历史</div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">评论（{{ comments.length }}）</h4>
          <div v-if="canAddComment" class="comment-input">
            <el-input
              v-model="newComment"
              type="textarea"
              :rows="3"
              placeholder="支持 Markdown，@用户名 可提及并通知对方"
            />
            <div class="comment-input-actions">
              <el-button type="primary" size="small" :loading="commentSubmitting" :disabled="!newComment.trim()" @click="submitComment">
                发表评论
              </el-button>
            </div>
          </div>
          <div v-for="c in comments" :key="c.commentId" class="comment-item">
            <div class="comment-meta">
              <span class="comment-author">{{ c.authorName || c.createBy || '-' }}</span>
              <span class="comment-time">{{ c.createTime }}</span>
              <el-tag v-if="c.editedFlag" size="small" type="info" effect="plain">已编辑</el-tag>
              <span v-if="isOwnComment(c)" class="comment-actions">
                <el-link type="primary" :underline="false" @click="startEditComment(c)">编辑</el-link>
                <el-link type="danger" :underline="false" style="margin-left: 8px" @click="removeComment(c)">删除</el-link>
              </span>
            </div>
            <template v-if="editingCommentId === c.commentId">
              <el-input v-model="editingContent" type="textarea" :rows="3" />
              <div class="comment-input-actions">
                <el-button size="small" @click="cancelEditComment">取消</el-button>
                <el-button type="primary" size="small" :loading="commentSubmitting" @click="saveEditComment(c)">保存</el-button>
              </div>
            </template>
            <div v-else class="md-content comment-content" v-html="renderComment(c.content)"></div>
          </div>
          <div v-if="!comments.length" class="empty-tip">暂无评论</div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">附件（{{ attachments.length }}）</h4>
          <div class="table-toolbar">
            <el-upload
              :show-file-list="false"
              :http-request="doUpload"
              multiple
            >
              <el-button size="small" :loading="uploading">上传附件</el-button>
            </el-upload>
            <span class="attach-limit">单文件 ≤ 60MB，单次合计 ≤ 120MB</span>
          </div>
          <el-table :data="attachments" border size="small">
            <el-table-column label="文件名" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <el-link type="primary" @click="download(row)">{{ row.fileName }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="100" align="center">
              <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column label="类型" prop="contentType" width="130" show-overflow-tooltip />
            <el-table-column label="上传人" prop="uploaderName" width="100" />
            <el-table-column label="上传时间" prop="createTime" width="170" />
            <el-table-column v-if="canRemoveAttachment" label="操作" width="70" align="center">
              <template #default="{ row }">
                <el-link type="danger" :underline="false" @click="removeAttachment(row)">删除</el-link>
              </template>
            </el-table-column>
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

    <!-- 转迁（按当前状态查可用转迁、补填必填字段后提交） -->
    <TransitionDialog v-model="transitionOpen" :issue="issue" @done="loadIssue(issue.issueId)" />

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
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, ArrowLeft, Position } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import MarkdownIt from 'markdown-it'
import {
  getIssue, editIssue, issueOptions, fieldForm, issueHistory,
  listComments, addComment, editComment, delComment,
  listAttachments, uploadAttachments, downloadAttachment, delAttachment,
  issueWatchers, watchIssue, unwatchIssue
} from '@/api/jira'
import { projectMembers } from '@/api/jira'
import CustomFieldItems from '@/views/jira/issue/components/CustomFieldItems.vue'
import TransitionDialog from '@/views/jira/issue/components/TransitionDialog.vue'
import { useUserStore } from '@/stores/modules/user'
import router from '@/router'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const submitting = ref(false)
const issue = ref(null)
const editOpen = ref(false)
const formRef = ref()
const options = reactive({ types: [], statuses: [], labels: [], epics: [], components: [] })
const memberOptions = ref([])

/* ------------------------------ 关注者 ------------------------------ */
const watchers = ref([])
const watching = ref(false)

/* ------------------------------ 评论 ------------------------------ */
const comments = ref([])
const newComment = ref('')
const commentSubmitting = ref(false)
const editingCommentId = ref(null)
const editingContent = ref('')

/* ------------------------------ 附件 ------------------------------ */
const attachments = ref([])
const uploading = ref(false)

/* ------------------------------ 转迁 / 变更历史 ------------------------------ */
const transitionOpen = ref(false)
const histories = ref([])

function openTransition() {
  transitionOpen.value = true
}

function loadHistory(issueId) {
  issueHistory(issueId)
    .then((res) => { histories.value = res || [] })
    .catch(() => { histories.value = [] })
}

const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

/** 评论 Markdown 渲染 + @提及高亮（markdown-it 已转义输入 HTML，输出后高亮安全） */
function renderComment(content) {
  const src = content || ''
  const html = src ? md.render(src) : ''
  return html.replace(/@([A-Za-z0-9_\-\u4e00-\u9fa5]+)/g, '<span class="jira-mention">@$1</span>')
}

const renderedDescription = computed(() => {
  const src = issue.value?.description || ''
  return src ? md.render(src) : '<div class="empty-tip">暂无描述</div>'
})

function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddComment = computed(() => hasPerm('jira:comment:add'))
const canRemoveAttachment = computed(() => hasPerm('jira:attachment:remove'))

function isOwnComment(c) {
  const name = userStore.username
  return !!name && c.createBy === name
}

const priorityOptions = [
  { label: '最高', value: 'HIGHEST' },
  { label: '高', value: 'HIGH' },
  { label: '中', value: 'MEDIUM' },
  { label: '低', value: 'LOW' },
  { label: '最低', value: 'LOWEST' }
]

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
      loadCollab(res.issueId)
      loadHistory(res.issueId)
    })
    .finally(() => {
      loading.value = false
    })
}

/** 加载协作数据：关注者 / 评论 / 附件 */
function loadCollab(issueId) {
  if (!issueId) return
  issueWatchers(issueId)
    .then((res) => {
      watchers.value = res?.watchers || []
      watching.value = !!res?.watching
    })
    .catch(() => { /* 忽略 */ })
  loadComments(issueId)
  listAttachments(issueId)
    .then((res) => {
      attachments.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function loadComments(issueId) {
  listComments(issueId)
    .then((res) => {
      comments.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function toggleWatch() {
  const issueId = issue.value?.issueId
  if (!issueId) return
  const action = watching.value ? unwatchIssue(issueId) : watchIssue(issueId)
  action
    .then(() => {
      ElMessage.success(watching.value ? '已取消关注' : '已关注')
      issueWatchers(issueId).then((res) => {
        watchers.value = res?.watchers || []
        watching.value = !!res?.watching
      })
    })
    .catch(() => { /* 拦截器已提示 */ })
}

/* ------------------------------ 评论操作 ------------------------------ */

function submitComment() {
  const issueId = issue.value?.issueId
  const content = newComment.value.trim()
  if (!issueId || !content) return
  commentSubmitting.value = true
  addComment({ issueId, content })
    .then(() => {
      newComment.value = ''
      loadComments(issueId)
    })
    .finally(() => {
      commentSubmitting.value = false
    })
}

function startEditComment(c) {
  editingCommentId.value = c.commentId
  editingContent.value = c.content
}
function cancelEditComment() {
  editingCommentId.value = null
  editingContent.value = ''
}
function saveEditComment(c) {
  const content = editingContent.value.trim()
  if (!content) {
    ElMessage.warning('评论内容不能为空')
    return
  }
  commentSubmitting.value = true
  editComment({ commentId: c.commentId, content })
    .then(() => {
      cancelEditComment()
      loadComments(issue.value.issueId)
    })
    .finally(() => {
      commentSubmitting.value = false
    })
}
function removeComment(c) {
  ElMessageBox.confirm(`确定删除该评论？`, '提示', { type: 'warning' })
    .then(() => delComment(c.commentId))
    .then(() => {
      ElMessage.success('已删除')
      loadComments(issue.value.issueId)
    })
    .catch(() => { /* 取消 */ })
}

/* ------------------------------ 附件操作 ------------------------------ */

function doUpload(option) {
  const issueId = issue.value?.issueId
  if (!issueId) return Promise.reject(new Error('Issue 未加载'))
  uploading.value = true
  return uploadAttachments(issueId, [option.file])
    .then(() => {
      ElMessage.success('上传成功')
      return listAttachments(issueId).then((res) => {
        attachments.value = res || []
      })
    })
    .finally(() => {
      uploading.value = false
    })
}

async function download(row) {
  try {
    const res = await downloadAttachment(row.attachmentId)
    const blob = res?.data instanceof Blob ? res.data : new Blob([res])
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.fileName || 'attachment'
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    /* 拦截器已提示 */
  }
}

function removeAttachment(row) {
  ElMessageBox.confirm(`确定删除附件「${row.fileName}」？`, '提示', { type: 'warning' })
    .then(() => delAttachment(row.attachmentId))
    .then(() => {
      ElMessage.success('已删除')
      return listAttachments(issue.value.issueId)
    })
    .then((res) => {
      attachments.value = res || []
    })
    .catch(() => { /* 取消 */ })
}

function formatSize(size) {
  if (size == null) return '-'
  if (size < 1024) return size + ' B'
  if (size < 1024 * 1024) return (size / 1024).toFixed(1) + ' KB'
  return (size / 1024 / 1024).toFixed(2) + ' MB'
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

/* ------------------------------ 协作区样式 ------------------------------ */
.watcher-list {
  max-height: 240px;
  overflow: auto;
}
.watcher-item {
  padding: 4px 0;
  border-bottom: 1px dashed #ebeef5;
}
.watcher-item:last-child {
  border-bottom: none;
}
.comment-input-actions {
  margin-top: 8px;
  text-align: right;
}
.comment-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  margin-bottom: 10px;
}
.comment-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: #909399;
  margin-bottom: 4px;
}
.comment-author {
  color: #303133;
  font-weight: 600;
}
.comment-actions {
  margin-left: auto;
}
.comment-content {
  background: #fafafa;
}
.empty-tip {
  color: #909399;
  font-size: 13px;
  padding: 8px 0;
}
.attach-limit {
  color: #909399;
  font-size: 12px;
  margin-left: 12px;
}
.jira-mention {
  color: #409eff;
  background: #ecf5ff;
  border-radius: 3px;
  padding: 0 4px;
}

/* ------------------------------ 变更历史样式 ------------------------------ */
.history-field {
  font-weight: 600;
  margin-right: 8px;
  color: #303133;
}
.history-change {
  color: #606266;
  font-size: 13px;
}
.history-old {
  color: #909399;
  text-decoration: line-through;
  margin-right: 4px;
}
.history-new {
  color: #409eff;
  margin-left: 4px;
}
</style>
