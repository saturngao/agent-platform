<template>
  <div class="wf-node" :class="{ 'is-selected': selected, 'is-hit': hit, 'is-running': status === 'RUNNING', 'is-success': status === 'SUCCESS', 'is-failed': status === 'FAILED', 'is-skipped': status === 'SKIPPED' }" :style="{ borderColor: color }">
    <Handle v-if="!isStart" type="target" :position="Position.Left" class="wf-handle" />
    <div class="wf-node-head" :style="{ background: color }">
      <span>{{ label }}</span>
      <span v-if="status" class="wf-node-status">{{ statusText }}</span>
    </div>
    <div class="wf-node-body">
      <div class="wf-node-name">{{ props.data.name || props.id }}</div>
      <div v-if="join" class="wf-node-join">{{ join }}</div>
      <div v-if="progress" class="wf-node-progress">{{ progress }}</div>
      <div v-if="props.data.outputVar" class="wf-node-var">→ {{ props.data.outputVar }}</div>
    </div>
    <slot />
    <Handle v-if="!isEnd && !hasBranches" id="out" type="source" :position="Position.Right" class="wf-handle" />
  </div>
</template>

<script setup>
import { computed, inject, ref } from 'vue'
import { Handle, Position } from '@vue-flow/core'
import { nodeMeta } from '../index'

const props = defineProps({
  id: { type: String, required: true },
  data: { type: Object, required: true }
})

const selected = inject('nodeSelected', ref(false))
const status = inject('nodeStatus', ref(null))
const hit = inject('nodeHit', ref(false))
const progress = inject('nodeProgress', ref(null))
const join = inject('nodeJoin', ref(null))

const meta = computed(() => nodeMeta(props.data.nodeType))
const color = computed(() => meta.value.color)
const label = computed(() => meta.value.label)
const isStart = computed(() => props.data.nodeType === 'start')
const isEnd = computed(() => props.data.nodeType === 'end')
const hasBranches = computed(() => props.data.nodeType === 'condition')
const statusText = computed(() => {
  return { RUNNING: '运行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '跳过' }[status.value] || status.value
})
</script>

<style scoped>
.wf-node {
  background: #fff;
  border: 2px solid #409eff;
  border-radius: 8px;
  min-width: 180px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  position: relative;
}
.wf-node.is-selected {
  box-shadow: 0 0 0 3px rgba(64, 158, 255, 0.25);
}
.wf-node.is-hit {
  outline: 2px dashed #e6a23c;
  outline-offset: 3px;
}
.wf-node.is-running { border-color: #e6a23c; animation: pulse 1.2s infinite; }
.wf-node.is-success { border-color: #67c23a; }
.wf-node.is-failed { border-color: #f56c6c; }
.wf-node.is-skipped { opacity: 0.55; border-color: #c0c4cc; }
@keyframes pulse { 0%,100% { box-shadow: 0 0 0 2px #e6a23c44; } 50% { box-shadow: 0 0 0 5px #e6a23c22; } }
.wf-node-head {
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 6px 6px 0 0;
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.wf-node-status { font-size: 10px; opacity: 0.9; }
.wf-node-body { padding: 8px 10px; }
.wf-node-name {
  font-size: 13px;
  color: #303133;
  max-width: 200px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.wf-node-var { font-size: 11px; color: #909399; margin-top: 4px; font-family: monospace; }
.wf-node-progress { font-size: 11px; color: #e6a23c; margin-top: 4px; }
.wf-node-join { font-size: 11px; color: #409eff; margin-top: 4px; }
</style>

<style>
.wf-handle {
  width: 10px !important;
  height: 10px !important;
  background: #409eff;
  border: 2px solid #fff;
}
</style>
