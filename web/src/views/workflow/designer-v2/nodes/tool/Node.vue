<template>
  <NodeShell :id="id" :data="data">
    <div class="node-hint">{{ toolName }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
import { useDesignerStore } from '../../store/designer'

const props = defineProps({ id: String, data: Object })
const store = useDesignerStore()

const toolName = computed(() => {
  const t = store.toolList.find(x => x.toolId === props.data.toolId)
  if (t) return `→ ${t.toolName}`
  return props.data.toolId ? `→ 工具 #${props.data.toolId}` : '未选择工具'
})
</script>

<style scoped>
.node-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
}
</style>
