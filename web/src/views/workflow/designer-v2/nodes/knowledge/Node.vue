<template>
  <NodeShell :id="id" :data="data">
    <div class="kb-hint">知识库 {{ data.baseIds?.length || 0 }} 个 · topK {{ data.topK }}</div>
  </NodeShell>
</template>

<script setup>
import NodeShell from '../shared/NodeShell.vue'
defineProps({ id: String, data: Object })
</script>

<style scoped>
.kb-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #a0a6b3;
}
</style>
