<template>
  <div class="wiki-page-container" v-loading="loading">
    <!-- ==================== 左侧：页面树 + 搜索 ==================== -->
    <div class="wiki-side">
      <div class="wiki-side-head">
        <el-link type="primary" @click="goSpaceList">{{ space?.name || spaceKey }}</el-link>
        <el-tag size="small" :type="space?.visibility === 'PRIVATE' ? 'info' : 'success'">
          {{ space?.visibility === 'PRIVATE' ? '私有' : '公开' }}
        </el-tag>
      </div>
      <div class="wiki-search">
        <el-input v-model="searchKw" placeholder="搜索页面…" clearable :prefix-icon="Search"
          @keyup.enter="doSearch" @clear="searchResults = []" />
      </div>

      <!-- 搜索结果列表（覆盖树） -->
      <div v-if="searchResults" class="wiki-search-results">
        <div class="result-head">
          <span>搜索结果（{{ searchResults.length }}）</span>
          <el-button link size="small" @click="clearSearch">关闭</el-button>
        </div>
        <div v-for="r in searchResults" :key="r.pageId" class="result-item" @click="openPage(r.pageId)">
          <div class="result-title">{{ r.title }}</div>
          <div class="result-breadcrumb">{{ r.breadcrumbText || r.spaceKey }}</div>
          <div class="result-time">{{ r.updateTime || '' }}</div>
        </div>
        <div v-if="!searchResults.length" class="empty-tip" style="padding: 16px">无匹配页面</div>
      </div>

      <!-- 页面树 -->
      <div v-else class="wiki-tree">
        <div class="tree-toolbar">
          <span>页面</span>
          <span v-if="canWrite">
            <el-button link size="small" :icon="Plus" @click="openCreate(0)">新建</el-button>
          </span>
        </div>
        <el-tree
          ref="treeRef"
          :data="treeData"
          node-key="pageId"
          :props="{ label: 'title', children: 'children' }"
          :expand-on-click-node="false"
          highlight-current
          default-expand-all
          draggable
          :allow-drop="(d, t, pos) => canWrite && pos !== 'inner' && d.parent?.key === t.parent?.key"
          @node-drop="handleTreeNodeDrop"
          @node-contextmenu="(e, node) => openContext(e, node)"
        >
          <template #default="{ node, data }">
            <span class="tree-node">
              <span class="tree-node-title" @click="openPage(data.pageId)">{{ node.label }}</span>
              <span v-if="canWrite" class="tree-node-actions" @click.stop>
                <el-button link size="small" :icon="Plus" @click="openCreate(data.pageId)" title="新建子页" />
                <el-button link size="small" :icon="Delete" @click="handleDeletePage(data)" title="删除" />
              </span>
            </span>
          </template>
        </el-tree>
      </div>

      <!-- 右键菜单 -->
      <div v-show="ctxMenu.show" class="ctx-menu" :style="{ left: ctxMenu.x + 'px', top: ctxMenu.y + 'px' }">
        <div v-if="canWrite" class="ctx-item" @click="ctxItemAction(() => openCreate(ctxMenu.node?.pageId))">新建子页面</div>
        <div v-if="canWrite" class="ctx-item" @click="ctxItemAction(() => openPage(ctxMenu.node?.pageId))">打开此页</div>
        <div v-if="canWrite" class="ctx-item danger" @click="ctxItemAction(() => handleDeletePage(ctxMenu.node))">删除此页</div>
      </div>
    </div>

    <!-- ==================== 右侧：阅读 / 编辑 ==================== -->
    <div class="wiki-main">
      <!-- 阅读视图 -->
      <el-card v-if="!isEdit && page" shadow="never" class="wiki-main-card">
        <div class="read-head">
          <!-- 面包屑（可点击导航） -->
          <el-breadcrumb separator="/" class="wiki-breadcrumb">
            <el-breadcrumb-item>
              <el-link type="primary" @click="goSpaceList">{{ spaceKey }}</el-link>
            </el-breadcrumb-item>
            <el-breadcrumb-item v-for="c in breadcrumbItems" :key="c.pageId">
              <el-link :type="c.pageId === page.pageId ? '' : 'primary'" @click="openPage(c.pageId)">{{ c.title }}</el-link>
            </el-breadcrumb-item>
          </el-breadcrumb>
          <div class="read-actions" v-if="canWrite">
            <el-button size="small" type="primary" :icon="Edit" @click="startEdit">编辑</el-button>
          </div>
        </div>

        <h2 class="read-title">{{ page.title }}</h2>
        <div class="read-meta">
          版本 {{ page.version }} · 最后编辑于 {{ page.updateTime || page.createTime }} 由
          {{ page.lastEditorName || page.updateBy || page.createBy || '-' }}
        </div>

        <!-- 历史版本只读提示 -->
        <el-alert v-if="viewingVersion" type="warning" :closable="false" class="version-alert">
          当前查看：版本 {{ viewingVersion.version }}（历史版本），
          <el-link type="primary" @click="viewingVersion = null">返回最新版本</el-link>
        </el-alert>

        <!-- v-html 渲染净化后的 HTML（服务端已净化，读路径信任库内内容） -->
        <div class="wiki-content" v-html="viewingVersion ? viewingVersion.content : page.content"></div>
        <div v-if="!(viewingVersion ? viewingVersion.content : page.content)" class="empty-tip">暂无内容</div>

        <el-divider />

        <!-- 附件列表 -->
        <div class="attach-title-row">
          <h4 class="section-title">附件（{{ attachments.length }}）</h4>
          <el-upload
            v-if="canWrite"
            :show-file-list="false"
            :http-request="(opt) => doUpload(opt.file, 'FILE')"
            multiple
          >
            <el-button size="small" :icon="Upload">上传附件</el-button>
          </el-upload>
        </div>
        <el-table :data="attachments" border size="small">
          <el-table-column label="文件名" prop="fileName" min-width="180" show-overflow-tooltip />
          <el-table-column label="大小" width="110" align="right">
            <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column label="上传人" prop="uploaderName" width="110" />
          <el-table-column label="上传时间" prop="createTime" width="170" align="center" />
          <el-table-column label="操作" width="140" align="center">
            <template #default="{ row }">
              <el-button link type="primary" @click="downloadAtt(row)">下载</el-button>
              <el-button v-if="canRemoveAttach" link type="danger" @click="removeAtt(row)">删除</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <div class="empty-tip">暂无附件</div>
          </template>
        </el-table>

        <!-- 版本历史抽屉（任务 6.6） -->
        <el-drawer v-model="versionDrawer" title="版本历史" size="420px" append-to-body>
          <div v-loading="versionsLoading">
            <div v-for="v in versions" :key="v.version" class="version-item" @click="viewVersion(v)">
              <div class="version-head">
                <el-tag size="small" :type="v.version === page.version ? 'success' : 'info'">版本 {{ v.version }}</el-tag>
                <span v-if="v.version === page.version" class="version-current">当前</span>
              </div>
              <div class="version-meta">
                {{ v.createTime }} · {{ v.editorName || v.createBy }}
              </div>
              <div v-if="v.changeNote" class="version-note">{{ v.changeNote }}</div>
            </div>
            <div v-if="!versions.length" class="empty-tip">暂无版本</div>
          </div>
        </el-drawer>
        <div class="version-entry">
          <el-button size="small" :icon="Clock" @click="openVersions">版本历史</el-button>
        </div>
      </el-card>

      <!-- 编辑视图（?mode=edit，任务 6.5） -->
      <el-card v-if="isEdit" shadow="never" class="wiki-main-card">
        <div class="edit-head">
          <el-breadcrumb separator="/" class="wiki-breadcrumb">
            <el-breadcrumb-item>{{ spaceKey }}</el-breadcrumb-item>
          </el-breadcrumb>
          <el-button size="small" :icon="Close" @click="cancelEdit">取消</el-button>
        </div>

        <el-form label-position="top">
          <el-form-item label="标题" required>
            <el-input v-model="editForm.title" placeholder="页面标题（1-200 字符）" maxlength="200" show-word-limit />
          </el-form-item>
          <el-form-item label="正文">
            <!-- wangEditor 动态加载：阅读视图不引入编辑器代码 -->
            <RichTextEditor
              v-if="editorReady"
              v-model:html="editForm.content"
              :space-id="spaceId"
              :page-id="page?.pageId || 0"
            />
          </el-form-item>
          <el-form-item label="修改说明（可选）">
            <el-input v-model="editForm.changeNote" placeholder="如：补充部署步骤" maxlength="200" />
          </el-form-item>
        </el-form>

        <div class="edit-actions">
          <el-button @click="cancelEdit">取 消</el-button>
          <el-button type="primary" :loading="saving" @click="submitSave">保 存</el-button>
        </div>
      </el-card>
    </div>

    <!-- 新建页面对话框 -->
    <el-dialog v-model="createOpen" title="新建页面" width="480px" append-to-body destroy-on-close>
      <el-form :model="createForm" label-width="90px">
        <el-form-item label="父页面">
          <el-input :model-value="createParentTitle || '（根级）'" disabled />
        </el-form-item>
        <el-form-item label="标题" required>
          <el-input v-model="createForm.title" placeholder="如 项目概述" maxlength="200" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createOpen = false">取 消</el-button>
        <el-button type="primary" :loading="creating" @click="submitCreate">创 建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch, defineAsyncComponent, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Plus, Delete, Edit, Close, Upload, Clock } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import {
  getSpaceByKey, pageTree, breadcrumb, getPage, createPage, updatePage, movePage,
  searchPages, pageVersions, pageVersion, delPage, sortPages,
  listAttachments, uploadAttachments, downloadAttachment, delAttachment
} from '@/api/wiki'
import { useUserStore } from '@/stores/modules/user'

