<template>
  <NodeShell :id="id" :data="data">
    <div class="node-hint">{{ workflowName }}</div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
import { useDesignerStore } from '../../store/designer'

const props = defineProps({ id: String, data: Object })
const store = useDesignerStore()

const workflowName = computed(() => {
  const wf = store.workflowList.find(w => w.defId === props.data.defId)
  if (wf) return `→ ${wf.defName}`
  return props.data.defId ? `→ 工作流 #${props.data.defId}` : '未选择目标工作流'
})
</script>

<style scoped>
.node-hint {
  padding: 0 10px 8px;
  font-size: 11px;
  color: #909399;
}
</style>
