<template>
  <div>
    <el-divider content-position="left">分支</el-divider>
    <div v-for="(b, i) in node.data.branches" :key="i" class="branch-box">
      <el-form-item label="条件">
        <ConditionEditor v-model="b.condition" :node-id="node.id" />
      </el-form-item>
      <el-form-item label="走向">
        <el-select v-model="b.target" placeholder="也可直接从画布上拖线" clearable style="width: 100%" @change="syncBranchTarget(i)">
          <el-option v-for="n in store.nodes" :key="n.id" :label="n.data.name || n.id" :value="n.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="分支名">
        <el-input v-model="b.label" />
      </el-form-item>
      <el-button link type="danger" size="small" @click="removeBranch(i)">删除该分支</el-button>
    </div>
    <el-button size="small" @click="addBranch">新增分支</el-button>
    <el-form-item label="默认走向" style="margin-top: 10px">
      <el-select v-model="node.data.defaultTarget" placeholder="都不满足时" clearable style="width: 100%" @change="syncDefaultTarget">
        <el-option v-for="n in store.nodes" :key="n.id" :label="n.data.name || n.id" :value="n.id" />
      </el-select>
    </el-form-item>
  </div>
</template>

<script setup>
import { useDesignerStore } from '../../store/designer'
import ConditionEditor from '../../components/ConditionEditor.vue'
const props = defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()

function addBranch() {
  props.node.data.branches.push({ condition: '', target: '', label: '' })
}

function removeBranch(i) {
  props.node.data.branches.splice(i, 1)
}

/** 下拉选择走向 -> 同步画布边（branch_i Handle） */
function syncBranchTarget(i) {
  const target = props.node.data.branches[i].target
  const handleId = 'branch_' + i
  store.edges = store.edges.filter(e => !(e.source === props.node.id && e.sourceHandle === handleId))
  if (target) {
    store.connect({ source: props.node.id, target, sourceHandle: handleId, label: props.node.data.branches[i].label })
  }
}

function syncDefaultTarget() {
  const target = props.node.data.defaultTarget
  store.edges = store.edges.filter(e => !(e.source === props.node.id && e.sourceHandle === 'branch_default'))
  if (target) {
    store.connect({ source: props.node.id, target, sourceHandle: 'branch_default', label: '默认' })
  }
}
</script>

<style scoped>
.branch-box {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 10px 10px 4px;
  margin-bottom: 10px;
}
</style>
