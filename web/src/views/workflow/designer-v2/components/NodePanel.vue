<template>
  <aside class="node-panel">
    <div class="panel-title">节点类型</div>
    <div
      v-for="n in NODE_TYPES"
      :key="n.type"
      class="node-item"
      :style="{ borderLeftColor: n.color }"
      draggable="true"
      @dragstart="$emit('drag-node', n)"
      @click="$emit('add-node', n)"
    >
      <span class="node-dot" :style="{ background: n.color }" />
      <div>
        <div class="node-label">{{ n.label }}</div>
        <div class="node-desc">{{ n.desc }}</div>
      </div>
    </div>
    <el-divider />
    <div class="panel-title">操作</div>
    <slot name="actions">
      <el-button size="small" style="width: 100%" @click="$emit('clear')">清空画布</el-button>
    </slot>
    <el-divider />
    <div class="tip">拖拽或点击添加节点；点击节点配置属性。</div>
    <div class="tip">连线：从节点右侧圆点拖到目标节点左侧圆点。</div>
    <div class="tip">Delete/Backspace 删除选中；Ctrl+Z/Y 撤销重做；Ctrl+C/V 复制粘贴；Ctrl+A 全选。</div>
  </aside>
</template>

<script setup>
import { NODE_TYPES } from '../nodes/index'

defineEmits(['drag-node', 'add-node', 'clear'])
</script>

<style scoped>
.node-panel {
  width: 220px;
  border-right: 1px solid #ebeef5;
  padding: 12px;
  overflow-y: auto;
  flex-shrink: 0;
}
.panel-title {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 10px;
}
.node-item {
  display: flex;
  align-items: center;
  gap: 8px;
  border: 1px solid #ebeef5;
  border-left: 3px solid #409eff;
  border-radius: 6px;
  padding: 8px 10px;
  margin-bottom: 8px;
  cursor: grab;
  transition: all 0.2s;
}
.node-item:hover {
  border-color: #c6e2ff;
  background: #f5f7fa;
}
.node-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  flex-shrink: 0;
}
.node-label {
  font-size: 13px;
  color: #303133;
}
.node-desc {
  font-size: 11px;
  color: #a0a6b3;
}
.tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
  margin-bottom: 6px;
}
</style>
