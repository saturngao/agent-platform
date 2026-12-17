<template>
  <div ref="canvasWrap" class="canvas" @drop="onDrop" @dragover.prevent>
    <div class="search-box">
      <el-input v-model="searchKeyword" size="small" clearable :prefix-icon="Search"
        placeholder="搜索节点名称，回车逐个定位" @keyup.enter="jumpToNext" style="width: 210px" />
      <span v-if="searchKeyword.trim()" class="search-count">匹配 {{ hitIds.length }} 个</span>
    </div>
    <!-- 循环子图面包屑：主画布 / 循环体（可点击回退任意层） -->
    <div v-if="store.subflowStack.length" class="crumb-bar">
      <span class="crumb-item" @click="exitTo(-1)">主画布</span>
      <template v-for="(f, i) in store.subflowStack" :key="f.nodeId + '_' + i">
        <span class="crumb-sep">›</span>
        <span class="crumb-item" :class="{ current: i === store.subflowStack.length - 1 }"
          @click="exitTo(i)">{{ f.name }}（循环体）</span>
      </template>
    </div>
    <VueFlow
      :nodes="store.nodes"
      :edges="store.edges"
      :node-types="flowNodeTypes"
      :default-viewport="{ zoom: 0.9 }"
      :min-zoom="0.3"
      :max-zoom="2"
      :selection-key-code="['Shift']"
      :delete-key-code="['Delete', 'Backspace']"
      :multi-select-activated="multiSelectMode"
      :snap-to-grid="snapOn"
      :snap-grid="[20, 20]"
      :connection-line-style="{ stroke: '#409eff', strokeWidth: 2 }"
      @connect="onConnect"
      @nodes-change="onNodesChange"
      @edges-change="onEdgesChange"
      @edge-click="onEdgeClick"
      @pane-click="onPaneClick"
      @node-double-click="onNodeDblClick"
    >
      <Background :gap="18" pattern="dots" />
      <Controls position="bottom-left" :show-interactive="false">
        <ControlButton title="多选模式（也可按住 Shift 框选）" :class="{ active: multiSelectMode }"
          @click="multiSelectMode = !multiSelectMode">
          <el-icon :size="15"><Pointer /></el-icon>
        </ControlButton>
        <ControlButton title="对齐网格" :class="{ active: snapOn }" @click="snapOn = !snapOn">
          <el-icon :size="15"><Grid /></el-icon>
        </ControlButton>
        <ControlButton title="删除选中（Delete）" @click="deleteSelection">
          <el-icon :size="15"><Delete /></el-icon>
        </ControlButton>
        <ControlButton title="放大" @click="zoomIn({ duration: 200 })">
          <el-icon :size="15"><ZoomIn /></el-icon>
        </ControlButton>
        <ControlButton title="缩小" @click="zoomOut({ duration: 200 })">
          <el-icon :size="15"><ZoomOut /></el-icon>
        </ControlButton>
        <ControlButton title="适应画布" @click="fitView({ padding: 0.2, duration: 300 })">
          <el-icon :size="15"><FullScreen /></el-icon>
        </ControlButton>
      </Controls>
      <MiniMap position="bottom-right" pannable zoomable :node-color="miniMapNodeColor"
        mask-color="rgba(64, 158, 255, 0.08)" mask-stroke-color="#409eff" />
    </VueFlow>
    <div v-if="store.nodes.length === 0" class="canvas-empty">从左侧拖入或点击节点类型开始编排</div>
  </div>
</template>

<script setup>
import { h, provide, ref, computed, watch, defineComponent } from 'vue'
import { VueFlow, useVueFlow } from '@vue-flow/core'
import { Background } from '@vue-flow/background'
import { Controls, ControlButton } from '@vue-flow/controls'
import { MiniMap } from '@vue-flow/minimap'
import { ZoomIn, ZoomOut, FullScreen, Search, Pointer, Grid, Delete } from '@element-plus/icons-vue'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import '@vue-flow/controls/dist/style.css'
import '@vue-flow/minimap/dist/style.css'
import { useDesignerStore } from '../store/designer'
import { useHistory } from '../composables/useHistory'
import { nodeComponent, nodeMeta } from '../nodes/index'

const store = useDesignerStore()
const history = useHistory()
const { zoomIn, zoomOut, fitView, screenToFlowCoordinate } = useVueFlow()

/** 多选模式开关（常驻多选；Shift 任何时候可框选） */
const multiSelectMode = ref(false)
/** 对齐吸附开关 */
const snapOn = ref(false)

/** 节点搜索：按名称匹配高亮，回车逐个定位 */
const searchKeyword = ref('')
let hitCursor = 0
const hitIds = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return []
  return store.nodes
    .filter(n => (n.data.name || n.id).toLowerCase().includes(kw))
    .map(n => n.id)
})
const hitSet = computed(() => new Set(hitIds.value))

function jumpToNext() {
  const ids = hitIds.value
  if (!ids.length) return
  const id = ids[hitCursor++ % ids.length]
  store.selectNode(id)
  fitView({ nodes: [id], duration: 400, maxZoom: 1 })
}

/** 统一节点组件包装：按 data.nodeType 从注册表分发到具体 Node.vue；
 *  以每个实例 provide 选中态（vue-flow selected）/ 运行状态与进度（store 11.10）/ 搜索命中，供 NodeShell inject。 */