/** wangEditor 封装：动态 import()，阅读视图不加载编辑器代码（约 500KB+） */
const RichTextEditor = defineAsyncComponent(() => import('@/views/wiki/components/RichTextEditor.vue'))

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const loading = ref(false)
const saving = ref(false)
const creating = ref(false)
const space = ref(null)
const spaceKey = computed(() => route.params.spaceKey || '')
const spaceId = computed(() => space.value?.spaceId)
const treeRef = ref()

/* 页面与树 */
const page = ref(null)
const treeRows = ref([])
const breadcrumbItems = ref([])
const attachments = ref([])

/* 搜索（任务 6.6） */
const searchKw = ref('')
const searchResults = ref(null)

/* 版本历史（任务 6.6） */
const versionDrawer = ref(false)
const versionsLoading = ref(false)
const versions = ref([])
const viewingVersion = ref(null)

/* 编辑态（?mode=edit，任务 6.5） */
const isEdit = computed(() => route.query.mode === 'edit')
const editorReady = ref(false)
const editForm = ref({ title: '', content: '', changeNote: '', baseVersion: undefined })

/* 新建 */
const createOpen = ref(false)
const createForm = ref({ title: '' })
const createParentId = ref(0)
const createParentTitle = ref('')

/* 右键菜单 */
const ctxMenu = reactive({ show: false, x: 0, y: 0, node: null })

