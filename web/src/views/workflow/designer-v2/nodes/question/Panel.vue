<template>
  <div>
    <el-form-item label="问题模板">
      <div class="var-field">
        <el-input ref="questionRef" v-model="node.data.question" type="textarea" :rows="3"
          placeholder="暂停流程并向用户提问，如：请补充 {{topic}} 的要点" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(questionRef, 'question', t)" />
      </div>
    </el-form-item>
    <el-form-item label="答案变量">
      <el-input :model-value="`${node.id}.answer`" disabled />
      <div class="form-tip">人工回复后写入该变量，下游用 {{node.id}}.answer 引用；恢复入口在实例页/对话页</div>
    </el-form-item>
    <el-button size="small" style="width: 100%" @click="previewOpen = true">预览提问效果</el-button>

    <!-- 提问预览（11.12）：变量引用高亮 + 运行时交互说明 -->
    <el-dialog v-model="previewOpen" title="提问预览" width="520px" append-to-body>
      <div class="preview-box">
        <template v-if="questionHtml">
          <!-- eslint-disable-next-line vue/no-v-html -->
          <span v-html="questionHtml" />
        </template>
        <span v-else class="preview-empty">未配置问题内容</span>
      </div>
      <el-divider content-position="left">运行时交互</el-divider>
      <div class="form-tip">1. 执行到该节点时实例置 WAITING，问题作为对话回复推给用户；</div>
      <div class="form-tip">2. 用户回复后写入 {{node.id}}.answer 并恢复执行后续节点；</div>
      <div class="form-tip">3. 重复回复同一问题会被拒绝（业务异常）。</div>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'

const props = defineProps({ node: { type: Object, required: true } })

const questionRef = ref()
const previewOpen = ref(false)

/** 变量引用高亮（{{xxx}} → 蓝色标记，仅静态替换，无脚本注入面） */
const questionHtml = computed(() => {
  const q = props.node.data.question || ''
  if (!q) return ''
  return q
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/\{\{([\w.\-]+)\}\}/g, '<code class="q-var">{{$1}}</code>')
    .replace(/\n/g, '<br/>')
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
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
  width: 100%;
}
.preview-box {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 12px;
  font-size: 13px;
  line-height: 1.7;
  color: #303133;
}
.preview-empty {
  color: #c0c4cc;
}
.preview-box :deep(.q-var) {
  color: #409eff;
  background: #f4f4f5;
  border-radius: 3px;
  padding: 0 3px;
  font-size: 12px;
}
</style>
