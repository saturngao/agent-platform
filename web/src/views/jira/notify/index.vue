<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <div class="table-toolbar">
        <el-radio-group v-model="readFilter" @change="handleQuery">
          <el-radio-button :value="null">全部</el-radio-button>
          <el-radio-button :value="0">未读</el-radio-button>
          <el-radio-button :value="1">已读</el-radio-button>
        </el-radio-group>
        <el-select v-model="eventType" placeholder="事件类型" clearable style="width: 160px" @change="handleQuery">
          <el-option v-for="t in eventTypes" :key="t.value" :label="t.label" :value="t.value" />
        </el-select>
        <div style="flex: 1"></div>
        <el-button :icon="Setting" @click="openPrefs">邮件偏好</el-button>
        <el-button type="primary" plain :disabled="!unreadCount" @click="markAllRead">全部已读</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" border>
        <el-table-column label="事件" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="eventTypeTag(row.eventType)">{{ eventTypeLabel(row.eventType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link :underline="false" :type="row.readFlag ? 'info' : 'primary'" @click="openNotification(row)">
              {{ row.title }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="内容摘要" prop="content" min-width="300" show-overflow-tooltip />
        <el-table-column label="相关 Issue" width="120" align="center">
          <template #default="{ row }">
            <el-link v-if="row.issueId" type="primary" @click="openNotification(row)">{{ row.issueNo }}</el-link>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-tag v-if="!row.readFlag" size="small" type="danger" effect="plain">未读</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">已读</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="时间" prop="createTime" width="170" />
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-link v-if="!row.readFlag" type="primary" :underline="false" @click="markRead(row)">标记已读</el-link>
            <span v-else>-</span>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        style="margin-top: 14px; justify-content: flex-end"
        @current-change="load"
        @size-change="load"
      />
    </el-card>

    <!-- 邮件偏好 -->
    <el-dialog v-model="prefsOpen" title="邮件通知偏好" width="460px" append-to-body>
      <el-alert
        title="关闭的事件类型只保留站内通知；默认仅「被提及」与「被指派」发送邮件"
        type="info"
        :closable="false"
        style="margin-bottom: 12px"
      />
      <el-checkbox-group v-model="checkedPrefs">
        <el-checkbox v-for="t in eventTypes" :key="t.value" :value="t.value">{{ t.label }}</el-checkbox>
      </el-checkbox-group>
      <template #footer>
        <el-button @click="prefsOpen = false">取消</el-button>
        <el-button type="primary" :loading="prefsSubmitting" @click="savePrefs">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Setting } from '@element-plus/icons-vue'
import {
  listNotifications, readNotifications, readAllNotifications, mailPrefs, saveMailPrefs, notificationUnreadCount
} from '@/api/jira'
import router from '@/router'

const loading = ref(false)
const rows = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const readFilter = ref(null)
const eventType = ref('')
const unreadCount = ref(0)

const eventTypes = [
  { value: 'MENTIONED', label: '被提及' },
  { value: 'ASSIGNED', label: '被指派' },
  { value: 'COMMENTED', label: '收到评论' },
  { value: 'TRANSITIONED', label: '状态变更' },
  { value: 'SPRINT', label: 'Sprint 启动/关闭' },
  { value: 'OVERDUE', label: 'Issue 逾期' }
]

const prefsOpen = ref(false)
const prefsSubmitting = ref(false)
const checkedPrefs = ref([])

function eventTypeLabel(t) {
  return eventTypes.find((x) => x.value === t)?.label || t
}
function eventTypeTag(t) {
  return {
    MENTIONED: 'danger',
    ASSIGNED: 'warning',
    COMMENTED: 'primary',
    TRANSITIONED: 'success',
    SPRINT: 'primary',
    OVERDUE: 'danger'
  }[t] || 'info'
}

function load() {
  loading.value = true
  listNotifications({
    pageNum: pageNum.value,
    pageSize: pageSize.value,
    eventType: eventType.value || undefined,
    readFlag: readFilter.value
  })
    .then((res) => {
      rows.value = res?.rows || []
      total.value = res?.total || 0
    })
    .finally(() => {
      loading.value = false
    })
  refreshUnread()
}

function refreshUnread() {
  notificationUnreadCount()
    .then((res) => {
      unreadCount.value = Number(res) || 0
    })
    .catch(() => { /* 静默 */ })
}

function handleQuery() {
  pageNum.value = 1
  load()
}

/** 打开通知：标记已读并跳转相关 Issue 详情 */
function openNotification(row) {
  if (!row.readFlag) {
    markRead(row, false)
  }
  if (row.issueId) {
    router.push(`/jira/issue/detail/${row.issueId}`)
  }
}

function markRead(row, tip = true) {
  readNotifications([row.notificationId])
    .then(() => {
      row.readFlag = 1
      refreshUnread()
      if (tip) ElMessage.success('已标记为已读')
    })
    .catch(() => { /* 拦截器已提示 */ })
}

function markAllRead() {
  readAllNotifications()
    .then(() => {
      ElMessage.success('已全部标记为已读')
      load()
    })
    .catch(() => { /* 拦截器已提示 */ })
}

function openPrefs() {
  mailPrefs()
    .then((res) => {
      checkedPrefs.value = res?.eventTypes || []
      prefsOpen.value = true
    })
    .catch(() => { /* 拦截器已提示 */ })
}

function savePrefs() {
  prefsSubmitting.value = true
  saveMailPrefs(checkedPrefs.value)
    .then(() => {
      ElMessage.success('偏好已保存')
      prefsOpen.value = false
    })
    .finally(() => {
      prefsSubmitting.value = false
    })
}

onMounted(load)
</script>

<style scoped>
</style>
