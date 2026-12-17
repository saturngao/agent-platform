<template>
  <NodeShell :id="id" :data="data">
    <template #default>
      <div v-if="data.outputs?.length" class="start-outputs">
        入参：{{ data.outputs.join(', ') }}
      </div>
    </template>
  </NodeShell>
</template>

<script setup>
import NodeShell from '../shared/NodeShell.vue'
defineProps({ id: String, data: Object })
</script>

<style scoped>
.start-outputs {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
  font-family: monospace;
}
</style>