const DesignerNode = defineComponent({
  name: 'DesignerNode',
  props: { id: String, data: Object, selected: Boolean },
  setup(nodeProps) {
    provide('nodeSelected', computed(() => !!nodeProps.selected))
    provide('nodeStatus', computed(() => store.nodeStatusMap[nodeProps.id] || null))
    provide('nodeProgress', computed(() => store.nodeProgressMap[nodeProps.id] || null))
    provide('nodeHit', computed(() => hitSet.value.has(nodeProps.id)))
    // 并行汇合可视化（11.11）：多入边节点显示「等待 N/M」（已就绪前驱数/入边数）
    provide('nodeJoin', computed(() => {
      const incoming = store.edges.filter(e => e.target === nodeProps.id)
      if (incoming.length <= 1) return null
      const hasRun = Object.keys(store.nodeStatusMap).length > 0
      const ownStatus = store.nodeStatusMap[nodeProps.id]
      if (!hasRun || (ownStatus && ownStatus !== 'RUNNING' && ownStatus !== 'WAITING')) return null
      const done = incoming.filter(e => {
        const st = store.nodeStatusMap[e.source]
        return st && st !== 'RUNNING' && st !== 'WAITING'
      }).length
      return `等待 ${done}/${incoming.length}`
    }))
    return () => {
      const comp = nodeComponent(nodeProps.data?.nodeType)
      return h(comp, { id: nodeProps.id, data: nodeProps.data })
    }
  }
})

const flowNodeTypes = { designerNode: DesignerNode }

/** 多选 -> 单选联动：vue-flow 直接改写共享节点对象的 selected 字段，
 *  getter 自动联动；此处把唯一选中同步给 selectedNodeId（属性面板显示）。 */
watch(() => store.selectedNodeIds, (ids) => {
  if (ids.length === 1) {
    store.selectedNodeId = ids[0]
    store.selectedEdgeId = null
  } else if (ids.length === 0) {
    store.selectedNodeId = null
  }
})

/**
 * vue-flow 变更镜像：
 * - remove 只改内部数组，必须镜像回 store 才能在保存/撤销时生效。
 * - position：applyDefault 拖拽时是给内部节点替换新 position 对象（与 store 节点的
 *   共享引用断裂），store 节点会停留在旧坐标；若不镜像，下次数组长度变化（添加/删除节点）
 *   会触发 setNodes 全量重解析，所有节点被旧坐标覆盖——表现为整幅节点跳回/叠加。
 *   此处把最新坐标写回 store，保证重解析时坐标始终最新。
 */
function onNodesChange(changes) {
  for (const c of changes) {
    if (c.type === 'position' && c.position) {
      const n = store.nodes.find(n => n.id === c.id)
      if (n && n.position) {
        n.position.x = c.position.x
        n.position.y = c.position.y
      }
    }
  }
  const removed = changes.filter(c => c.type === 'remove').map(c => c.id)
  if (removed.length) {
    history.withHistory(() => store.removeNodes(removed))
  }
}

function onEdgesChange(changes) {
  const removedIds = changes.filter(c => c.type === 'remove').map(c => c.id)
  if (removedIds.length) {
    history.withHistory(() => removedIds.forEach(id => store.removeEdge(id)))
  }
}

/** 工具栏/快捷键批量删除当前选中节点（含多选） */
function deleteSelection() {
  const ids = store.selectedNodeIds.length
    ? [...store.selectedNodeIds]
    : (store.selectedNodeId ? [store.selectedNodeId] : [])
  if (!ids.length) return
  history.withHistory(() => store.removeNodes(ids))
}

function miniMapNodeColor(n) {
  return nodeMeta(n.data?.nodeType)?.color || '#409eff'
}

function onConnect({ source, target, sourceHandle, targetHandle }) {
  store.connect({ source, target, sourceHandle, targetHandle })
}

function onEdgeClick({ edge }) {
  store.selectEdge(edge.id)
}

function onPaneClick() {
  store.selectedEdgeId = null
}

/** 双击循环节点 -> 进入子图（面包屑可回退） */
function onNodeDblClick({ node }) {
  if (node.data?.nodeType === 'loop') {
    store.enterSubflow(node.id)
  }
}

/** 面包屑回退：exitTo(-1) 回主画布，i = 目标层在栈中的下标 */
function exitTo(i) {
  store.exitSubflow(store.subflowStack.length - 1 - i)
}

/** 拖入落点 -> 画布坐标 -> 新节点 */
function onDrop(event) {
  const type = event.dataTransfer.getData('application/wf-node-type')
  if (!type) return
  const position = screenToFlowCoordinate({ x: event.clientX, y: event.clientY })
  store.addNode(type, { x: position.x - 90, y: position.y - 20 })
}
</script>

<style scoped>
.canvas {
  flex: 1;
  position: relative;
  min-width: 0;
  height: calc(100vh - 320px);
  min-height: 460px;
}
.search-box {
  position: absolute;
  top: 10px;
  right: 12px;
  z-index: 6;
  display: flex;
  align-items: center;
  gap: 8px;
  background: rgba(255, 255, 255, 0.92);
  padding: 4px 8px;
  border-radius: 4px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.1);
}
.search-count {
  font-size: 12px;
  color: #909399;
  white-space: nowrap;
}
.crumb-bar {
  position: absolute;
  top: 10px;
  left: 12px;
  z-index: 6;
  background: rgba(255, 255, 255, 0.92);
  padding: 4px 10px;
  border-radius: 4px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.1);
  font-size: 12px;
}
.crumb-item {
  color: #409eff;
  cursor: pointer;
}
.crumb-item.current {
  color: #303133;
  cursor: default;
  font-weight: 600;
}
.crumb-sep {
  color: #c0c4cc;
  margin: 0 4px;
}
.canvas :deep(.vue-flow__controls-button.active) {
  background: #409eff;
  color: #fff;
}
.canvas-empty {
  position: absolute;
  top: 40%;
  left: 50%;
  transform: translate(-50%, -50%);
  color: #c0c4cc;
  font-size: 14px;
  pointer-events: none;
}
</style>