function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canWrite = computed(() =>
  hasPerm('wiki:page:edit') && (userStore.roles?.includes('admin') || ['ADMIN', 'MEMBER'].includes(space.value?.myRole))
)
const canRemoveAttach = computed(() => hasPerm('wiki:attach:remove') && canWrite.value)

/* 树数据组装（平铺 → 树） */
const treeData = computed(() => {
  const map = new Map()
  const roots = []
  treeRows.value.forEach((p) => map.set(p.pageId, { ...p, children: [] }))
  map.forEach((node) => {
    if (node.parentId && map.has(node.parentId)) {
      map.get(node.parentId).children.push(node)
    } else {
      roots.push(node)
    }
  })
  return roots
})

/* ==================== 加载 ==================== */

function loadSpace() {
  return getSpaceByKey(spaceKey.value).then((res) => {
    space.value = res
    return res
  })
}

function loadTree() {
  if (!spaceId.value) return Promise.resolve()
  return pageTree(spaceId.value).then((res) => {
    treeRows.value = res || []
  })
}

function loadPage(pageId) {
  loading.value = true
  Promise.all([getPage(pageId), breadcrumb(pageId), listAttachments(pageId)])
    .then(([p, crumbs, atts]) => {
      page.value = p
      breadcrumbItems.value = (crumbs || []).slice(0, -1) // 最后一个即自身
      attachments.value = atts || []
      viewingVersion.value = null
    })
    .finally(() => {
      loading.value = false
    })
  nextTick(() => treeRef.value?.setCurrentKey(pageId))
}

