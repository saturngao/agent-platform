<template>
  <el-drawer
    :model-value="visible"
    title="议题详情"
    size="520px"
    @update:model-value="emit('update:visible', $event)"
  >
    <template v-if="issue">
      <div class="detail-head">
        <div class="detail-key">{{ issue.issueKey }}</div>
        <div class="detail-summary">{{ issue.summary }}</div>
      </div>
      <el-descriptions :column="2" border size="small" class="detail-meta">
        <el-descriptions-item label="类型">{{ issue.issueType }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ issue.status }}</el-descriptions-item>
        <el-descriptions-item label="优先级">{{ issue.priority }}</el-descriptions-item>
        <el-descriptions-item label="严重级别">{{ issue.severity || '-' }}</el-descriptions-item>
        <el-descriptions-item label="负责人">{{ displayName(issue.assigneeId) || '-' }}</el-descriptions-item>
        <el-descriptions-item label="报告人">{{ displayName(issue.reporterId) || '-' }}</el-descriptions-item>
      </el-descriptions>
      <p class="detail-description">{{ issue.description || '暂无描述' }}</p>

      <el-divider content-position="left">关联议题</el-divider>
      <div class="detail-actions">
        <el-button type="primary" size="small" @click="linkDialog = true">新增关联</el-button>
      </div>
      <el-table :data="links" size="small" empty-text="暂无关联">
        <el-table-column prop="linkId" label="ID" width="70" />
        <el-table-column prop="linkType" label="类型" width="110" />
        <el-table-column prop="fromIssueId" label="来源" />
        <el-table-column prop="toIssueId" label="目标" />
      </el-table>
    </template>

    <el-dialog v-model="linkDialog" title="新增关联" append-to-body width="420px">
      <el-form label-width="90px">
        <el-form-item label="目标议题ID">
          <el-input-number v-model="linkForm.toIssueId" :min="1" />
        </el-form-item>
        <el-form-item label="关联类型">
          <el-select v-model="linkForm.linkType">
            <el-option label="relates" value="relates" />
            <el-option label="duplicates" value="duplicates" />
            <el-option label="blocks" value="blocks" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="linkDialog = false">取消</el-button>
        <el-button type="primary" @click="submitLink">确定</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { createLink, listLinks } from '@/api/pm'
import { fetchAllUsers, buildUserNicknameResolver } from '@/views/pm/userOptions'

const props = defineProps({
  visible: Boolean,
  issue: Object,
  users: {
    type: Array,
    default: () => []
  }
})
const emit = defineEmits(['update:visible'])

const localUsers = ref([])
if (!props.users || !props.users.length) {
  // 独立使用时自行拉取用户列表（嵌入页面会注入 users，避免重复请求）
  fetchAllUsers().then((list) => {
    localUsers.value = list
  }).catch(() => {})
}

const resolvedUsers = computed(() => (props.users && props.users.length ? props.users : localUsers.value))

function displayName(userId) {
  return buildUserNicknameResolver(resolvedUsers.value)(userId)
}

const links = ref([])
const linkDialog = ref(false)
const linkForm = ref({ toIssueId: null, linkType: 'relates' })

async function loadLinks() {
  if (!props.issue || !props.issue.issueId) {
    links.value = []
    return
  }
  links.value = await listLinks(props.issue.issueId)
}

watch(
  () => props.visible,
  (visible) => {
    if (visible) {
      linkForm.value = { toIssueId: null, linkType: 'relates' }
      loadLinks()
    }
  }
)

async function submitLink() {
  if (!linkForm.value.toIssueId) {
    ElMessage.warning('请填写目标议题ID')
    return
  }
  await createLink({
    fromIssueId: props.issue.issueId,
    toIssueId: linkForm.value.toIssueId,
    linkType: linkForm.value.linkType
  })
  linkDialog.value = false
  await loadLinks()
  ElMessage.success('关联已创建')
}
</script>

<style scoped>
.detail-head { margin-bottom: 16px; }
.detail-key { color: #409eff; font-weight: 600; }
.detail-summary { font-size: 18px; font-weight: 600; margin-top: 4px; }
.detail-meta { margin-bottom: 12px; }
.detail-description { color: #606266; line-height: 1.7; }
.detail-actions { margin-bottom: 10px; }
</style>
