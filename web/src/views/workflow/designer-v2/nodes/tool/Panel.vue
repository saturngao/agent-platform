<template>
  <div>
    <el-form-item label="选择工具">
      <el-select v-model="node.data.toolId" filterable placeholder="启用中的工具" clearable
        style="width: 100%" @change="onToolChange">
        <el-option v-for="t in store.toolList" :key="t.toolId" :label="t.toolName" :value="t.toolId">
          <span>{{ t.icon || '🔧' }} {{ t.toolName }}</span>
          <span style="float: right; color: #909399; font-size: 12px">{{ t.toolType }}</span>
        </el-option>
      </el-select>
    </el-form-item>

    <!-- 按工具 inputSchema 生成参数表单 -->
    <template v-if="schemaProps.length">
      <el-divider content-position="left">工具参数（按 Schema 生成）</el-divider>
      <el-form-item v-for="p in schemaProps" :key="p.name"
        :label="p.name + (p.required ? ' *' : '')" :title="p.description">
        <el-input v-model="node.data.params[p.name]" :placeholder="p.description || '值，支持 {{变量}}'" />
      </el-form-item>
    </template>
    <el-form-item v-else-if="node.data.toolId" label="工具参数">
      <ParamsEditor v-model="node.data.params" />
    </el-form-item>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import ParamsEditor from '../../components/ParamsEditor.vue'
import { useDesignerStore } from '../../store/designer'
import { getTool } from '@/api/tools'

const props = defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()

const schemaProps = ref([])

async function onToolChange(toolId) {
  schemaProps.value = []
  if (!toolId) return
  if (!props.node.data.params) props.node.data.params = {}
  try {
    const res = await getTool(toolId)
    const t = res.data || {}
    if (t.inputSchema) {
      const schema = typeof t.inputSchema === 'string' ? JSON.parse(t.inputSchema) : t.inputSchema
      const properties = schema?.properties || {}
      const required = schema?.required || []
      schemaProps.value = Object.entries(properties).map(([name, def]) => ({
        name,
        type: def?.type || 'string',
        description: def?.description || '',
        required: required.includes(name)
      }))
    }
  } catch (e) { /* 详情拉取失败时退回通用键值编辑 */ }
}

// 打开面板时若已选工具，回填 Schema 表单
if (props.node.data.toolId) {
  onToolChange(props.node.data.toolId)
}
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
}
</style>