/** 进入空间：无 pageId 时跳首页 */
function enterSpace() {
  loading.value = true
  Promise.all([loadSpace(), loadTree()])
    .finally(() => {
      loading.value = false
    })
  if (route.params.pageId) {
    // 详情路由带 pageId 时直接打开
    loadPage(Number(route.params.pageId))
  } else if (!route.query.homeLoaded) {
    // 无 pageId：跳到空间首页（第一个根级页面）
    import('@/api/wiki').then(async ({ pageHome }) => {
      try {
        const home = await pageHome(spaceId.value)
        if (home && home.homePageId) {
          router.replace(`/wiki/page/${spaceKey.value}/${home.homePageId}`)
          return
        }
        // 无页面：停在空态（树上有"新建"按钮）
        page.value = null
      } catch (e) {
        page.value = null
      }
    })
  }
}

function openPage(pageId) {
  router.push(`/wiki/page/${spaceKey.value}/${pageId}`)
}

function goSpaceList() {
  router.push('/wiki/space')
}

/* ==================== 搜索 ==================== */

async function doSearch() {
  if (!searchKw.value.trim()) {
    clearSearch()
    return
  }
  try {
    const res = await searchPages(searchKw.value.trim(), spaceId.value)
    searchResults.value = (res || []).map((r) => ({
      ...r,
      breadcrumbText: r.breadcrumb || ''
    }))
  } catch (e) {
    searchResults.value = []
  }
}

function clearSearch() {
  searchKw.value = ''
  searchResults.value = null
}

/* ==================== 版本历史 ==================== */

function openVersions() {
  if (!page.value) return
  versionDrawer.value = true
  versionsLoading.value = true
  pageVersions(page.value.pageId)
    .then((res) => { versions.value = res || [] })
    .finally(() => { versionsLoading.value = false })
}

function viewVersion(v) {
  if (!page.value) return
  versionsLoading.value = true
  pageVersion(page.value.pageId, v.version)
    .then((res) => {
      viewingVersion.value = res
      versionDrawer.value = false
    })
    .finally(() => { versionsLoading.value = false })
}

/* ==================== 编辑态 ==================== */

function startEdit() {
  if (!page.value) return
  router.replace({ query: { ...route.query, mode: 'edit' } })
}

function cancelEdit() {
  router.replace({ query: { ...route.query, mode: undefined } })
}

watch(isEdit, (editing) => {
  if (editing && page.value) {
    editForm.value = {
      title: page.value.title,
      content: page.value.content || '',
      changeNote: '',
      baseVersion: page.value.version
    }
    editorReady.value = true
  } else {
    editorReady.value = false
    editForm.value = { title: '', content: '', changeNote: '', baseVersion: undefined }
  }
})

