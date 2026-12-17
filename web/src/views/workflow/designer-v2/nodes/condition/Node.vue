<template>
  <div class="wf-node condition-node" :class="{ 'is-selected': selected }" :style="{ borderColor: color }">
    <Handle type="target" :position="Position.Left" class="wf-handle" />
    <div class="wf-node-head" :style="{ background: color }">
      <span>{{ label }}</span>
    </div>
    <div class="wf-node-body">
      <div class="wf-node-name">{{ data.name || id }}</div>
    </div>
    <!-- 每个分支一个出口 Handle：拖出去的线即该分支走向 -->
    <div class="wf-branches">
      <div v-for="(b, i) in data.branches" :key="i" class="wf-branch-row">
        <span class="wf-branch-text">{{ b.label || b.condition || '分支' + (i + 1) }}</span>
        <Handle :id="'branch_' + i" type="source" :position="Position.Right" class="wf-handle wf-handle-branch" />
      </div>
      <div class="wf-branch-row is-default">
        <span class="wf-branch-text">默认</span>
        <Handle id="branch_default" type="source" :position="Position.Right" class="wf-handle wf-handle-branch" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, inject, ref } from 'vue'
import { Handle, Position } from '@vue-flow/core'
import { nodeMeta } from '../index'

const props = defineProps({ id: String, data: Object })
const selected = inject('nodeSelected', ref(false))
const meta = computed(() => nodeMeta(props.data.nodeType))
const color = computed(() => meta.value.color)
const label = computed(() => meta.value.label)
</script>

<style scoped>
.wf-node {
  background: #fff;
  border: 2px solid #e6a23c;
  border-radius: 8px;
  min-width: 180px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}
.wf-node.is-selected { box-shadow: 0 0 0 3px rgba(230, 162, 60, 0.25); }
.wf-node-head {
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 6px 6px 0 0;
}
.wf-node-body { padding: 8px 10px; }
.wf-node-name {
  font-size: 13px;
  color: #303133;
  max-width: 200px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.wf-branches { padding: 4px 10px 8px; }
.wf-branch-row {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  padding: 2px 0;
  position: relative;
}
.wf-branch-text {
  font-size: 11px;
  color: #606266;
  background: #f4f4f5;
  border-radius: 3px;
  padding: 1px 6px;
  max-width: 140px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.wf-branch-row.is-default .wf-branch-text { background: #e6a23c22; }
</style>
