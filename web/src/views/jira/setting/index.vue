<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="选择项目（绑定与选项的项目上下文）" filterable style="width: 260px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Plus" type="primary" @click="openAdd">新建字段</el-button>
          <el-button :icon="Refresh" @click="fetchFields">刷新</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="rows" border>
        <el-table-column label="字段键" prop="fieldKey" width="150" />
        <el-table-column label="名称" prop="name" width="150" />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ typeLabel(row.fieldType) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="选项" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="isSelect(row)">{{ (row.options || []).map((o) => o.value).join(' / ') || '-' }}</span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="绑定类型" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <template v-if="projectId">
              <el-tag v-for="t in boundTypeNames(row)" :key="t" size="small" type="info" style="margin-right: 4px">{{ t }}</el-tag>
              <span v-if="!boundTypeNames(row).length">-</span>
            </template>
            <span v-else style="color: #909399">选择项目后显示</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" :active-value="1" :inactive-value="0" @change="toggleEnabled(row)" />
          </template>
        </el-table-column>
        <el-table-column label="说明" prop="description" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button v-if="isSelect(row)" link type="primary" @click="openOptions(row)">选项管理</el-button>
            <el-button link type="primary" :disabled="!projectId" @click="openBindings(row)">类型绑定</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">暂无自定义字段</div>
        </template>
      </el-table>
    </el-card>

    <!-- 新建/编辑字段 -->
    <el-dialog v-model="fieldOpen" :title="fieldForm_.fieldId ? '编辑字段' : '新建字段'" width="640px" append-to-body destroy-on-close>
      <el-form ref="fieldRef" :model="fieldForm_" :rules="fieldRules" label-width="90px">
        <el-form-item label="字段键" prop="fieldKey">
          <el-input v-model="fieldForm_.fieldKey" :disabled="!!fieldForm_.fieldId" placeholder="如 severity，创建后不可修改" />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="fieldForm_.name" placeholder="如 严重级别" />
        </el-form-item>
        <el-form-item label="类型" prop="fieldType">
          <el-select v-model="fieldForm_.fieldType" :disabled="!!fieldForm_.fieldId" style="width: 100%">
            <el-option v-for="t in typeOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="fieldForm_.description" type="textarea" :rows="2" placeholder="字段用途说明" />
        </el-form-item>
        <el-form-item v-if="isSelect(fieldForm_)" label="选项">
          <div style="width: 100%">
            <div v-for="(o, i) in fieldForm_.options" :key="i" style="display: flex; gap: 8px; margin-bottom: 8px">
              <el-input v-model="o.value" placeholder="选项值，如 致命" />
              <el-button :icon="Delete" circle @click="fieldForm_.options.splice(i, 1)" />
            </div>
            <el-button :icon="Plus" size="small" @click="fieldForm_.options.push({ value: '' })">添加选项</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="fieldOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitField">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 选项管理 -->
    <el-dialog v-model="optionOpen" :title="`选项管理 · ${currentField?.name || ''}`" width="560px" append-to-body>
      <el-table :data="currentField?.options || []" border size="small">
        <el-table-column label="选项值">
          <template #default="{ row }">
            <el-input v-if="row._editing" v-model="row._value" size="small" />
            <span v-else>{{ row.value }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" align="center">
          <template #default="{ row, $index }">
            <template v-if="row._editing">
              <el-button link type="primary" size="small" @click="saveOption(row)">保存</el-button>
              <el-button link size="small" @click="cancelOption(row)">取消</el-button>
            </template>
            <template v-else>
              <el-button link type="primary" size="small" @click="editOption(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="removeOption(row, $index)">删除</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 12px; display: flex; gap: 8px">
        <el-input v-model="newOptionValue" placeholder="新选项值" style="width: 240px" />
        <el-button :icon="Plus" @click="addOption">添加</el-button>
      </div>
    </el-dialog>

    <!-- 类型绑定 -->
    <el-dialog v-model="bindingOpen" :title="`类型绑定 · ${currentField?.name || ''}`" width="720px" append-to-body>
      <el-alert type="info" :closable="false" show-icon title="勾选需要展示该字段的 Issue 类型；必填字段保存时强制校验；默认值在创建未填写时自动应用。" style="margin-bottom: 12px" />
      <el-table :data="bindingRows" border size="small">
        <el-table-column label="Issue 类型" prop="typeName" width="120" />
        <el-table-column label="绑定" width="70" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.bound" />
          </template>
        </el-table-column>
        <el-table-column label="必填" width="70" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.required" :disabled="!row.bound" />
          </template>
        </el-table-column>
        <el-table-column label="默认值">
          <template #default="{ row }">
            <el-select v-if="currentField?.fieldType === 'SELECT'" v-model="row.defaultValue" :disabled="!row.bound" clearable placeholder="无" style="width: 100%">
              <el-option v-for="o in currentField.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
            </el-select>
            <el-select v-else-if="currentField?.fieldType === 'MULTI_SELECT'" v-model="row.defaultList" :disabled="!row.bound" multiple clearable placeholder="无" style="width: 100%">
              <el-option v-for="o in currentField.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
            </el-select>
            <el-select v-else-if="currentField?.fieldType === 'USER'" v-model="row.defaultValue" :disabled="!row.bound" clearable filterable placeholder="无" style="width: 100%">
              <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="String(m.userId)" />
            </el-select>
            <el-date-picker v-else-if="currentField?.fieldType === 'DATE'" v-model="row.defaultValue" :disabled="!row.bound" type="date" value-format="YYYY-MM-DD" placeholder="无" style="width: 100%" />
            <el-input-number v-else-if="currentField?.fieldType === 'NUMBER'" v-model="row.defaultNumber" :disabled="!row.bound" style="width: 100%" />
            <el-input v-else v-model="row.defaultValue" :disabled="!row.bound" placeholder="默认值" />
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="bindingOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitBindings">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Delete } from '@element-plus/icons-vue'
import {
  listFields, addField, editField, delField,
  addFieldOption, editFieldOption, delFieldOption, saveFieldBindings
} from '@/api/jira'
import { allProjects, projectMembers, issueOptions } from '@/api/jira'

