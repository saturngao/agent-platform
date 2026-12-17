<template>
  <aside class="prop-panel">
    <div class="panel-title">属性配置</div>
    <div v-if="!selected" class="empty-tip" style="padding: 20px 0">未选中节点</div>
    <el-form v-else label-width="100px" size="small">
      <el-form-item label="节点ID">
        <el-input :model-value="selected.id" disabled />
      </el-form-item>
      <el-form-item label="节点名称">
        <el-input v-model="selected.data.name" placeholder="节点名称" />
      </el-form-item>

      <!-- 类型专属面板（nodes/<type>/Panel.vue） -->
      <component :is="panelComp" :node="selected" />

      <!-- 高级区块（11.11）：错误策略 / 超时 / 重试（所有节点共享，引擎 GraphScheduler 读取） -->
      <el-collapse style="margin-top: 10px">
        <el-collapse-item title="高级：错误策略 / 超时 / 重试" name="adv">
          <el-form-item label="错误策略">
            <el-select v-model="selected.data.errorPolicy" placeholder="默认 fail" style="width: 100%">
              <el-option label="fail（默认，中断流程）" value="fail" />
              <el-option label="skip（跳过继续）" value="skip" />
              <el-option label="fallbackValue（输出兜底值）" value="fallbackValue" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="selected.data.errorPolicy === 'fallbackValue'" label="兜底值">
            <el-input v-model="selected.data.fallbackValue" placeholder="失败时输出的默认值" />
          </el-form-item>
          <el-form-item label="超时（ms）">
            <el-input-number v-model="selected.data.timeoutMs" :min="0" :step="1000"
              placeholder="0 = 全局默认" style="width: 100%" />
          </el-form-item>
          <el-form-item label="重试次数">
            <el-input-number v-model="selected.data.retryCount" :min="0" :max="10" style="width: 100%" />
          </el-form-item>
          <el-form-item v-if="selected.data.retryCount > 0" label="重试间隔（ms）">
            <el-input-number v-model="selected.data.retryIntervalMs" :min="0" :step="500"
              placeholder="默认 1000" style="width: 100%" />
          </el-form-item>
        </el-collapse-item>
      </el-collapse>

      <!-- 输出变量（除开始/结束外通用） -->
      <el-form-item v-if="!isStart && !isEnd" label="输出变量">
        <el-input v-model="selected.data.outputVar" placeholder="结果写入的变量名" />
        <div class="form-tip">下游节点用双花括号加变量名引用本节点输出</div>
      </el-form-item>

      <el-button type="danger" size="small" style="width: 100%; margin-top: 12px" @click="removeSelected">
        删除该节点
      </el-button>
    </el-form>

    <!-- 选中连线信息 -->
    <template v-if="store.selectedEdgeId">
      <el-divider content-position="left">选中连线</el-divider>
      <el-button size="small" type="danger" style="width: 100%" @click="removeSelectedEdge">删除该连线</el-button>
    </template>
  </aside>
</template>

<script setup>
import { computed } from 'vue'
import { useDesignerStore } from '../store/designer'
import { panelComponent } from '../nodes/index'

const store = useDesignerStore()
const selected = computed(() => store.selectedNode)
const panelComp = computed(() => selected.value ? panelComponent(selected.value.data.nodeType) : null)
const isStart = computed(() => selected.value?.data.nodeType === 'start')
const isEnd = computed(() => selected.value?.data.nodeType === 'end')

function removeSelected() {
  if (selected.value) {
    store.removeNode(selected.value.id)
  }
}

function removeSelectedEdge() {
  if (store.selectedEdgeId) {
    store.removeEdge(store.selectedEdgeId)
  }
}
</script>

<style scoped>
.prop-panel {
  width: 320px;
  border-left: 1px solid #ebeef5;
  padding: 12px;
  overflow-y: auto;
  flex-shrink: 0;
}
.panel-title {
  font-size: 13px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 10px;
}
</style>
