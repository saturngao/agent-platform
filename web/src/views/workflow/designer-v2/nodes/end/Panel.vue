<template>
  <div>
    <el-form-item label="输出模板">
      <div class="var-field">
        <el-input ref="outputTemplateRef" v-model="node.data.outputTemplate" type="textarea" :rows="3"
          placeholder="如 {{summaryMd}}，支持多变量拼接" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(outputTemplateRef, 'outputTemplate', t)" />
      </div>
    </el-form-item>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })

const outputTemplateRef = ref()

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
