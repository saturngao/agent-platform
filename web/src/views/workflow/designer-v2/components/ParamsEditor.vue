<template>
  <div class="params-editor">
    <div v-for="(row, i) in rows" :key="i" class="param-row">
      <el-input v-model="row.k" placeholder="参数名" size="small" class="p-key" @change="syncRow(i)" />
      <el-input v-model="row.v" placeholder="值，支持 {{变量}}" size="small" class="p-val"
        @change="syncRow(i)" />
      <el-button link type="danger" size="small" @click="removeRow(i)">删除</el-button>
    </div>
    <el-button link type="primary" size="small" @click="addRow">+ 参数</el-button>
  </div>
</template>

<script setup>
import { reactive, watch } from 'vue'

const props = defineProps({
  modelValue: { type: Object, default: () => ({}) }
})
const emit = defineEmits(['update:modelValue'])

const rows = reactive([])

/** 初始化：对象 -> 行（外部整体替换时重建行） */
watch(() => props.modelValue, v => {
  rows.length = 0
  const obj = v && typeof v === 'object' && !Array.isArray(v) ? v : {}
  for (const [k, val] of Object.entries(obj)) {
    rows.push({ k, v: val == null ? '' : String(val) })
  }
}, { immediate: true })

function syncRow() {
  const out = {}
  for (const r of rows) {
    if (r.k && r.k.trim()) out[r.k.trim()] = r.v
  }
  emit('update:modelValue', out)
}

function addRow() {
  rows.push({ k: '', v: '' })
}

function removeRow(i) {
  rows.splice(i, 1)
  syncRow()
}
</script>

<style scoped>
.param-row {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 6px;
}
.p-key {
  width: 34%;
  flex-shrink: 0;
}
.p-val {
  flex: 1;
}
</style>
