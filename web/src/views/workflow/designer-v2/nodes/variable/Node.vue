<template>
  <NodeShell :id="id" :data="data">
    <div class="node-hint">{{ summary }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'

const props = defineProps({ id: String, data: Object })

const summary = computed(() => {
  if (props.data.operation === 'aggregate') {
    return `聚合 ${props.data.aggType || 'join'} ← ${(props.data.source || '').slice(0, 24) || '未配置来源'}`
  }
  return `赋值 → ${props.data.target || '未配置目标'}`
})
</script>

<style scoped>
.node-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
}
</style>
