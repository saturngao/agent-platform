<template>
  <div class="wiki-code-page">
    <el-card shadow="never" class="search-card">
      <el-form :model="query" inline @submit.prevent>
        <el-form-item label="空间">
          <el-select v-model="query.spaceId" placeholder="全部空间" clearable filterable style="width: 220px" @change="getList">
            <el-option
              v-for="s in spaces"
              :key="s.spaceId"
              :label="`${s.spaceName}（${s.spaceCode}）`"
              :value="s.spaceId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="query.title" placeholder="页面标题关键字" clearable style="width: 180px" @keyup.enter="getList" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="getList">搜索</el-button>
          <el-button icon="Refresh" @click="resetQuery">重置</el-button>
          <el-button type="success" icon="Upload" @click="openImport">导入 AST 清单</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <div class="toolbar">
        <span class="tip">代码文档页面由 AST 清单导入生成，正文只读；重复导入同一清单只更新不新增</span>
      </div>

      <el-table v-loading="loading" :data="list" border stripe>
        <el-table-column prop="title" label="页面标题" min-width="240" show-overflow-tooltip />
        <el-table-column prop="spaceName" label="空间" width="160" show-overflow-tooltip />
        <el-table-column label="来源" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" type="warning">{{ row.sourceType || 'AST' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updateTime" label="更新时间" width="170" />
        <el-table-column label="操作" width="130" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openBlocks(row)">代码块</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">还没有代码文档页面，点击「导入 AST 清单」生成</div>
        </template>
      </el-table>

      <el-pagination
        class="pager"
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        @change="getList"
      />
    </el-card>

    <!-- ====================== AST 块列表 ====================== -->
    <el-drawer v-model="blockOpen" :title="`代码块 · ${currentPage.title || ''}`" size="70%" destroy-on-close>
      <div class="toolbar">
        <el-select v-model="blockQuery.status" placeholder="全部状态" clearable style="width: 140px" @change="loadBlocks">
          <el-option label="有效" value="ACTIVE" />
          <el-option label="已失效" value="STALE" />
        </el-select>
        <el-button icon="Refresh" size="small" @click="loadBlocks">刷新</el-button>
        <span class="tip">失效块保留记录但不参与有效集合</span>
      </div>

      <el-table v-loading="blockLoading" :data="blocks" size="small" border>
        <el-table-column prop="blockKey" label="块标识" min-width="260" show-overflow-tooltip />
        <el-table-column prop="relPath" label="相对路径" min-width="200" show-overflow-tooltip />
        <el-table-column prop="symbol" label="符号" width="160" show-overflow-tooltip />
        <el-table-column prop="symbolKind" label="符号类型" width="110" />
        <el-table-column label="行区间" width="110" align="center">
          <template #default="{ row }">{{ row.startLine }} - {{ row.endLine }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'STALE' ? 'info' : 'success'">
              {{ row.status === 'STALE' ? '已失效' : '有效' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="内容" width="100" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewBlock(row)">查看</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">该页面还没有代码块</div>
        </template>
      </el-table>
    </el-drawer>

    <!-- ====================== 块内容 ====================== -->
    <el-dialog v-model="blockDetailOpen" :title="currentBlock.blockKey || '代码块'" width="820px" append-to-body>
      <el-descriptions :column="3" border size="small" style="margin-bottom: 12px">
        <el-descriptions-item label="相对路径">{{ currentBlock.relPath || '-' }}</el-descriptions-item>
        <el-descriptions-item label="语言">{{ currentBlock.lang || '-' }}</el-descriptions-item>
        <el-descriptions-item label="模块">{{ currentBlock.module || '-' }}</el-descriptions-item>
        <el-descriptions-item label="符号">{{ currentBlock.symbol || '-' }}</el-descriptions-item>
        <el-descriptions-item label="符号类型">{{ currentBlock.symbolKind || '-' }}</el-descriptions-item>
        <el-descriptions-item label="行区间">{{ currentBlock.startLine }} - {{ currentBlock.endLine }}</el-descriptions-item>
        <el-descriptions-item label="类签名" :span="3">{{ currentBlock.classSignature || '-' }}</el-descriptions-item>
      </el-descriptions>
      <pre class="code-block">{{ currentBlock.content || '' }}</pre>
      <template #footer>
        <el-button @click="blockDetailOpen = false">关 闭</el-button>
      </template>
    </el-dialog>

    <!-- ====================== AST 清单导入 ====================== -->
    <el-dialog v-model="importOpen" title="导入 AST 清单" width="760px" append-to-body destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="清单为 JSON：{ repoId, commitId, blocks: [{ relPath, lang, module, symbol, symbolKind, classSignature, structuralId, startLine, endLine, content, contentHash }] }"
        description="字段缺失或命中排除路径（node_modules / dist / target / .git / data / code-rag）时整批拒绝。"
        style="margin-bottom: 12px"
      />
      <el-form :model="importForm" label-width="110px">
        <el-form-item label="目标空间">
          <el-select
            v-model="importForm.spaceId"
            placeholder="默认为当前筛选空间；不选时由后端自动选择唯一的代码空间"
            clearable
            filterable
            style="width: 100%"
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
        <el-form-item label="仓库标识" required>
          <el-input v-model="importForm.repoId" placeholder="如：agent-platform" />
        </el-form-item>
        <el-form-item label="提交标识">
          <el-input v-model="importForm.commitId" placeholder="可选，如：abc1234" />
        </el-form-item>
        <el-form-item label="清单 JSON" required>
          <el-input v-model="importForm.blocksText" type="textarea" :rows="12" placeholder='[{"relPath":"src/Main.java", ...}]' />
        </el-form-item>
        <el-form-item label="选择文件">
          <input type="file" accept=".json,application/json" @change="onManifestFile" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="importOpen = false">取 消</el-button>
        <el-button type="primary" :loading="importing" @click="submitImport">导 入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listWikiSpaces, listWikiPages, listWikiAstBlocks, importWikiAstManifest } from '@/api/wiki'

/* ------------------------------ 空间 ------------------------------ */
const spaces = ref([])

async function loadSpaces() {
  try {
    const res = await listWikiSpaces({ pageNum: 1, pageSize: 200 })
    spaces.value = res?.rows || res?.list || []
  } catch (e) {
    spaces.value = []
  }
  if (query.spaceId == null) {
    // 无值时自动选中第一个可用空间，避免进入页面后需要手动筛选
    const first = spaces.value.find((s) => Number(s.status) === 0)
    if (first) query.spaceId = first.spaceId
  }
}

/* ------------------------------ 代码文档页面列表 ------------------------------ */
const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, spaceId: undefined, docType: undefined, sourceType: 'AST', title: '' })