const loading = ref(false)
const submitting = ref(false)
const projects = ref([])
const projectId = ref(undefined)
const rows = ref([])
const memberOptions = ref([])
const issueTypes = ref([])
const currentField = ref(null)

const typeOptions = [
  { label: '文本', value: 'TEXT' },
  { label: '数字', value: 'NUMBER' },
  { label: '日期', value: 'DATE' },
  { label: '单选', value: 'SELECT' },
  { label: '多选', value: 'MULTI_SELECT' },
  { label: '人员', value: 'USER' }
]

function typeLabel(t) {
  return typeOptions.find((o) => o.value === t)?.label || t
}
function isSelect(f) {
  return f?.fieldType === 'SELECT' || f?.fieldType === 'MULTI_SELECT'
}
function boundTypeNames(row) {
  const map = new Map((issueTypes.value || []).map((t) => [t.typeId, t.name]))
  return (row.bindings || []).filter((b) => b.projectId === projectId.value).map((b) => map.get(b.issueTypeId) || b.issueTypeId)
}

/* ------------------------------ 字段列表 ------------------------------ */

function fetchFields() {
  loading.value = true
  listFields(projectId.value ? { projectId: projectId.value } : {})
    .then((res) => {
      rows.value = res || []
    })
    .finally(() => {
      loading.value = false
    })
}
function onProjectChange() {
  fetchFields()
  if (projectId.value) {
    issueOptions(projectId.value)
      .then((res) => { issueTypes.value = res?.types || [] })
      .catch(() => { issueTypes.value = [] })
    projectMembers(projectId.value)
      .then((res) => { memberOptions.value = res || [] })
      .catch(() => { memberOptions.value = [] })
  } else {
    issueTypes.value = []
    memberOptions.value = []
  }
}

/* ------------------------------ 新建/编辑字段 ------------------------------ */

const fieldOpen = ref(false)
const fieldRef = ref()
const defaultFieldForm = () => ({
  fieldId: undefined,
  fieldKey: '',
  name: '',
  fieldType: 'TEXT',
  description: '',
  options: []
})
const fieldForm_ = ref(defaultFieldForm())
const fieldRules = {
  fieldKey: [
    { required: true, message: '字段键不能为空', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9_]{1,49}$/, message: '小写字母开头，仅字母/数字/下划线，长度 2-50', trigger: 'blur' }
  ],
  name: [{ required: true, message: '字段名称不能为空', trigger: 'blur' }],
  fieldType: [{ required: true, message: '请选择类型', trigger: 'change' }]
}
function openAdd() {
  fieldForm_.value = defaultFieldForm()
  fieldOpen.value = true
}
function openEdit(row) {
  fieldForm_.value = {
    fieldId: row.fieldId,
    fieldKey: row.fieldKey,
    name: row.name,
    fieldType: row.fieldType,
    description: row.description,
    options: []
  }
  fieldOpen.value = true
}
function submitField() {
  fieldRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = { ...fieldForm_.value }
    if (data.fieldId) {
      // 编辑：仅名称/说明可改（键与类型不可变，选项走选项管理）
      editField({ fieldId: data.fieldId, name: data.name, description: data.description })
        .then(() => {
          ElMessage.success('已保存')
          fieldOpen.value = false
          fetchFields()
        })
        .finally(() => { submitting.value = false })
    } else {
      addField(data)
        .then(() => {
          ElMessage.success('新增成功')
          fieldOpen.value = false
          fetchFields()
        })
        .finally(() => { submitting.value = false })
    }
  })
}
function toggleEnabled(row) {
  editField({ fieldId: row.fieldId, enabled: row.enabled })
    .then(() => {
      ElMessage.success(row.enabled ? '已启用' : '已停用（历史值保留，表单不再显示）')
    })
    .catch(() => {
      row.enabled = row.enabled === 1 ? 0 : 1
    })
}
function handleDelete(row) {
  ElMessageBox.confirm(`确认删除字段「${row.name}」？其全部值与绑定关系将一并删除。`, '警告', { type: 'warning' }).then(() => {
    delField(row.fieldId).then(() => {
      ElMessage.success('删除成功')
      fetchFields()
    })
  })
}