function submitSave() {
  if (!editForm.value.title.trim()) {
    ElMessage.warning('请填写页面标题')
    return
  }
  saving.value = true
  updatePage({
    pageId: page.value.pageId,
    baseVersion: editForm.value.baseVersion,
    title: editForm.value.title,
    content: editForm.value.content,
    changeNote: editForm.value.changeNote || undefined
  })
    .then(() => {
      ElMessage.success('保存成功')
      cancelEdit()
      loadPage(page.value.pageId)
      loadTree()
    })
    .catch((e) => {
      // 冲突时后端返回"页面已被他人修改，请刷新后重试"，由拦截器弹出；此处仅停止 loading
    })
    .finally(() => {
      saving.value = false
    })
}

/* ==================== 新建 ==================== */

function openCreate(parentId) {
  createParentId.value = parentId || 0
  const parent = treeRows.value.find((p) => p.pageId === createParentId.value)
  createParentTitle.value = parent ? parent.title : ''
  createForm.value = { title: '' }
  createOpen.value = true
}

function submitCreate() {
  if (!createForm.value.title.trim()) {
    ElMessage.warning('请填写页面标题')
    return
  }
  creating.value = true
  createPage({
    spaceId: spaceId.value,
    parentId: createParentId.value,
    title: createForm.value.title,
    content: ''
  })
    .then((res) => {
      ElMessage.success('创建成功')
      createOpen.value = false
      loadTree()
      openPage(res.pageId)
    })
    .finally(() => {
      creating.value = false
    })
}

/* ==================== 删除 ==================== */

function handleDeletePage(data) {
  ElMessageBox.confirm(
    `删除页面「${data.title}」将级联删除其全部子页面与版本记录，确认删除？`,
    '警告',
    { type: 'warning' }
  ).then(() => {
    delPage(data.pageId).then(() => {
      ElMessage.success('删除成功')
      loadTree()
      // 当前页被删则回到空间首页
      if (page.value && page.value.pageId === data.pageId) {
        router.replace(`/wiki/page/${spaceKey.value}`)
      }
    })
  })
}

/* ==================== 树拖拽（同级排序） ==================== */

function handleTreeNodeDrop(dragNode, dropNode, position) {
  // 只允许同级 prev/next 拖拽（allow-drop 已限制）
  const parentId = dragNode.data.parentId || 0
  const ordered = (dragNode.parent?.childNodes || []).map((n) => n.data.pageId)
  sortPages({ spaceId: spaceId.value, parentId, orderedPageIds: ordered })
    .then(() => loadTree())
    .catch(() => loadTree())
}

/* ==================== 附件 ==================== */

function doUpload(file, usage) {
  if (!page.value) return Promise.resolve()
  return uploadAttachments(spaceId.value, page.value.pageId, usage, [file])
    .then(() => {
      ElMessage.success('上传成功')
      listAttachments(page.value.pageId).then((res) => {
        attachments.value = res || []
      })
    })
}

async function downloadAtt(row) {
  try {
    const blob = await downloadAttachment(row.attachmentId)
    const url = window.URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.fileName || 'attachment'
    a.click()
    window.URL.revokeObjectURL(url)
  } catch (e) {
    // 拦截器已提示
  }
}

function removeAtt(row) {
  ElMessageBox.confirm(`确认删除附件「${row.fileName}」？`, '提示', { type: 'warning' }).then(() => {
    delAttachment(row.attachmentId).then(() => {
      ElMessage.success('已删除')
      listAttachments(page.value.pageId).then((res) => {
        attachments.value = res || []
      })
    })
  })
}