async function getList() {
  loading.value = true
  try {
    const res = await listWikiPages(query)
    list.value = res?.rows || res?.list || []
    total.value = Number(res?.total || 0)
  } catch (e) {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function resetQuery() {
  query.spaceId = undefined
  query.title = ''
  query.pageNum = 1
  getList()
}

/* ------------------------------ AST 块 ------------------------------ */
const blockOpen = ref(false)
const blockLoading = ref(false)
const currentPage = ref({})
const blocks = ref([])
const blockQuery = reactive({ pageId: undefined, status: undefined })

async function openBlocks(row) {
  currentPage.value = row
  blockQuery.pageId = row.pageId
  blockQuery.status = undefined
  blockOpen.value = true
  await loadBlocks()
}

async function loadBlocks() {
  if (!blockQuery.pageId) return
  blockLoading.value = true
  try {
    const res = await listWikiAstBlocks({ pageId: blockQuery.pageId, status: blockQuery.status })
    blocks.value = Array.isArray(res) ? res : res?.rows || res?.list || []
  } catch (e) {
    blocks.value = []
  } finally {
    blockLoading.value = false
  }
}

const blockDetailOpen = ref(false)
const currentBlock = ref({})

function viewBlock(row) {
  currentBlock.value = row
  blockDetailOpen.value = true
}

/* ------------------------------ 清单导入 ------------------------------ */
const importOpen = ref(false)
const importing = ref(false)
const importForm = reactive({ spaceId: undefined, repoId: '', commitId: '', blocksText: '' })

function openImport() {
  // 默认带入当前筛选空间，避免后端因找不到代码空间而拒绝
  importForm.spaceId = query.spaceId ?? undefined
  importOpen.value = true
}

function onManifestFile(event) {
  const file = event?.target?.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    importForm.blocksText = String(reader.result || '')
  }
  reader.readAsText(file)
}

async function submitImport() {
  const repoId = importForm.repoId?.trim()
  if (!repoId) {
    ElMessage.warning('仓库标识不能为空')
    return
  }
  if (!importForm.blocksText?.trim()) {
    ElMessage.warning('请填写或选择清单 JSON')
    return
  }

  let parsed
  try {
    parsed = JSON.parse(importForm.blocksText)
  } catch (e) {
    ElMessage.error('清单 JSON 解析失败')
    return
  }

  const blocks = Array.isArray(parsed) ? parsed : parsed?.blocks
  if (!Array.isArray(blocks) || blocks.length === 0) {
    ElMessage.error('清单中没有任何代码块')
    return
  }

  importing.value = true
  try {
    const res = await importWikiAstManifest({
      spaceId: importForm.spaceId ?? undefined,
      repoId,
      commitId: importForm.commitId?.trim() || undefined,
      blocks
    })
    ElMessage.success(
      `导入完成：新建页面 ${res?.pagesCreated ?? 0}，更新页面 ${res?.pagesUpdated ?? 0}，` +
        `写入块 ${res?.blocksUpserted ?? 0}，失效块 ${res?.blocksStaled ?? 0}`
    )
    importOpen.value = false
    getList()
  } catch (e) {
    /* 统一提示 */
  } finally {
    importing.value = false
  }
}

onMounted(async () => {
  await loadSpaces()
  getList()
})
</script>

<style scoped>
.wiki-code-page {
  padding: 16px;
}
.search-card {
  margin-bottom: 12px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.tip {
  margin-left: auto;
  font-size: 12px;
  color: #909399;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
.empty-tip {
  padding: 18px 0;
  color: #909399;
  font-size: 13px;
}
.code-block {
  max-height: 420px;
  overflow: auto;
  background: #f6f8fa;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 10px 12px;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
  margin: 0;
}
</style>
