<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <template #header>
        <div class="card-header">
          <span>发布审核</span>
          <el-tag v-if="auditEnabled" type="warning" size="small">审核开关已开启：发布将进入待审核</el-tag>
          <el-tag v-else type="info" size="small">审核开关关闭：发布直接生效</el-tag>
        </div>
      </template>

      <el-table v-loading="loading" :data="rows" border stripe>
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.bizType === 'WORKFLOW' ? 'primary' : 'success'">
              {{ row.bizType === 'WORKFLOW' ? '工作流' : '智能体' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="名称" prop="name" min-width="160" show-overflow-tooltip />
        <el-table-column label="标识" prop="code" width="140" />
        <el-table-column label="分类" prop="category" width="120">
          <template #default="{ row }">{{ row.category || '—' }}</template>
        </el-table-column>
        <el-table-column label="提交人" prop="submitBy" width="110" />
        <el-table-column label="提交时间" prop="submitTime" width="170" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="success" @click="handleApprove(row)">通过</el-button>
            <el-button size="small" type="danger" @click="openReject(row)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && rows.length === 0" description="暂无待审核项" />
    </el-card>

    <!-- 驳回原因 -->
    <el-dialog v-model="rejectOpen" title="驳回发布" width="480px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="驳回原因">
          <el-input v-model="rejectReason" type="textarea" :rows="4" maxlength="500" show-word-limit
            placeholder="填写驳回原因，创建人将看到此说明" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectOpen = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="handleReject">确定驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listPendingAudits, approveAudit, rejectAudit } from '@/api/publish'

defineOptions({ name: 'PublishAudit' })

const loading = ref(false)
const rows = ref([])
const auditEnabled = ref(false)
const rejectOpen = ref(false)
const rejectReason = ref('')
const submitting = ref(false)
const currentRow = ref(null)

async function fetchList() {
  loading.value = true
  try {
    const res = await listPendingAudits()
    rows.value = res.data || []
  } finally {
    loading.value = false
  }
}

// 审核开关状态来自广场接口（列表响应携带 auditEnabled 字段的场景不可用时默认关闭）
async function detectAuditFlag() {
  try {
    const { listStoreApps } = await import('@/api/publish')
    const res = await listStoreApps({})
    auditEnabled.value = !!(res.data?.auditEnabled)
  } catch (e) {
    auditEnabled.value = false
  }
}

async function handleApprove(row) {
  try {
    await ElMessageBox.confirm(
      `通过后将立即生成发布快照并上架「${row.name}」，确定通过？`,
      '审核通过', { type: 'success', confirmButtonText: '通过', cancelButtonText: '取消' }
    )
    await approveAudit(row.bizType, row.bizId)
    ElMessage.success('已通过并发布')
    fetchList()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.message || '审核操作失败')
  }
}

function openReject(row) {
  currentRow.value = row
  rejectReason.value = ''
  rejectOpen.value = true
}

async function handleReject() {
  if (!rejectReason.value.trim()) {
    ElMessage.warning('请填写驳回原因')
    return
  }
  submitting.value = true
  try {
    await rejectAudit(currentRow.value.bizType, currentRow.value.bizId, rejectReason.value.trim())
    ElMessage.success('已驳回')
    rejectOpen.value = false
    fetchList()
  } finally {
    submitting.value = false
  }
}

onMounted(() => { fetchList(); detectAuditFlag() })
</script>

<style scoped>
.card-header {
  display: flex;
  align-items: center;
  gap: 12px;
}
</style>
