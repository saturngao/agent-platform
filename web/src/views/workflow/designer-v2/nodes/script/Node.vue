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
  const code = props.data.code || ''
  const first = code.split('\n').find(l => l.trim() && !l.trim().startsWith('#')) || ''
  return first ? `py：${first.trim().slice(0, 26)}` : '未编写脚本（超时 30s）'
})
</script>

<style scoped>
.node-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
}
</style>
