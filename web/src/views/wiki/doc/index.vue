<template>
  <div class="wiki-doc-page">
    <!-- ====================== 空间选择 ====================== -->
    <el-card shadow="never" class="space-bar">
      <el-form inline @submit.prevent>
        <el-form-item label="空间">
          <el-select
            v-model="spaceId"
            placeholder="选择空间"
            filterable
            clearable
            style="width: 240px"
            @change="onSpaceChange"
          >
            <el-option
              v-for="s in spaces"
              :key="s.spaceId"
              :label="`${s.spaceName}（${s.spaceCode}）`"
              :value="s.spaceId"
              :disabled="Number(s.status) !== 0"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button icon="Refresh" :disabled="!spaceId" @click="loadTree">刷新目录</el-button>
          <el-button type="primary" icon="Plus" :disabled="!spaceId" @click="openPageForm()">新建页面</el-button>
          <el-button icon="Plus" :disabled="!spaceId || !currentPage.pageId" @click="openPageForm(currentPage, true)">
            新建子页面
          </el-button>
        </el-form-item>
        <span class="tip">人工页面支持 PRD / 方案 / 会议纪要三类；AST 生成的页面只读</span>
      </el-form>
    </el-card>

    <div class="doc-layout">
      <!-- ====================== 页面树 ====================== -->
      <el-card shadow="never" class="tree-card">
        <template #header>
          <div class="card-header">
            <span>页面目录</span>
            <el-button link type="primary" size="small" @click="loadTree">刷新</el-button>
          </div>
        </template>
        <el-tree
          v-loading="treeLoading"
          :data="tree"
          node-key="pageId"
          :props="{ label: 'title', children: 'children' }"
          default-expand-all
          highlight-current
          :expand-on-click-node="false"
          empty-text="该空间还没有页面"
          @node-click="onNodeClick"
        >
          <template #default="{ data }">
            <div class="tree-node">
              <span class="tree-title">{{ data.title }}</span>
              <el-tag size="small" :type="data.sourceType === 'AST' ? 'warning' : 'info'">
                {{ docTypeLabel(data.docType) }}
              </el-tag>
            </div>
          </template>
        </el-tree>
      </el-card>

      <!-- ====================== 页面详情 ====================== -->
      <el-card shadow="never" class="detail-card" v-loading="detailLoading">
        <template v-if="currentPage.pageId">
          <div class="detail-head">
            <div class="detail-title">{{ currentPage.title }}</div>
            <div class="detail-actions">
              <el-button size="small" type="warning" icon="Edit" :disabled="isAstPage" @click="openPageForm(currentPage)">
                编辑
              </el-button>
              <el-button size="small" type="danger" icon="Delete" @click="removePage">删除</el-button>
            </div>
          </div>

          <el-descriptions :column="3" border size="small" class="detail-meta">
            <el-descriptions-item label="文档类型">{{ docTypeLabel(currentPage.docType) }}</el-descriptions-item>
            <el-descriptions-item label="来源">
              <el-tag size="small" :type="isAstPage ? 'warning' : 'success'">
                {{ isAstPage ? 'AST 生成' : '人工输入' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="排序值">{{ currentPage.sortOrder ?? '-' }}</el-descriptions-item>
          </el-descriptions>

          <el-alert
            v-if="isAstPage"
            type="warning"
            :closable="false"
            show-icon
            title="该页面由 AST 清单导入生成，正文只读"
            style="margin-bottom: 12px"
          />

          <div class="md-body" v-html="renderMarkdown(currentPage.content || '')"></div>

          <el-divider content-position="left">附件</el-divider>

          <div class="attachment-bar">
            <el-upload
              :show-file-list="false"
              :auto-upload="false"
              :accept="attachmentRule.accept"
              :on-change="onFileChange"
            >
              <el-button type="primary" icon="Upload" :loading="uploading">上传附件</el-button>
            </el-upload>
            <span class="tip">
              单个文件最大 {{ attachmentRule.maxSizeMb }}MB；支持 {{ attachmentRule.allowedExtensions.join(' / ') }}
            </span>
          </div>

          <el-table v-loading="attachmentLoading" :data="attachments" size="small" border style="margin-top: 10px">
            <el-table-column prop="fileName" label="文件名" min-width="200" show-overflow-tooltip />
            <el-table-column label="大小" width="100" align="center">
              <template #default="{ row }">{{ formatFileSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column prop="contentType" label="类型" width="160" show-overflow-tooltip />
            <el-table-column label="操作" width="150" align="center">
              <template #default="{ row }">
                <el-button link type="primary" @click="downloadAttachment(row)">下载</el-button>
                <el-button link type="danger" @click="removeAttachment(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">该页面还没有附件</div>
            </template>
          </el-table>
        </template>
        <el-empty v-else description="从左侧目录选择一个页面，或新建一个页面" :image-size="80" />
      </el-card>
    </div>

    <!-- ====================== 页面新增/编辑 ====================== -->
    <el-dialog v-model="pageFormOpen" :title="pageForm.pageId ? '编辑页面' : '新建页面'" width="720px" append-to-body destroy-on-close>
      <el-form :model="pageForm" label-width="110px">
        <el-form-item label="标题" required>
          <el-input v-model="pageForm.title" placeholder="页面标题" />
        </el-form-item>
        <el-form-item label="父页面">
          <el-tree-select
            v-model="pageForm.parentId"
            :data="parentOptions"
            node-key="pageId"
            :props="{ label: 'title', children: 'children' }"
            check-strictly
            default-expand-all
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="文档类型" required>
          <el-radio-group v-model="pageForm.docType">
            <el-radio value="PRD">PRD</el-radio>
            <el-radio value="PLAN">方案</el-radio>
            <el-radio value="MEETING">会议纪要</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="排序值">
          <el-input-number v-model="pageForm.sortOrder" :min="0" />
        </el-form-item>
        <el-form-item label="正文（Markdown）">
          <el-input v-model="pageForm.content" type="textarea" :rows="12" placeholder="# 标题&#10;&#10;正文内容" />
        </el-form-item>
        <el-form-item label="预览">
          <div class="md-body md-preview" v-html="renderMarkdown(pageForm.content || '')"></div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pageFormOpen = false">取 消</el-button>
        <el-button type="primary" :loading="pageSubmitting" @click="submitPageForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listWikiSpaces,
  wikiPageTree,
  getWikiPage,
  addWikiPage,
  editWikiPage,
  delWikiPage,
  listWikiAttachments,
  uploadWikiAttachment,
  downloadWikiAttachment,
  delWikiAttachment
} from '@/api/wiki'
import { buildPageTree, findSiblingDuplicate } from './pageTree'
import { createAttachmentRule, validateAttachment, formatFileSize } from './attachmentRule'
import { renderMarkdown } from '@/utils/markdown'

/* ------------------------------ 空间 ------------------------------ */
const spaces = ref([])
const spaceId = ref(undefined)

async function loadSpaces() {
  try {
    const res = await listWikiSpaces({ pageNum: 1, pageSize: 200 })
    spaces.value = res?.rows || res?.list || []
  } catch (e) {
    spaces.value = []
  }
  if (!spaceId.value) {
    // 无值时自动选中第一个可用空间，避免进入页面后所有操作按钮被禁用
    const first = spaces.value.find((s) => Number(s.status) === 0)
    if (first) {
      spaceId.value = first.spaceId
      loadTree()
    }
  }
}

function onSpaceChange() {
  currentPage.value = {}
  attachments.value = []
  loadTree()
}

/* ------------------------------ 页面树 ------------------------------ */
const treeLoading = ref(false)
const pages = ref([])
const tree = computed(() => buildPageTree(pages.value))

async function loadTree() {
  if (!spaceId.value) {
    pages.value = []
    return
  }
  treeLoading.value = true
  try {
    const res = await wikiPageTree(spaceId.value)
    pages.value = Array.isArray(res) ? res : res?.rows || res?.list || []
  } catch (e) {
    pages.value = []
  } finally {
    treeLoading.value = false
  }
}

/* ------------------------------ 页面详情 ------------------------------ */
const detailLoading = ref(false)
const currentPage = ref({})
const isAstPage = computed(() => currentPage.value?.sourceType === 'AST')

async function onNodeClick(data) {
  if (!data?.pageId) return
  detailLoading.value = true
  try {
    currentPage.value = (await getWikiPage(data.pageId)) || {}
  } catch (e) {
    currentPage.value = {}
  } finally {
    detailLoading.value = false
  }
  loadAttachments()
}

function docTypeLabel(docType) {
  if (docType === 'PRD') return 'PRD'
  if (docType === 'PLAN') return '方案'
  if (docType === 'MEETING') return '会议纪要'
  if (docType === 'CODE') return '代码文档'
  return docType || '-'
}

/* ------------------------------ 页面表单 ------------------------------ */
const pageFormOpen = ref(false)
const pageSubmitting = ref(false)
const defaultPageForm = () => ({
  pageId: undefined,
  spaceId: undefined,
  parentId: 0,
  title: '',
  docType: 'PRD',
  content: '',
  sortOrder: 0
})
const pageForm = ref(defaultPageForm())

/** 父页面下拉：根节点选项 + 页面树 */
const parentOptions = computed(() => [
  { pageId: 0, title: '（根页面）', children: buildPageTree(pages.value) }
])

function openPageForm(row, asChild = false) {
  const base = defaultPageForm()
  base.spaceId = spaceId.value
  if (row?.pageId && !asChild) {
    pageForm.value = { ...base, ...row, parentId: row.parentId ?? 0 }
  } else if (row?.pageId && asChild) {
    pageForm.value = { ...base, parentId: row.pageId }
  } else {
    pageForm.value = base
  }
  pageFormOpen.value = true
}

async function submitPageForm() {
  const form = pageForm.value
  if (!form.title?.trim()) {
    ElMessage.warning('页面标题不能为空')
    return
  }
  if (!form.docType) {
    ElMessage.warning('请选择文档类型')
    return
  }

  const parentId = Number(form.parentId) || 0
  const duplicate = findSiblingDuplicate(pages.value, {
    parentId,
    title: form.title,
    excludePageId: form.pageId
  })
  if (duplicate) {
    ElMessage.warning('同级已存在同名页面')
    return
  }

  pageSubmitting.value = true
  try {
    if (form.pageId) {
      await editWikiPage({
        pageId: form.pageId,
        title: form.title,
        docType: form.docType,
        content: form.content,
        parentId,
        sortOrder: form.sortOrder
      })
      ElMessage.success('修改成功')
    } else {
      await addWikiPage({
        spaceId: spaceId.value,
        parentId,
        title: form.title,
        docType: form.docType,
        content: form.content,
        sortOrder: form.sortOrder
      })
      ElMessage.success('创建成功')
    }
    pageFormOpen.value = false
    await loadTree()
    if (form.pageId) {
      await onNodeClick({ pageId: form.pageId })
    }
  } catch (e) {
    /* 统一提示 */
  } finally {
    pageSubmitting.value = false
  }
}

async function removePage() {
  const page = currentPage.value
  if (!page?.pageId) return
  try {
    await ElMessageBox.confirm(`删除页面「${page.title}」？仍包含子页面的页面会被拒绝删除。`, '提示', {
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await delWikiPage(page.pageId)
    ElMessage.success('删除成功')
    currentPage.value = {}
    attachments.value = []
    loadTree()
  } catch (e) {
    /* 统一提示 */
  }
}

/* ------------------------------ 附件 ------------------------------ */
const attachmentRule = reactive(createAttachmentRule())
const attachments = ref([])
const attachmentLoading = ref(false)
const uploading = ref(false)

async function loadAttachments() {
  if (!currentPage.value?.pageId) {
    attachments.value = []
    return
  }
  attachmentLoading.value = true
  try {
    const res = await listWikiAttachments(currentPage.value.pageId)
    attachments.value = Array.isArray(res) ? res : res?.rows || res?.list || []
  } catch (e) {
    attachments.value = []
  } finally {
    attachmentLoading.value = false
  }
}

async function onFileChange(file) {
  const raw = file?.raw || file
  const check = validateAttachment(raw, attachmentRule)
  if (!check.ok) {
    ElMessage.warning(check.message)
    return
  }
  if (!currentPage.value?.pageId) {
    ElMessage.warning('请先选择一个页面')
    return
  }
  uploading.value = true
  try {
    await uploadWikiAttachment(currentPage.value.pageId, raw)
    ElMessage.success('上传成功')
    await loadAttachments()
  } catch (e) {
    /* 统一提示 */
  } finally {
    uploading.value = false
  }
}

async function downloadAttachment(row) {
  try {
    const res = await downloadWikiAttachment(row.attachmentId)
    const blob = res?.data instanceof Blob ? res.data : res
    if (!(blob instanceof Blob)) {
      ElMessage.error('下载失败')
      return
    }
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = row.fileName || `attachment-${row.attachmentId}`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
  } catch (e) {
    /* 统一提示 */
  }
}

async function removeAttachment(row) {
  try {
    await ElMessageBox.confirm(`删除附件「${row.fileName}」？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await delWikiAttachment(row.attachmentId)
    ElMessage.success('删除成功')
    loadAttachments()
  } catch (e) {
    /* 统一提示 */
  }
}

onMounted(() => {
  loadSpaces()
})
</script>

<style scoped>
.wiki-doc-page {
  padding: 16px;
}
.space-bar {
  margin-bottom: 12px;
}
.doc-layout {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.tree-card {
  width: 300px;
  flex: none;
}
.detail-card {
  flex: 1;
  min-width: 0;
}
.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.tree-node {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.tree-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.detail-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.detail-title {
  font-size: 18px;
  font-weight: 600;
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.detail-actions {
  display: flex;
  gap: 8px;
}
.detail-meta {
  margin-bottom: 12px;
}
.attachment-bar {
  display: flex;
  align-items: center;
  gap: 10px;
}
.tip {
  font-size: 12px;
  color: #909399;
}
.empty-tip {
  padding: 14px 0;
  color: #909399;
  font-size: 13px;
}
.md-preview {
  width: 100%;
  max-height: 260px;
  overflow: auto;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 12px;
}
.md-body :deep(h1) {
  font-size: 20px;
  margin: 12px 0 8px;
  border-bottom: 1px solid #ebeef5;
  padding-bottom: 6px;
}
.md-body :deep(h2) {
  font-size: 17px;
  margin: 14px 0 8px;
  color: #409eff;
}
.md-body :deep(h3) {
  font-size: 15px;
  margin: 10px 0 6px;
}
.md-body :deep(p) {
  margin: 6px 0;
  line-height: 1.8;
}
.md-body :deep(ul),
.md-body :deep(ol) {
  padding-left: 24px;
  margin: 6px 0;
}
.md-body :deep(li) {
  margin: 3px 0;
}
.md-body :deep(table) {
  border-collapse: collapse;
  margin: 8px 0;
}
.md-body :deep(th),
.md-body :deep(td) {
  border: 1px solid #dcdfe6;
  padding: 6px 12px;
}
.md-body :deep(blockquote) {
  margin: 8px 0;
  padding: 6px 12px;
  border-left: 3px solid #409eff;
  background: #f5f7fa;
  color: #606266;
}
.md-body :deep(pre.hljs) {
  background: #282c34;
  color: #abb2bf;
  padding: 10px 12px;
  border-radius: 6px;
  overflow: auto;
}
</style>
