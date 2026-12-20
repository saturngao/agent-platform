<template>
  <NodeShell :id="id" :data="data">
    <div class="code-hint">{{ data.transformType }}：{{ exprPreview }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
const props = defineProps({ id: String, data: Object })
const exprPreview = computed(() => {
  const e = props.data.expression || ''
  return e.length > 26 ? e.slice(0, 26) + '…' : e
})
</script>

<style scoped>
.code-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #a0a6b3;
  font-family: monospace;
}
</style>