function formatSize(bytes) {
  if (bytes == null) return '-'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

/* ==================== 右键菜单 ==================== */

function openContext(e, node) {
  if (!canWrite.value) return
  e.preventDefault()
  ctxMenu.show = true
  ctxMenu.x = e.clientX
  ctxMenu.y = e.clientY
  ctxMenu.node = { ...node.data }
}

/** 右键菜单项点击：执行动作并关闭菜单 */
function ctxItemAction(action) {
  ctxMenu.show = false
  if (typeof action === 'function') action()
}

/* ==================== 路由与生命周期 ==================== */

watch(
  () => [route.params.spaceKey, route.params.pageId],
  ([newKey, newPageId], [oldKey]) => {
    if (newKey && newKey !== oldKey) {
      enterSpace()
    } else if (newPageId) {
      loadPage(Number(newPageId))
    }
  }
)

onMounted(() => {
  enterSpace()
})
</script>

<style scoped>
.wiki-page-container {
  display: flex;
  gap: 16px;
  height: calc(100vh - 110px);
  align-items: stretch;
}
.wiki-side {
  width: 300px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  position: relative;
}
.wiki-side-head {
  padding: 12px 14px 4px;
  display: flex;
  align-items: center;
  gap: 8px;
  justify-content: space-between;
}
.wiki-search {
  padding: 8px 12px;
}
.wiki-tree {
  flex: 1;
  overflow-y: auto;
  padding: 4px 12px 12px;
}
.tree-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: #909399;
  font-size: 13px;
  margin: 4px 0;
}
.tree-node {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  overflow: hidden;
}
.tree-node-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tree-node-actions {
  opacity: 0;
  transition: opacity 0.15s;
}
.tree-node:hover .tree-node-actions {
  opacity: 1;
}
.wiki-main {
  flex: 1;
  overflow-y: auto;
  min-width: 0;
}
.wiki-main-card {
  min-height: 100%;
}
.read-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.read-title {
  margin: 8px 0 4px;
}
.read-meta {
  color: #909399;
  font-size: 12px;
  margin-bottom: 12px;
}
.version-alert {
  margin-bottom: 12px;
}
.wiki-content {
  line-height: 1.7;
  word-break: break-word;
}
.wiki-content table {
  width: 100%;
}
.wiki-content blockquote p {
  margin: 4px 0;
}
.attach-title-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.version-entry {
  margin-top: 12px;
}
.version-item {
  padding: 10px;
  border: 1px solid #eee;
  border-radius: 4px;
  margin-bottom: 8px;
  cursor: pointer;
}
.version-item:hover {
  border-color: #409eff;
}
.version-head {
  display: flex;
  align-items: center;
  gap: 8px;
}
.version-current {
  color: #67c23a;
  font-size: 12px;
}
.version-meta {
  color: #909399;
  font-size: 12px;
  margin-top: 4px;
}
.version-note {
  color: #606266;
  font-size: 13px;
  margin-top: 4px;
}
.edit-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}
.edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 8px;
}
.wiki-search-results {
  flex: 1;
  overflow-y: auto;
  padding: 8px 12px;
}
.result-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: #909399;
  font-size: 13px;
  margin-bottom: 6px;
}
.result-item {
  padding: 8px 10px;
  border: 1px solid #eee;
  border-radius: 4px;
  margin-bottom: 6px;
  cursor: pointer;
}
.result-item:hover {
  border-color: #409eff;
}
.result-title {
  font-weight: 500;
}
.result-breadcrumb {
  color: #909399;
  font-size: 12px;
  margin-top: 2px;
}
.result-time {
  color: #c0c4cc;
  font-size: 12px;
  margin-top: 2px;
}
.ctx-menu {
  position: fixed;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.12);
  padding: 4px 0;
  z-index: 2000;
  min-width: 120px;
}
.ctx-item {
  padding: 6px 14px;
  font-size: 13px;
  cursor: pointer;
}
.ctx-item:hover {
  background: #f5f7fa;
  color: #409eff;
}
.ctx-item.danger:hover {
  color: #f56c6c;
}
.section-title {
  margin: 0;
}
</style>
