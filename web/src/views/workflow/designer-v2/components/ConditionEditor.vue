<template>
  <div class="cond-editor">
    <div class="cond-head">
      <el-radio-group v-model="editor.mode" size="small">
        <el-radio-button value="all">满足全部</el-radio-button>
        <el-radio-button value="any">任一满足</el-radio-button>
      </el-radio-group>
      <div class="cond-actions">
        <el-button v-if="!advanced" link type="primary" size="small" @click="addAtom">+ 条件</el-button>
        <el-button link size="small" @click="advanced = !advanced">
          {{ advanced ? '切换可视化' : '切换表达式' }}
        </el-button>
      </div>
    </div>

    <!-- 源码模式：直接编辑原始表达式（不可解析的旧表达式回退到这） -->
    <el-input v-if="advanced" :model-value="modelValue"
      placeholder="如 {{summary}} != null 且 {{score}} > 0，多个条件用 && / || 连接"
      @update:model-value="v => emit('update:modelValue', v)" />

    <!-- 可视化模式：变量 + 操作符 + 值 行编辑 -->
    <template v-else>
      <div v-for="(a, i) in editor.atoms" :key="i" class="cond-atom">
        <el-select v-model="a.varName" filterable allow-create placeholder="选择/输入变量" size="small"
          class="atom-var">
          <el-option v-for="o in varOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-select v-model="a.op" size="small" class="atom-op">
          <el-option v-for="o in OPERATORS" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-input v-if="!isNullOp(a.op)" v-model="a.value" size="small" class="atom-val"
          placeholder="值（数字不加引号）" />
        <el-button link type="danger" size="small" class="atom-del" @click="removeAtom(i)">删除</el-button>
      </div>
      <div v-if="!editor.atoms.length" class="cond-tip">无条件 = 始终命中（true）</div>
    </template>
  </div>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useDesignerStore } from '../store/designer'
import { variableOptions } from '../composables/varTree'

const props = defineProps({
  modelValue: { type: String, default: '' },
  nodeId: { type: String, required: true }
})
const emit = defineEmits(['update:modelValue'])

const store = useDesignerStore()
const advanced = ref(false)

/** 与 SimpleConditionEvaluator 兼容的操作符集 */
const OPERATORS = [
  { label: '等于', value: '==' },
  { label: '不等于', value: '!=' },
  { label: '大于', value: '>' },
  { label: '大于等于', value: '>=' },
  { label: '小于', value: '<' },
  { label: '小于等于', value: '<=' },
  { label: '为空', value: 'isnull' },
  { label: '非空', value: 'notnull' },
  { label: '真值（存在即真）', value: 'truthy' }
]

/** 可视化模型：mode(all=&& / any=||) + 原子列表 */
const editor = reactive({ mode: 'all', atoms: [] })

const varOptions = computed(() => variableOptions(store.nodes, store.edges, props.nodeId))

/** 表达式 -> 可视化模型（无法解析的原子标记 raw 并切到源码模式） */
function parseExpr(expr) {
  const text = (expr || '').trim()
  const result = { mode: 'all', atoms: [], raw: false }
  if (!text || text === 'true') return result
  const conn = text.includes('||') ? '||' : '&&'
  result.mode = conn === '||' ? 'any' : 'all'
  for (const part of text.split(conn)) {
    const p = (part || '').trim()
    if (!p) continue
    if (p === 'true') continue
    const m = p.match(/^\{\{\s*([\w.\-]+)\s*\}\}\s*(==|!=|>=|<=|>|<)\s*(.+)$/)
    if (m) {
      let value = m[3].trim()
      if (/^null$/i.test(value)) {
        result.atoms.push({ varName: m[1], op: m[2] === '==' ? 'isnull' : 'notnull', value: '' })
        continue
      }
      if (/^'.*'$/.test(value) || /^".*"$/.test(value)) value = value.slice(1, -1)
      result.atoms.push({ varName: m[1], op: m[2], value })
      continue
    }
    const s = p.match(/^\{\{\s*([\w.\-]+)\s*\}\}$/)
    if (s) {
      result.atoms.push({ varName: s[1], op: 'truthy', value: '' })
      continue
    }
    result.raw = true
  }
  return result
}

/** 可视化模型 -> 表达式（生成 SimpleConditionEvaluator 可求值的写法） */
function buildExpr(mode, atoms) {
  const valid = atoms.filter(a => a.varName && a.op && a.op !== 'raw')
  if (!valid.length) return 'true'
  const conn = mode === 'any' ? ' || ' : ' && '
  return valid.map(a => {
    if (a.op === 'isnull') return `{{${a.varName}}} == null`
    if (a.op === 'notnull') return `{{${a.varName}}} != null`
    if (a.op === 'truthy') return `{{${a.varName}}}`
    let v = (a.value ?? '').trim()
    if (v === '') v = "''"
    else if (!/^-?\d+(\.\d+)?$/.test(v) && !/^(true|false)$/i.test(v)) {
      v = `'${v.replace(/'/g, "\\'")}'`
    }
    return `{{${a.varName}}} ${a.op} ${v}`
  }).join(conn)
}

/** 外部值变化 -> 重新解析（自己 emit 的值不再回灌，避免循环；高级模式下不强制切回） */
watch(() => props.modelValue, v => {
  if (v === buildExpr(editor.mode, editor.atoms)) return
  const parsed = parseExpr(v)
  editor.mode = parsed.mode
  editor.atoms = parsed.atoms
  if (!advanced.value) {
    advanced.value = parsed.raw || (!parsed.atoms.length && !!v && !/^\s*(true)?\s*$/i.test(v))
  }
}, { immediate: true })

/** 编辑 -> emit 序列化结果 */
watch(editor, () => {
  if (advanced.value) return
  emit('update:modelValue', buildExpr(editor.mode, editor.atoms))
}, { deep: true })

function addAtom() {
  editor.atoms.push({ varName: '', op: '==', value: '' })
}

function removeAtom(i) {
  editor.atoms.splice(i, 1)
}

function isNullOp(op) {
  return op === 'isnull' || op === 'notnull' || op === 'truthy'
}
</script>

<style scoped>
.cond-editor {
  width: 100%;
}
.cond-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}
.cond-actions {
  display: flex;
  gap: 4px;
}
.cond-atom {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 6px;
}
.atom-var {
  flex: 1;
  min-width: 90px;
}
.atom-op {
  width: 96px;
  flex-shrink: 0;
}
.atom-val {
  flex: 1;
  min-width: 60px;
}
.atom-del {
  flex-shrink: 0;
}
.cond-tip {
  font-size: 12px;
  color: #909399;
}
</style>
