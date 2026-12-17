<template>
  <div>
    <el-form-item label="变换方式">
      <el-select v-model="node.data.transformType" style="width: 100%">
        <el-option label="模板渲染" value="template" />
        <el-option label="取值路径" value="jsonPath" />
        <el-option label="数组拼接" value="join" />
      </el-select>
    </el-form-item>
    <el-form-item label="表达式">
      <div class="var-field">
        <el-input ref="expressionRef" v-model="node.data.expression" type="textarea" :rows="3"
          placeholder="模板：支持 {{变量}}；jsonPath：如 a.b[0]；join：数组变量名" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(expressionRef, 'expression', t)" />
      </div>
    </el-form-item>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })

const expressionRef = ref()

function insertVar(inputRef, key, text) {
  insertAtElInput(inputRef, props.node.data, key, text)
}
</script>

<style scoped>
.var-field {
  display: flex;
  width: 100%;
  align-items: flex-start;
}
.var-field :deep(.el-textarea) {
  flex: 1;
}
</style>
