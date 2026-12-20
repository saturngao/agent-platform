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
    <el-form-item label="结构化输出">
      <el-input v-model="outputSchemaText" type="textarea" :rows="4"
        placeholder="JSON Schema 或字段说明（支持 JSON 模式的走 response_format，否则提示词约束 + 校验）" />
    </el-form-item>
    <el-form-item label="图片输入">
      <el-input v-model="imagesText" type="textarea" :rows="3"
        placeholder="图片 URL，每行一个（需支持视觉的模型）" />
    </el-form-item>
    <slot />
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useDesignerStore } from '../../store/designer'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()

const systemPromptRef = ref()
const userPromptRef = ref()

/** 结构化输出 Schema（LlmExecutor 读 data.outputSchema） */
const outputSchemaText = computed({
  get: () => props.node.data.outputSchema || '',
  set: v => { props.node.data.outputSchema = v }
})

/** 图片 URL 列表（LlmExecutor 读 data.images，每行一个） */
const imagesText = computed({
  get: () => (props.node.data.images || []).join('\n'),
  set: v => {
    props.node.data.images = String(v || '').split('\n').map(s => s.trim()).filter(Boolean)
  }
})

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
