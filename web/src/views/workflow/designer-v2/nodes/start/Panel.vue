<template>
  <div>
    <el-form-item label="输出变量">
      <el-input v-model="node.data.outputsText" placeholder="多个用逗号分隔，如 rawText,userId" @input="syncOutputs" />
      <div class="form-tip">定义流程入参，运行时以同名键传入；后续节点用双花括号加变量名引用</div>
    </el-form-item>
  </div>
</template>

<script setup>
const props = defineProps({ node: { type: Object, required: true } })

function syncOutputs() {
  const text = props.node.data.outputsText || ''
  props.node.data.outputs = text.split(',').map(s => s.trim()).filter(Boolean)
}
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
}
</style>
