<template>
  <div>
    <el-form-item label="循环模式">
      <el-radio-group v-model="node.data.mode">
        <el-radio value="forEach">逐项循环</el-radio>
        <el-radio value="while">条件循环</el-radio>
      </el-radio-group>
    </el-form-item>

    <template v-if="node.data.mode !== 'while'">
      <el-form-item label="数组来源">
        <div class="var-field">
          <el-input ref="itemsRef" v-model="node.data.items"
            placeholder="数组变量，如 {{list}} 或 {{nodeId.output.items}}" />
          <VariablePicker :node-id="node.id" @insert="t => insertVar(itemsRef, 'items', t)" />
        </div>
        <div class="form-tip">逐项循环体内可用 {{item}} / {{index}} 引用当前元素与下标</div>
      </el-form-item>
      <el-form-item label="并发度">
        <el-input-number v-model="node.data.concurrency" :min="1" :max="16" style="width: 100%" />
      </el-form-item>
    </template>
    <template v-else>
      <el-form-item label="break 条件">
        <div class="var-field">
          <el-input ref="breakRef" v-model="node.data.breakCondition" type="textarea" :rows="2"
            placeholder="如 {{done}} == true；渲染后非 false/0/no 即退出循环" />
          <VariablePicker :node-id="node.id" @insert="t => insertVar(breakRef, 'breakCondition', t)" />
        </div>
      </el-form-item>
    </template>

    <el-form-item label="最大迭代">
      <el-input-number v-model="node.data.maxIterations" :min="1" :max="100" style="width: 100%" />
      <div class="form-tip">达到上限后正常结束（输出带 maxIterationsReached 标记）</div>
    </el-form-item>

    <el-button type="primary" size="small" style="width: 100%; margin-bottom: 12px" @click="editBody">
      编辑循环体（子图）
    </el-button>
    <div class="form-tip">循环体内可用 item / index / iteration 变量；输出为 items / iterations / count。</div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import VariablePicker from '../../components/VariablePicker.vue'
import { insertAtElInput } from '../../composables/varTree'
import { useDesignerStore } from '../../store/designer'

const props = defineProps({ node: { type: Object, required: true } })
const store = useDesignerStore()

const itemsRef = ref()
const breakRef = ref()

function insertVar(inputRef, key, text) {
  insertAtElInput(inputRef, props.node.data, key, text)
}

function editBody() {
  store.enterSubflow(props.node.id)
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
