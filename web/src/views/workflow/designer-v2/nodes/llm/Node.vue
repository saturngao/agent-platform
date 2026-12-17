<template>
  <NodeShell :id="id" :data="data">
    <div class="llm-prompt-hint">{{ promptPreview }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
const props = defineProps({ id: String, data: Object })
const promptPreview = computed(() => {
  const p = props.data.userPrompt || props.data.systemPrompt || ''
  return p.length > 40 ? p.slice(0, 40) + '…' : p
})
</script>

<style scoped>
.llm-prompt-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #a0a6b3;
}
</style>
