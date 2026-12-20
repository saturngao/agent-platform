<template>
  <div>
    <el-form-item label="方法">
      <el-select v-model="node.data.method" style="width: 100%">
        <el-option label="GET" value="GET" />
        <el-option label="POST" value="POST" />
        <el-option label="PUT" value="PUT" />
        <el-option label="DELETE" value="DELETE" />
      </el-select>
    </el-form-item>
    <el-form-item label="URL">
      <div class="var-field">
        <el-input ref="urlRef" v-model="node.data.url"
          placeholder="https://api.example.com/v1/xxx 支持 {{变量}}" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(urlRef, 'url', t)" />
      </div>
    </el-form-item>
    <el-form-item label="请求体">
      <div class="var-field">
        <el-input ref="bodyRef" v-model="node.data.body" type="textarea" :rows="4"
          placeholder="POST/PUT 的 JSON 请求体，支持 {{变量}}" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(bodyRef, 'body', t)" />
      </div>
    </el-form-item>
    <el-form-item label="请求头">
      <ParamsEditor v-model="node.data.headers" />
      <div class="form-tip">附加请求头；值支持双花括号变量渲染</div>
    </el-form-item>
    <el-form-item label="超时（ms）">
      <el-input-number v-model="node.data.timeoutMs" :min="0" :step="1000"
        placeholder="默认 30 秒" style="width: 100%" />
    </el-form-item>

    <el-divider content-position="left">认证</el-divider>
    <el-form-item label="认证方式">
      <el-select v-model="node.data.authType" placeholder="无认证" clearable style="width: 100%">
        <el-option label="Bearer Token" value="bearer" />
        <el-option label="API Key（自定义头）" value="apikey" />
        <el-option label="Basic" value="basic" />
      </el-select>
    </el-form-item>
    <template v-if="node.data.authType === 'bearer' || node.data.authType === 'apikey'">
      <el-form-item :label="node.data.authType === 'apikey' ? 'Key 值' : 'Token'">
        <div class="var-field">
          <el-input ref="authTokenRef" v-model="node.data.authToken"
            placeholder="支持双花括号变量（如密钥放变量）" />
          <VariablePicker :node-id="node.id" @insert="t => insertVar(authTokenRef, 'authToken', t)" />
        </div>
      </el-form-item>
      <el-form-item v-if="node.data.authType === 'apikey'" label="头名称">
        <el-input v-model="node.data.apiKeyHeader" placeholder="默认 X-API-Key" />
      </el-form-item>
    </template>
    <template v-if="node.data.authType === 'basic'">
      <el-form-item label="用户名">
        <el-input v-model="node.data.username" />
      </el-form-item>
      <el-form-item label="密码">
        <el-input v-model="node.data.password" show-password />
      </el-form-item>
    </template>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import ParamsEditor from '../../components/ParamsEditor.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })

const urlRef = ref()
const bodyRef = ref()
const authTokenRef = ref()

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
