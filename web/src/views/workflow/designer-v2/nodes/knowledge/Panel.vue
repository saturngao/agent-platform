<template>
  <div>
    <el-form-item label="知识库">
      <el-select v-model="node.data.baseIds" multiple filterable placeholder="选择知识库，可多选" style="width: 100%">
        <el-option v-for="k in store.knowledgeList" :key="k.baseId" :label="k.baseName" :value="k.baseId">
          <span>{{ k.baseName }}</span>
          <span style="float: right; color: #909399; font-size: 12px">
            {{ k.docCount || 0 }} 篇 / {{ k.chunkCount || 0 }} 段
          </span>
        </el-option>
      </el-select>
      <div class="form-tip">文档在「知识库 → 知识库管理」上传，解析后的分片即可被这里检索</div>
    </el-form-item>
    <el-form-item label="检索词">
      <div class="var-field">
        <el-input ref="queryRef" v-model="node.data.query" type="textarea" :rows="2"
          placeholder="支持 {{变量名}}，如 {{rawText}}；留空默认用 {{rawText}}" />
        <VariablePicker :node-id="node.id" @insert="t => insertVar(queryRef, 'query', t)" />
      </div>
    </el-form-item>
    <el-form-item label="召回条数">
      <el-input-number v-model="node.data.topK" :min="1" :max="20" />
    </el-form-item>
    <el-form-item label="兜底知识">
      <el-input v-model="node.data.content" type="textarea" :rows="4"
        placeholder="检索无结果时使用这段静态知识（可留空）" />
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

const queryRef = ref()

function insertVar(inputRef, key, text) {
  insertAtElInput(inputRef, props.node.data, key, text)
}
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
}
.var-field {
  display: flex;
  width: 100%;
  align-items: flex-start;
}
.var-field :deep(.el-textarea) {
  flex: 1;
}
</style>
