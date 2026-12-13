<template>
  <div class="wiki-space-page">
    <el-card shadow="never" class="search-card">
      <el-form :model="query" inline @submit.prevent>
        <el-form-item label="空间标识">
          <el-input v-model="query.spaceCode" placeholder="空间标识" clearable style="width: 180px" @keyup.enter="getList" />
        </el-form-item>
        <el-form-item label="空间名称">
          <el-input v-model="query.spaceName" placeholder="空间名称" clearable style="width: 180px" @keyup.enter="getList" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="query.status" placeholder="全部" clearable style="width: 120px">
            <el-option label="正常" :value="0" />
            <el-option label="停用" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="getList">搜索</el-button>
          <el-button icon="Refresh" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card shadow="never">
      <div class="toolbar">
        <el-button type="primary" icon="Plus" @click="openForm()">新建空间</el-button>
        <el-button icon="Refresh" @click="getList">刷新</el-button>
        <span class="tip">空间是文档的归属容器；停用的空间不能新建页面，仍包含页面的空间不能删除</span>
      </div>

      <el-table v-loading="loading" :data="list" border stripe>
        <el-table-column prop="spaceCode" label="空间标识" width="160" show-overflow-tooltip />
        <el-table-column prop="spaceName" label="空间名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="空间类型" width="120" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.spaceType === 'CODE' ? 'warning' : 'primary'">
              {{ spaceTypeLabel(row.spaceType) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="Number(row.status) === 0 ? 'success' : 'info'">
              {{ Number(row.status) === 0 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="说明" min-width="200" show-overflow-tooltip />
        <el-table-column label="操作" width="210" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="warning" icon="Edit" @click="openForm(row)">编辑</el-button>
            <el-button
              link
              :type="Number(row.status) === 0 ? 'info' : 'success'"
              @click="toggleStatus(row)"
            >
              {{ Number(row.status) === 0 ? '停用' : '启用' }}
            </el-button>
            <el-button link type="danger" icon="Delete" @click="removeSpace(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="empty-tip">还没有空间，点击「新建空间」创建一个，然后就可以写文档了</div>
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

    <!-- ====================== 空间新增/编辑 ====================== -->
    <el-dialog v-model="formOpen" :title="form.spaceId ? '编辑空间' : '新建空间'" width="560px" append-to-body destroy-on-close>
      <el-form :model="form" label-width="110px">
        <el-form-item label="空间标识" required>
          <el-input v-model="form.spaceCode" :disabled="!!form.spaceId" placeholder="如：PRD，创建后不可修改" />
        </el-form-item>
        <el-form-item label="空间名称" required>
          <el-input v-model="form.spaceName" placeholder="如：产品文档空间" />
        </el-form-item>
        <el-form-item label="空间类型">
          <el-radio-group v-model="form.spaceType">
            <el-radio value="PROJECT">项目文档</el-radio>
            <el-radio value="CODE">代码文档</el-radio>
          </el-radio-group>
          <div class="form-tip">代码文档空间用于承载 AST 导入生成的代码文档页面。</div>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="这个空间放什么内容" />
        </el-form-item>
        <el-form-item v-if="form.spaceId" label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :value="0">正常</el-radio>
            <el-radio :value="1">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listWikiSpaces, addWikiSpace, editWikiSpace, delWikiSpace } from '@/api/wiki'

/* ------------------------------ 列表 ------------------------------ */
const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 10, spaceCode: '', spaceName: '', status: undefined })

async function getList() {
  loading.value = true
  try {
    const res = await listWikiSpaces(query)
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
  query.spaceCode = ''
  query.spaceName = ''
  query.status = undefined
  query.pageNum = 1
  getList()
}

function spaceTypeLabel(type) {
  return type === 'CODE' ? '代码文档' : '项目文档'
}

/* ------------------------------ 表单 ------------------------------ */
const formOpen = ref(false)
const submitLoading = ref(false)
const defaultForm = () => ({
  spaceId: undefined,
  spaceCode: '',
  spaceName: '',
  spaceType: 'PROJECT',
  description: '',
  status: 0
})
const form = ref(defaultForm())

function openForm(row) {
  const base = defaultForm()
  if (row) {
    form.value = { ...base, ...row, status: Number(row.status ?? 0) }
  } else {
    form.value = base
  }
  formOpen.value = true
}

async function submitForm() {
  if (!form.value.spaceCode?.trim()) {
    ElMessage.warning('空间标识不能为空')
    return
  }
  if (!form.value.spaceName?.trim()) {
    ElMessage.warning('空间名称不能为空')
    return
  }
  submitLoading.value = true
  try {
    if (form.value.spaceId) {
      await editWikiSpace({
        spaceId: form.value.spaceId,
        spaceName: form.value.spaceName,
        spaceType: form.value.spaceType,
        description: form.value.description,
        status: form.value.status
      })
      ElMessage.success('修改成功')
    } else {
      await addWikiSpace({
        spaceCode: form.value.spaceCode,
        spaceName: form.value.spaceName,
        spaceType: form.value.spaceType,
        description: form.value.description
      })
      ElMessage.success('创建成功')
    }
    formOpen.value = false
    getList()
  } catch (e) {
    /* 统一提示 */
  } finally {
    submitLoading.value = false
  }
}

/* ------------------------------ 停用 / 启用 / 删除 ------------------------------ */
async function toggleStatus(row) {
  const next = Number(row.status) === 0 ? 1 : 0
  try {
    await editWikiSpace({
      spaceId: row.spaceId,
      spaceName: row.spaceName,
      spaceType: row.spaceType,
      description: row.description,
      status: next
    })
    ElMessage.success(next === 1 ? '已停用' : '已启用')
    getList()
  } catch (e) {
    /* 统一提示 */
  }
}

async function removeSpace(row) {
  try {
    await ElMessageBox.confirm(`删除空间「${row.spaceName}」？仍包含页面的空间会被拒绝删除。`, '提示', {
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await delWikiSpace(row.spaceId)
    ElMessage.success('删除成功')
    getList()
  } catch (e) {
    /* 统一提示 */
  }
}

onMounted(() => {
  getList()
})
</script>

<style scoped>
.wiki-space-page {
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
.form-tip {
  font-size: 12px;
  color: #909399;
  line-height: 1.6;
  margin-top: 4px;
}
</style>
