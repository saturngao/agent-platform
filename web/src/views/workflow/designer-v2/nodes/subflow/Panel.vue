<template>
  <div>
    <el-form-item label="目标工作流">
      <el-select v-model="node.data.defId" filterable placeholder="仅列已发布工作流" clearable
        style="width: 100%">
        <el-option v-for="w in store.workflowList" :key="w.defId" :label="w.defName" :value="w.defId">
          <span>{{ w.defName }}</span>
          <span style="float: right; color: #909399; font-size: 12px">{{ w.defKey }}</span>
        </el-option>
      </el-select>
      <div class="form-tip">运行时按最新发布快照执行（自引用/循环引用在保存时被拒）</div>
    </el-form-item>
    <el-form-item label="入参">
      <ParamsEditor v-model="node.data.params" />
      <div class="form-tip">值支持双花括号变量渲染</div>
    </el-form-item>
  </div>
</template>

<script setup>
import ParamsEditor from '../../components/ParamsEditor.vue'
import { useDesignerStore } from '../../store/designer'

defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()
</script>

<style scoped>
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.4;
  margin-top: 4px;
  width: 100%;
}
</style>
