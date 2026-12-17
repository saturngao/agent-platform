<template>
  <NodeShell :id="id" :data="data">
    <div class="node-hint">{{ preview }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'

const props = defineProps({ id: String, data: Object })

const preview = computed(() => {
  const q = props.data.question || ''
  return q ? `暂停提问：${q.slice(0, 26)}${q.length > 26 ? '…' : ''}` : '未配置问题内容'
})
</script>

<style scoped>
.node-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
}
</style>
