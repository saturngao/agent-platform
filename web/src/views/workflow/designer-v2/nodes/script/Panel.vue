<template>
  <div>
    <el-form-item label="Python 代码">
      <el-input v-model="node.data.code" type="textarea" :rows="10" class="code-area"
        placeholder="沙箱内执行；print 输出 JSON 时自动解析为对象" />
      <div class="form-tip">可用 params 里的入参；stdout 为合法 JSON 时输出解析对象，否则原样文本</div>
    </el-form-item>
    <el-form-item label="超时（秒）">
      <el-input-number v-model="node.data.timeoutSec" :min="1" :max="120" style="width: 100%" />
    </el-form-item>
    <el-form-item label="入参">
      <ParamsEditor v-model="node.data.params" />
      <div class="form-tip">代码里用 params['xxx'] 读取；值支持双花括号变量渲染</div>
    </el-form-item>
  </div>
</template>

<script setup>
import ParamsEditor from '../../components/ParamsEditor.vue'

defineProps({ node: { type: Object, required: true } })
</script>

<style scoped>
.code-area :deep(textarea) {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
}
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
  width: 100%;
}
</style>
