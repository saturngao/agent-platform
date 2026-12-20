<template>
  <NodeShell :id="id" :data="data">
    <div class="end-hint">{{ templatePreview }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
const props = defineProps({ id: String, data: Object })
const templatePreview = computed(() => {
  const t = props.data.outputTemplate || ''
  return t.length > 30 ? t.slice(0, 30) + '…' : t
})
</script>

<style scoped>
.end-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #a0a6b3;
  font-family: monospace;
}
</style>
