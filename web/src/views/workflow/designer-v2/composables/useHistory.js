import { ref } from 'vue'
import { useDesignerStore } from '../store/designer'

/**
 * 命令栈（11.3）：addNode/removeNode/updateNodeData/connect/disconnect/move/paste
 * 上限 100 步；基于 store 快照 diff 的轻量实现——每类操作前记录 undo 数据，
 * undo/redo 交换指针。
 *
 * 快捷键（index.vue 挂载）：Ctrl+Z 撤销 / Ctrl+Y Ctrl+Shift+Z 重做 /
 * Ctrl+C 复制 / Ctrl+V 粘贴 / Delete 删除 / Ctrl+A 全选。
 */

/** 单例：index.vue 与 Canvas.vue 等多处调用时共享同一命令栈 */
let shared = null

export function useHistory() {
  if (shared) return shared
  const store = useDesignerStore()

  const undoStack = ref([])
  const redoStack = ref([])
  const MAX_STEPS = 100

  /** 当前画布全量快照（恢复型 undo，简单可靠；节点量 < 100 时性能足够） */
  function snapshot() {
    return {
      nodes: JSON.parse(JSON.stringify(store.nodes)),
      edges: JSON.parse(JSON.stringify(store.edges))
    }
  }

  function push(entry) {
    if (undoStack.value.length >= MAX_STEPS) {
      undoStack.value.shift()
    }
    undoStack.value.push(entry)
    redoStack.value = []
  }

  /** 结构型操作包装：执行 fn 前后各存快照，undo = before / redo = after */
  function withHistory(fn) {
    const before = snapshot()
    const result = fn()
    const after = snapshot()
    push({
      before,
      after,
      restore(s) {
        store.nodes = s.nodes
        store.edges = s.edges
      }
    })
    return result
  }

  function undo() {
    const entry = undoStack.value.pop()
    if (!entry) return false
    redoStack.value.push(entry)
    if (entry.restore) {
      entry.restore(entry.before)
    } else if (entry.undo) {
      entry.undo()
    }
    return true
  }

  function redo() {
    const entry = redoStack.value.pop()
    if (!entry) return false
    undoStack.value.push(entry)
    if (entry.restore) {
      entry.restore(entry.after)
    } else if (entry.redo) {
      entry.redo()
    }
    return true
  }

  shared = {
    withHistory,
    undo,
    redo,
    canUndo: () => undoStack.value.length > 0,
    canRedo: () => redoStack.value.length > 0,
    clear: () => { undoStack.value = []; redoStack.value = [] }
  }
  return shared
}

/**
 * 键盘快捷键挂载（11.3）：在组件 setup 中调用，返回卸载函数。
 * 编辑类输入框中（input/textarea）不触发画布快捷键。
 */
export function useDesignerHotkeys({ undo, redo, onCopy, onPaste, onSelectAll, onDelete }) {
  function isEditing(e) {
    const tag = e.target?.tagName?.toLowerCase()
    return tag === 'input' || tag === 'textarea' || e.target?.isContentEditable
  }

  function handler(e) {
    if (isEditing(e)) return
    const ctrl = e.ctrlKey || e.metaKey
    if (ctrl && e.key.toLowerCase() === 'z' && !e.shiftKey) {
      e.preventDefault(); undo?.()
    } else if ((ctrl && e.key.toLowerCase() === 'y') || (ctrl && e.shiftKey && e.key.toLowerCase() === 'z')) {
      e.preventDefault(); redo?.()
    } else if (ctrl && e.key.toLowerCase() === 'c') {
      e.preventDefault(); onCopy?.()
    } else if (ctrl && e.key.toLowerCase() === 'v') {
      e.preventDefault(); onPaste?.()
    } else if (ctrl && e.key.toLowerCase() === 'a') {
      e.preventDefault(); onSelectAll?.()
    } else if ((e.key === 'Delete' || e.key === 'Backspace') && !ctrl) {
      e.preventDefault(); onDelete?.()
    }
  }

  window.addEventListener('keydown', handler)
  return () => window.removeEventListener('keydown', handler)
}
