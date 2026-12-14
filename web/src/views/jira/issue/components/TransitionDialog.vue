<template>
  <el-dialog v-model="visible" title="状态转迁" width="560px" append-to-body destroy-on-close @open="load">
    <div v-loading="loading">
      <el-empty v-if="!loading && !transitions.length" description="当前状态没有可用转迁" :image-size="80" />
      <el-form v-if="transitions.length" label-width="90px">
        <el-form-item label="转迁">
          <el-select v-model="selectedTransitionId" style="width: 100%" placeholder="选择转迁规则">
            <el-option
              v-for="t in transitions"
              :key="t.transitionId"
              :label="`${t.name || '转迁'} → ${t.toStatusName}`"
              :value="t.transitionId"
            />
          </el-select>
        </el-form-item>
        <el-alert
          v-if="current && current.requiredFieldList && current.requiredFieldList.length"
          type="warning"
          :closable="false"
          show-icon
          :title="'必填字段：' + current.requiredFieldList.map(fieldLabel).join('、')"
          style="margin-bottom: 12px"
        />
        <!-- 必填字段补填（未填将提交被拒） -->
        <template v-if="current">
          <el-form-item
            v-for="key in current.requiredFieldList || []"
            :key="key"
            :label="fieldLabel(key)"
          >
            <el-select v-if="key === 'assignee_id'" v-model="extra[key]" placeholder="选择经办人" clearable filterable style="width: 100%">
              <el-option v-for="m in members" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
            </el-select>
            <el-select v-else-if="key === 'priority'" v-model="extra[key]" style="width: 100%">
              <el-option v-for="p in priorityOptions" :key="p.value" :label="p.label" :value="p.value" />
            </el-select>
            <el-date-picker v-else-if="key === 'due_date' || key === 'start_date'" v-model="extra[key]" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            <el-input-number v-else-if="key === 'estimate_hours'" v-model="extra[key]" :min="0" :step="0.5" :precision="1" style="width: 100%" />
            <el-input v-else-if="key === 'description'" v-model="extra[key]" type="textarea" :rows="2" />
            <el-input v-else v-model="extra[key]" :placeholder="fieldLabel(key)" />
          </el-form-item>
        </template>
      </el-form>
    </div>
    <template #footer>
      <el-button @click="visible = false">取 消</el-button>
      <el-button type="primary" :loading="submitting" :disabled="!selectedTransitionId" @click="submit">转 迁</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { availableTransitions, executeTransition, projectMembers } from '@/api/jira'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  issue: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'done'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

const loading = ref(false)
const submitting = ref(false)
const transitions = ref([])
const selectedTransitionId = ref(undefined)
const extra = ref({})
const members = ref([])

const priorityOptions = [
  { label: '最高', value: 'HIGHEST' },
  { label: '高', value: 'HIGH' },
  { label: '中', value: 'MEDIUM' },
  { label: '低', value: 'LOW' },
  { label: '最低', value: 'LOWEST' }
]

const FIELD_LABELS = {
  assignee_id: '经办人',
  priority: '优先级',
  title: '标题',
  description: '描述',
  due_date: '截止日期',
  start_date: '开始日期',
  estimate_hours: '预估工时',
  label_ids: '标签',
  component_id: '组件',
  epic_id: 'Epic',
  sprint_id: 'Sprint',
  fix_version_ids: '修复版本',
  affected_version_ids: '影响版本'
}

function fieldLabel(key) {
  return FIELD_LABELS[key] || key
}

const current = computed(() => transitions.value.find((t) => t.transitionId === selectedTransitionId.value))

watch(selectedTransitionId, () => { extra.value = {} })

function load() {
  transitions.value = []
  selectedTransitionId.value = undefined
  extra.value = {}
  if (!props.issue?.issueId) return
  loading.value = true
  availableTransitions(props.issue.issueId)
    .then((res) => {
      transitions.value = res || []
      if (transitions.value.length) selectedTransitionId.value = transitions.value[0].transitionId
    })
    .finally(() => { loading.value = false })
  if (props.issue.projectId) {
    projectMembers(props.issue.projectId)
      .then((res) => { members.value = res || [] })
      .catch(() => { members.value = [] })
  }
}

function submit() {
  const t = current.value
  if (!t || !props.issue?.issueId) return
  const data = { issueId: props.issue.issueId, statusId: t.toStatusId, ...extra.value }
  submitting.value = true
  executeTransition(data)
    .then(() => {
      ElMessage.success('转迁成功')
      visible.value = false
      emit('done')
    })
    // 校验链失败（必填缺失/角色/条件）由 http 拦截器回弹提示
    .finally(() => { submitting.value = false })
}
</script>
