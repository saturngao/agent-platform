<template>
  <el-popover v-model:visible="visible" placement="left" :width="300" trigger="click">
    <template #reference>
      <el-button size="small" :icon="Coin" class="var-btn"
        title="插入变量引用（上游输出 / 系统变量 / 会话变量）">变量</el-button>
    </template>
    <el-input v-model="filterText" size="small" placeholder="过滤变量名/路径" clearable
      style="margin-bottom: 6px" />
    <div class="var-tree">
      <el-tree :data="treeData" node-key="key" default-expand-all
        :props="{ label: 'label', children: 'children' }" @node-click="onNodeClick">
        <template #default="{ data }">
          <span :class="{ 'var-leaf': !!data.insert }">
            {{ data.label }}<code v-if="data.insert" class="var-code">{{ data.insert }}</code>
          </span>
        </template>
      </el-tree>
      <div v-if="!treeData.length" class="var-empty">没有匹配的变量</div>
    </div>
  </el-popover>
</template>

<script setup>
import { computed, ref } from 'vue'
import { Coin } from '@element-plus/icons-vue'
import { useDesignerStore } from '../store/designer'
import { buildVarTree, filterVarTree } from '../composables/varTree'

const props = defineProps({
  /** 当前节点 ID：变量树只列它的全部上游 */
  nodeId: { type: String, default: '' }
})
const emit = defineEmits(['insert'])

const store = useDesignerStore()
const visible = ref(false)
const filterText = ref('')

const treeData = computed(() => filterVarTree(buildVarTree(store.nodes, store.edges, props.nodeId), filterText.value))

function onNodeClick(data) {
  if (!data.insert) return
  emit('insert', data.insert)
  visible.value = false
}
</script>

<style scoped>
.var-btn {
  margin-left: 6px;
}
.var-tree {
  max-height: 340px;
  overflow: auto;
}
.var-leaf {
  cursor: pointer;
}
.var-code {
  margin-left: 6px;
  font-size: 11px;
  color: #409eff;
  background: #f4f4f5;
  border-radius: 3px;
  padding: 0 3px;
}
.var-empty {
  color: #909399;
  font-size: 12px;
  text-align: center;
  padding: 8px 0;
}
</style>
