<template>
  <template v-for="f in fields" :key="f.fieldId">
    <el-col :span="12">
      <el-form-item :label="f.name" :prop="`customValues.${f.fieldId}`" :rules="fieldRules(f)">
        <!-- 文本 -->
        <el-input v-if="f.fieldType === 'TEXT'" v-model="values[f.fieldId]" placeholder="请输入" style="width: 100%" />
        <!-- 数字 -->
        <el-input-number v-else-if="f.fieldType === 'NUMBER'" v-model="values[f.fieldId]" :step="1" style="width: 100%" />
        <!-- 日期 -->
        <el-date-picker v-else-if="f.fieldType === 'DATE'" v-model="values[f.fieldId]" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" style="width: 100%" />
        <!-- 单选 -->
        <el-select v-else-if="f.fieldType === 'SELECT'" v-model="values[f.fieldId]" placeholder="请选择" clearable style="width: 100%">
          <el-option v-for="o in f.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
        </el-select>
        <!-- 多选 -->
        <el-select v-else-if="f.fieldType === 'MULTI_SELECT'" v-model="values[f.fieldId]" placeholder="可多选" multiple clearable style="width: 100%">
          <el-option v-for="o in f.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
        </el-select>
        <!-- 人员 -->
        <el-select v-else-if="f.fieldType === 'USER'" v-model="values[f.fieldId]" placeholder="请选择" clearable filterable style="width: 100%">
          <el-option v-for="m in members" :key="m.userId" :label="m.nickname || m.username" :value="String(m.userId)" />
        </el-select>
        <el-input v-else v-model="values[f.fieldId]" disabled style="width: 100%" />
      </el-form-item>
    </el-col>
  </template>
</template>

<script setup>
/**
 * 自定义字段动态表单项（按类型渲染控件 + 必填星标）
 *
 * props.fields  后端 /jira/field/form 返回的字段列表
 * props.values  值映射对象（父组件持有并放入 form 模型以支持校验），键为 fieldId：
 *               TEXT/NUMBER/DATE/SELECT/USER 为字符串，MULTI_SELECT 为字符串数组
 * props.members 项目成员（USER 字段下拉）
 */
defineProps({
  fields: { type: Array, default: () => [] },
  values: { type: Object, required: true },
  members: { type: Array, default: () => [] }
})

function fieldRules(f) {
  if (!f.required) return []
  const trigger = f.fieldType === 'TEXT' ? 'blur' : 'change'
  return [{ required: true, message: `${f.name}不能为空`, trigger }]
}
</script>
