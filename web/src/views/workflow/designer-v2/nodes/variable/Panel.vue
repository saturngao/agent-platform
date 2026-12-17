<template>
  <div>
    <el-form-item label="操作">
      <el-radio-group v-model="node.data.operation">
        <el-radio value="assign">赋值</el-radio>
        <el-radio value="aggregate">聚合</el-radio>
      </el-radio-group>
    </el-form-item>

    <template v-if="node.data.operation !== 'aggregate'">
      <el-form-item label="值">
        <div class="var-field">
          <el-input ref="valueRef" v-model="node.data.value" type="textarea" :rows="2"
            placeholder="支持 {{变量}} 的值表达式" />
          <VariablePicker :node-id="node.id" @insert="t => insertVar(valueRef, 'value', t)" />
        </div>
        <div class="form-tip">纯占位符写法（双花括号包变量名）保留原始类型（数组/对象），否则按模板渲染为文本</div>
      </el-form-item>
    </template>
    <template v-else>
      <el-form-item label="来源">
        <div class="var-field">
          <el-input ref="sourceRef" v-model="node.data.source"
            placeholder="数组来源，如 {{items}} 或 {{nodeId.output.items}}" />
          <VariablePicker :node-id="node.id" @insert="t => insertVar(sourceRef, 'source', t)" />
        </div>
      </el-form-item>
      <el-form-item label="聚合方式">
        <el-select v-model="node.data.aggType" style="width: 100%">
          <el-option label="join（拼接）" value="join" />
          <el-option label="sum（求和）" value="sum" />
          <el-option label="count（计数）" value="count" />
          <el-option label="first（首项）" value="first" />
          <el-option label="last（末项）" value="last" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="node.data.aggType === 'join'" label="分隔符">
        <el-input v-model="node.data.separator" placeholder="默认 ," />
      </el-form-item>
    </template>

    <el-form-item label="目标变量">
      <el-input v-model="node.data.target" placeholder="如 topic 或 conv.inputs.topic" />
      <div class="form-tip">写入 conv.inputs.&lt;name&gt; 可作为会话变量被后续轮次读取</div>
    </el-form-item>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })

const valueRef = ref()
const sourceRef = ref()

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
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
  width: 100%;
}
</style>
