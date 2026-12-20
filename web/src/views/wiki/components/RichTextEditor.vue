<template>
  <div class="rich-editor">
    <div ref="toolbarRef" class="rich-toolbar"></div>
    <div ref="editorRef" class="rich-editor-area"></div>
  </div>
</template>

<script setup>
/**
 * wangEditor 5 封装（design D9）
 *
 * - v-model:html 双向绑定（净化后的 HTML 由服务端负责）
 * - customUpload：图片上传到 /api/wiki/attachment/upload（usage=INLINE），
 *   成功后把 viewUrl（/api/wiki/attachment/view/{id}）写回 img src
 * - onBeforeUnmount 必须 destroy 编辑器实例（wangEditor 明确要求，否则内存泄漏）
 * - 组件本身经动态 import() 按需加载（阅读视图不加载编辑器代码）
 */
import { ref, watch, onMounted, onBeforeUnmount, shallowRef } from 'vue'
import '@wangeditor/editor/dist/css/style.css'
import { createEditor, createToolbar } from '@wangeditor/editor'
import { uploadAttachments, attachmentViewUrl } from '@/api/wiki'

const props = defineProps({
  modelValue: { type: String, default: '' },
  spaceId: { type: [Number, String], required: true },
  pageId: { type: [Number, String], default: undefined },
  placeholder: { type: String, default: '输入正文内容…' }
})

const emit = defineEmits(['update:modelValue'])

const toolbarRef = ref(null)
const editorRef = ref(null)
const editor = shallowRef(null)

let innerHtml = props.modelValue || ''

onMounted(() => {
  if (!editorRef.value || !toolbarRef.value) return

  editor.value = createEditor({
    selector: editorRef.value,
    html: innerHtml,
    config: {
      placeholder: props.placeholder,
      MENU_CONF: {
        uploadImage: {
          // 自定义上传：走平台登录态附件接口，回写站内相对 viewUrl
          async customUpload(file, insertFn) {
            const fd = new FormData()
            try {
              const res = await uploadAttachments(props.spaceId, props.pageId || 0, 'INLINE', [file])
              const saved = (res || [])[0]
              if (saved && saved.attachmentId) {
                insertFn(attachmentViewUrl(saved.attachmentId), file.name, '')
              }
            } catch (e) {
              // 错误提示由 http 拦截器统一弹出
            }
          }
        }
      },
      onChange(e) {
        innerHtml = e.getHtml()
        emit('update:modelValue', innerHtml)
      }
    }
  })

  createToolbar({
    editor: editor.value,
    selector: toolbarRef.value,
    config: {
      excludeKeys: [
        // 第一期不支持视频/公式；group-image 保留（customUpload 生效）
        'group-video',
        'insertFormula'
      ]
    }
  })
})

// 外部值变化（如切换到编辑态回填）→ 同步进编辑器（避免回环）
watch(
  () => props.modelValue,
  (val) => {
    if (val !== innerHtml && editor.value) {
      innerHtml = val || ''
      editor.value.setHtml(innerHtml)
    }
  }
)

onBeforeUnmount(() => {
  // wangEditor 明确要求：组件销毁时必须 destroy，否则内存泄漏
  const ed = editor.value
  if (ed) {
    ed.destroy()
    editor.value = null
  }
})
</script>

<style scoped>
.rich-editor {
  border: 1px solid #dcdfe6;
  border-radius: 4px;
  z-index: 100; /* 工具栏下拉层级 */
}
.rich-toolbar {
  border-bottom: 1px solid #eee;
}
.rich-editor-area {
  height: 420px;
  overflow-y: auto;
}
</style>

<style>
/* wangEditor 内容区全局样式（阅读视图复用表格/代码块样式） */
.wiki-content img,
.rich-editor-area img {
  max-width: 100%;
}
.wiki-content table,
.rich-editor-area table {
  border-collapse: collapse;
  margin: 8px 0;
}
.wiki-content table td,
.wiki-content table th,
.rich-editor-area table td,
.rich-editor-area table th {
  border: 1px solid #d0d0d0;
  padding: 6px 10px;
}
.wiki-content pre,
.rich-editor-area pre {
  background: #f5f7fa;
  border-radius: 4px;
  padding: 10px 12px;
  overflow-x: auto;
}
.wiki-content blockquote {
  border-left: 4px solid #dcdfe6;
  margin: 8px 0;
  padding: 4px 12px;
  color: #606266;
  background: #fafafa;
}
.wiki-content p,
.wiki-content h1,
.wiki-content h2,
.wiki-content h3,
.wiki-content h4,
.wiki-content h5,
.wiki-content h6 {
  margin: 8px 0;
  word-break: break-word;
}
</style>
