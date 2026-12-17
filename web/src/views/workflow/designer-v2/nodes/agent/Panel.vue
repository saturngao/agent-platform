<template>
  <div>
    <el-form-item label="使用模型">
      <el-select v-model="node.data.modelId" placeholder="留空则用默认模型" clearable style="width: 100%">
        <el-option v-for="m in store.modelList" :key="m.modelId" :label="m.modelName" :value="m.modelId" />
      </el-select>
    </el-form-item>
    <el-form-item label="系统提示词">
      <div class="var-field">
        <el-input ref="systemPromptRef" v-model="node.data.systemPrompt" type="textarea" :rows="3" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(systemPromptRef, 'systemPrompt', t)" />
      </div>
    </el-form-item>
    <el-form-item label="用户提示词">
      <div class="var-field">
        <el-input ref="userPromptRef" v-model="node.data.userPrompt" type="textarea" :rows="5"
          placeholder="可用 {{变量名}} 引用上游输出" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(userPromptRef, 'userPrompt', t)" />
      </div>
    </el-form-item>
    <el-form-item label="温度">
      <el-slider v-model="node.data.temperature" :min="0" :max="2" :step="0.1" />
    </el-form-item>
    <el-form-item label="最大输出">
      <el-input-number v-model="node.data.maxTokens" :min="1" :step="256" style="width: 100%" />
    </el-form-item>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useDesignerStore } from '../../store/designer'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()

const systemPromptRef = ref()
const userPromptRef = ref()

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
