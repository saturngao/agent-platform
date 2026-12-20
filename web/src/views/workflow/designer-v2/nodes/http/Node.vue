<template>
  <NodeShell :id="id" :data="data">
    <div class="http-hint">{{ data.method }} {{ urlHost }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
const props = defineProps({ id: String, data: Object })
const urlHost = computed(() => {
  const url = props.data.url || ''
  return url.length > 30 ? url.slice(0, 30) + '…' : url
})
</script>

<style scoped>
.http-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #a0a6b3;
  font-family: monospace;
}
</style>