/* ------------------------------ 选项管理 ------------------------------ */

const optionOpen = ref(false)
const newOptionValue = ref('')
function openOptions(row) {
  currentField.value = row
  ;(row.options || []).forEach((o) => { o._editing = false })
  newOptionValue.value = ''
  optionOpen.value = true
}
function editOption(row) {
  row._editing = true
  row._value = row.value
}
function cancelOption(row) {
  row._editing = false
  row._value = undefined
}
function saveOption(row) {
  const value = (row._value || '').trim()
  if (!value) {
    ElMessage.warning('选项值不能为空')
    return
  }
  editFieldOption({ optionId: row.optionId, value })
    .then(() => {
      row.value = value
      row._editing = false
      row._value = undefined
      ElMessage.success('已保存')
    })
}
function addOption() {
  const value = (newOptionValue.value || '').trim()
  if (!value) {
    ElMessage.warning('选项值不能为空')
    return
  }
  addFieldOption({ fieldId: currentField.value.fieldId, value })
    .then((res) => {
      currentField.value.options = currentField.value.options || []
      currentField.value.options.push({ optionId: res?.optionId, fieldId: currentField.value.fieldId, value, sort: currentField.value.options.length })
      newOptionValue.value = ''
      ElMessage.success('已添加')
    })
}
function removeOption(row) {
  delFieldOption(row.optionId)
    .then(() => {
      currentField.value.options = (currentField.value.options || []).filter((o) => o.optionId !== row.optionId)
      ElMessage.success('已删除')
    })
    .catch(() => { /* 被引用时后端拒绝并提示受影响数量 */ })
}

/* ------------------------------ 类型绑定 ------------------------------ */

const bindingOpen = ref(false)
const bindingRows = ref([])
function openBindings(row) {
  currentField.value = row
  const existing = new Map((row.bindings || []).filter((b) => b.projectId === projectId.value).map((b) => [b.issueTypeId, b]))
  bindingRows.value = (issueTypes.value || []).map((t) => {
    const b = existing.get(t.typeId)
    const row2 = {
      issueTypeId: t.typeId,
      typeName: t.name,
      bound: !!b,
      required: !!b?.required,
      defaultValue: '',
      defaultList: [],
      defaultNumber: undefined
    }
    const dv = b?.defaultValue || ''
    if (dv) {
      if (row.fieldType === 'MULTI_SELECT') row2.defaultList = dv.split(',').map((s) => s.trim()).filter(Boolean)
      else if (row.fieldType === 'NUMBER') row2.defaultNumber = Number(dv)
      else row2.defaultValue = dv
    }
    return row2
  })
  bindingOpen.value = true
}
function submitBindings() {
  const bindings = bindingRows.value
    .filter((r) => r.bound)
    .map((r) => {
      let defaultValue = ''
      if (currentField.value.fieldType === 'MULTI_SELECT') defaultValue = (r.defaultList || []).join(',')
      else if (currentField.value.fieldType === 'NUMBER') defaultValue = r.defaultNumber == null ? '' : String(r.defaultNumber)
      else defaultValue = r.defaultValue || ''
      return { issueTypeId: r.issueTypeId, required: r.required ? 1 : 0, defaultValue }
    })
  submitting.value = true
  saveFieldBindings({ fieldId: currentField.value.fieldId, projectId: projectId.value, bindings })
    .then(() => {
      ElMessage.success('绑定已保存')
      bindingOpen.value = false
      fetchFields()
    })
    .finally(() => { submitting.value = false })
}

onMounted(() => {
  allProjects().then((res) => {
    projects.value = res || []
  })
  fetchFields()
})
</script>
