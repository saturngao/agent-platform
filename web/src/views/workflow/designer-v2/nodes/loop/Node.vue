<template>
  <NodeShell :id="id" :data="data">
    <div class="loop-hint">
      <el-tag size="small" effect="plain" type="warning">
        {{ data.mode === 'while' ? 'while 条件循环' : 'forEach 逐项' }}
      </el-tag>
      <span class="loop-count">{{ bodyCount }} 个子节点</span>
      <div class="loop-enter">双击进入循环体编辑</div>
    </div>
  </NodeShell>
</template>

<script setup>
import { computed } from 'vue'
import NodeShell from '../shared/NodeShell.vue'
const props = defineProps({ id: String, data: Object })
const bodyCount = computed(() => props.data.body?.nodes?.length || 0)
</script>

<style scoped>
.loop-hint {
  padding: 0 10px 8px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.loop-count {
  font-size: 11px;
  color: #909399;
}
.loop-enter {
  width: 100%;
  font-size: 11px;
  color: #6366f1;
}
</style>
