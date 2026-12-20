<template>
  <div class="page-container" v-loading="loading">
    <el-card shadow="never" class="page-card" v-if="issue">
      <div class="issue-header">
        <div class="issue-title">
          <el-tag size="small" :type="typeTagType(issue.typeName)" style="margin-right: 8px">{{ issue.typeName }}</el-tag>
          <span style="font-weight: 600; font-size: 16px">{{ issue.title }}</span>
        </div>
        <div class="issue-no">{{ issue.issueNo }}</div>
        <div class="table-toolbar" style="margin-top: 4px">
          <el-button size="small" type="success" :icon="Position" @click="openTransition">转迁</el-button>
          <el-button size="small" :icon="Edit" @click="openEdit">编辑</el-button>
          <el-button v-if="canRunAi" size="small" :loading="dupChecking" @click="handleDuplicate">查重</el-button>
          <el-button size="small" :type="watching ? 'warning' : 'primary'" plain @click="toggleWatch">
            {{ watching ? '已关注' : '关注' }}
          </el-button>
          <el-popover placement="bottom" :width="220" trigger="hover">
            <template #reference>
              <el-tag size="small" type="info" style="cursor: pointer">关注者 {{ watchers.length }}</el-tag>
            </template>
            <div class="watcher-list">
              <div v-for="w in watchers" :key="w.userId" class="watcher-item">
                {{ w.nickname || w.userName || w.userId }}
              </div>
              <div v-if="!watchers.length" class="watcher-item" style="color: #909399">暂无关注者</div>
            </div>
          </el-popover>
          <el-button size="small" :icon="ArrowLeft" @click="goBack">返回列表</el-button>
        </div>
      </div>

      <el-divider style="margin: 12px 0" />

      <el-row :gutter="24">
        <el-col :span="16">
          <h4 class="section-title">描述</h4>
          <div class="md-content" v-html="renderedDescription"></div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">子任务（{{ (issue.children || []).length }}）</h4>
          <el-table :data="issue.children || []" border size="small">
            <el-table-column label="编号" width="110" align="center">
              <template #default="{ row }">
                <el-link type="primary" @click="loadIssue(row.issueId)">{{ row.issueNo }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="标题" prop="title" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="categoryType(row.statusCategory)">{{ row.statusName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="经办人" prop="assigneeName" width="100" />
          </el-table>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">关联 Issue（{{ links.length }}）</h4>
          <div v-if="canEditIssue" class="table-toolbar">
            <el-button size="small" type="primary" @click="openLinkIssue">添加关联</el-button>
            <span class="attach-limit">阻塞（BLOCKS）/ 重复（DUPLICATES）/ 关联（RELATES）；「阻塞」在双方详情都可见</span>
          </div>
          <el-table :data="links" border size="small">
            <el-table-column label="关系" width="110" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="linkTagType(row)">{{ linkRelation(row) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="Issue" width="110" align="center">
              <template #default="{ row }">
                <el-link type="primary" @click="loadIssue(row.issueId)">{{ row.issueNo }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="标题" prop="title" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="categoryType(row.statusCategory)">{{ row.statusName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="经办人" prop="assigneeName" width="100">
              <template #default="{ row }">{{ row.assigneeName || '未指派' }}</template>
            </el-table-column>
            <el-table-column v-if="canEditIssue" label="操作" width="80" align="center">
              <template #default="{ row }">
                <el-link type="danger" :underline="false" @click="removeLink(row)">移除</el-link>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!links.length" class="empty-tip">暂无关联 Issue</div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">工时（{{ issueWorklog.totalHours ?? 0 }} h · 登记 {{ (issueWorklog.logs || []).length }} 条）</h4>
          <div v-if="canWorklogEdit" class="table-toolbar">
            <el-button size="small" type="primary" @click="openWorklogAdd">登记工时</el-button>
            <span class="attach-limit">剩余工时自动扣减（下限 0），可手动确认/调整</span>
          </div>
          <el-table :data="issueWorklog.logs || []" border size="small">
            <el-table-column label="日期" prop="workDate" width="110" align="center" />
            <el-table-column label="耗时(h)" prop="hoursSpent" width="90" align="right" />
            <el-table-column label="登记后剩余(h)" width="120" align="right">
              <template #default="{ row }">{{ row.remainingAfter != null ? row.remainingAfter : '-' }}</template>
            </el-table-column>
            <el-table-column label="说明" prop="note" min-width="160" show-overflow-tooltip />
            <el-table-column label="登记人" prop="authorName" width="90" />
            <el-table-column label="已同步" width="70" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.syncFlag ? 'success' : 'info'">{{ row.syncFlag ? '是' : '否' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column v-if="canWorklogEdit || canWorklogRemove" label="操作" width="110" align="center">
              <template #default="{ row }">
                <el-button v-if="canWorklogEdit" link type="primary" @click="openWorklogEdit(row)">编辑</el-button>
                <el-button v-if="canWorklogRemove" link type="danger" @click="removeWorklogRow(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!(issueWorklog.logs || []).length" class="empty-tip">暂无工时登记</div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">变更历史（{{ histories.length }}）</h4>
          <el-timeline v-if="histories.length" style="padding-left: 4px">
            <el-timeline-item
              v-for="h in histories"
              :key="h.historyId"
              :timestamp="`${h.operator || '-'} · ${h.createTime || ''} · ${h.sourceLabel || h.source}`"
              placement="top"
            >
              <span class="history-field">{{ h.fieldName }}</span>
              <span class="history-change">
                <span class="history-old">{{ h.oldValue || '空' }}</span>
                →
                <span class="history-new">{{ h.newValue || '空' }}</span>
              </span>
            </el-timeline-item>
          </el-timeline>
          <div v-else class="empty-tip">暂无变更历史</div>

          <el-divider style="margin: 16px 0" />
          <div class="comment-title-row">
            <h4 class="section-title">评论（{{ comments.length }}）</h4>
            <!-- 评论超过 20 条时提供 AI 摘要入口（spec ai-assistance） -->
            <el-button v-if="canRunAi && comments.length > 20" size="small" type="primary" plain
              :loading="commentSummaryLoading" @click="openCommentSummary">AI 摘要</el-button>
          </div>
          <div v-if="canAddComment" class="comment-input">
            <el-input
              v-model="newComment"
              type="textarea"
              :rows="3"
              placeholder="支持 Markdown，@用户名 可提及并通知对方"
            />
            <div class="comment-input-actions">
              <el-button type="primary" size="small" :loading="commentSubmitting" :disabled="!newComment.trim()" @click="submitComment">
                发表评论
              </el-button>
            </div>
          </div>
          <div v-for="c in comments" :key="c.commentId" class="comment-item">
            <div class="comment-meta">
              <span class="comment-author">{{ c.authorName || c.createBy || '-' }}</span>
              <span class="comment-time">{{ c.createTime }}</span>
              <el-tag v-if="c.editedFlag" size="small" type="info" effect="plain">已编辑</el-tag>
              <span v-if="isOwnComment(c)" class="comment-actions">
                <el-link type="primary" :underline="false" @click="startEditComment(c)">编辑</el-link>
                <el-link type="danger" :underline="false" style="margin-left: 8px" @click="removeComment(c)">删除</el-link>
              </span>
            </div>
            <template v-if="editingCommentId === c.commentId">
              <el-input v-model="editingContent" type="textarea" :rows="3" />
              <div class="comment-input-actions">
                <el-button size="small" @click="cancelEditComment">取消</el-button>
                <el-button type="primary" size="small" :loading="commentSubmitting" @click="saveEditComment(c)">保存</el-button>
              </div>
            </template>
            <div v-else class="md-content comment-content" v-html="renderComment(c.content)"></div>
          </div>
          <div v-if="!comments.length" class="empty-tip">暂无评论</div>

          <el-divider style="margin: 16px 0" />
          <h4 class="section-title">附件（{{ attachments.length }}）</h4>
          <div class="table-toolbar">
            <el-upload
              :show-file-list="false"
              :http-request="doUpload"
              multiple
            >
              <el-button size="small" :loading="uploading">上传附件</el-button>
            </el-upload>
            <span class="attach-limit">单文件 ≤ 60MB，单次合计 ≤ 120MB</span>
          </div>
          <el-table :data="attachments" border size="small">
            <el-table-column label="文件名" min-width="180" show-overflow-tooltip>
              <template #default="{ row }">
                <el-link type="primary" @click="download(row)">{{ row.fileName }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="大小" width="100" align="center">
              <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
            </el-table-column>
            <el-table-column label="类型" prop="contentType" width="130" show-overflow-tooltip />
            <el-table-column label="上传人" prop="uploaderName" width="100" />
            <el-table-column label="上传时间" prop="createTime" width="170" />
            <el-table-column v-if="canRemoveAttachment" label="操作" width="70" align="center">
              <template #default="{ row }">
                <el-link type="danger" :underline="false" @click="removeAttachment(row)">删除</el-link>
              </template>
            </el-table-column>
          </el-table>
        </el-col>

        <el-col :span="8">
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="状态">
              <el-tag size="small" :type="categoryType(issue.statusCategory)">{{ issue.statusName }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="优先级">
              <el-tag size="small" :type="priorityType(issue.priority)">{{ priorityLabel(issue.priority) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="经办人">{{ issue.assigneeName || '未指派' }}</el-descriptions-item>
            <el-descriptions-item label="报告人">{{ issue.reporterName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="所属项目">{{ issue.projectName }}</el-descriptions-item>
            <el-descriptions-item v-if="linkedWikiSpace" label="相关文档">
              <el-link type="primary" @click="gotoWikiSpace">
                {{ linkedWikiSpace.name }}（{{ linkedWikiSpace.spaceKey }}）
              </el-link>
            </el-descriptions-item>
            <el-descriptions-item label="Epic">{{ issue.epicName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="组件">{{ issue.componentName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="标签">{{ issue.labelNames || '-' }}</el-descriptions-item>
            <el-descriptions-item label="开始日期">{{ issue.startDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="截止日期">{{ issue.dueDate || '-' }}</el-descriptions-item>
            <el-descriptions-item label="预估工时">{{ issue.estimateHours != null ? issue.estimateHours + ' h' : '-' }}</el-descriptions-item>
            <el-descriptions-item label="剩余工时">{{ issue.remainingHours != null ? issue.remainingHours + ' h' : '-' }}</el-descriptions-item>
            <el-descriptions-item label="关联任务">
              <template v-if="issue.workTaskId">
                <el-tag size="small" :type="workTaskStatusType(issue.workTaskStatus)">{{ issue.workTaskStatus || '-' }}</el-tag>
                <span style="margin-left: 6px">{{ issue.workTaskTitle }}</span>
                <div class="work-task-meta">
                  负责人：{{ issue.workTaskAssignee || '-' }} · 进度 {{ issue.workTaskProgress ?? 0 }}%
                  <el-link type="primary" :underline="false" style="margin-left: 4px" @click="goWorkTask(issue.workTaskId)">跳转</el-link>
                </div>
                <el-button v-if="canEditIssue" link type="danger" style="margin-left: 8px" @click="handleUnlinkTask">解绑</el-button>
              </template>
              <template v-else>
                <span style="color: #909399">未关联</span>
                <el-button v-if="canEditIssue" link type="primary" style="margin-left: 8px" @click="openLinkTask">关联工作任务</el-button>
              </template>
            </el-descriptions-item>
            <el-descriptions-item v-for="fv in issue.fieldValues || []" :key="fv.fieldId" :label="fv.name">
              {{ fv.display || fv.value || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ issue.createTime || '-' }}</el-descriptions-item>
          </el-descriptions>
        </el-col>
      </el-row>
    </el-card>

    <!-- 转迁（按当前状态查可用转迁、补填必填字段后提交） -->
    <TransitionDialog v-model="transitionOpen" :issue="issue" @done="loadIssue(issue.issueId)" />

    <!-- 工时登记 / 编辑 -->
    <el-dialog v-model="worklogDialog.open" :title="worklogDialog.editing ? '编辑工时登记' : '登记工时'" width="480px" append-to-body destroy-on-close>
      <el-form ref="worklogFormRef" :model="worklogForm" :rules="worklogRules" label-width="110px">
        <el-form-item label="工作日期" prop="workDate">
          <el-date-picker v-model="worklogForm.workDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="耗时(小时)" prop="hoursSpent">
          <el-input-number v-model="worklogForm.hoursSpent" :min="0.1" :max="99999.9" :step="0.5" :precision="1" style="width: 100%" />
        </el-form-item>
        <el-form-item label="工作说明" prop="note">
          <el-input v-model="worklogForm.note" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="做了什么" />
        </el-form-item>
        <el-form-item label="剩余工时(h)">
          <el-input-number v-model="worklogForm.remainingAfter" :min="0" :max="99999.9" :step="0.5" :precision="1" style="width: 100%" />
          <div class="attach-limit">留空 = 自动从剩余工时扣减本次耗时（下限 0）</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="worklogDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="worklogDialog.submitting" @click="submitWorklog">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 关联工作任务（单关联上限：已关联时后端拒绝第二个） -->
    <el-dialog v-model="linkDialog.open" title="关联工作任务" width="520px" append-to-body destroy-on-close>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="单向引用：仅展示任务摘要与跳转入口，不同步字段或状态；每个 Issue 最多关联一个任务。" />
      <el-select v-model="linkDialog.taskId" filterable remote :remote-method="searchWorkTasks"
        :loading="linkDialog.searching" placeholder="输入任务标题搜索 work_task" style="width: 100%">
        <el-option v-for="t in linkDialog.tasks" :key="t.taskId" :label="`${t.taskTitle}（${t.status}）`" :value="t.taskId" />
      </el-select>
      <template #footer>
        <el-button @click="linkDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="linkDialog.submitting" :disabled="!linkDialog.taskId" @click="submitLinkTask">关 联</el-button>
      </template>
    </el-dialog>

    <!-- 添加 Issue 间关联（阻塞/重复/关联；同项目，不允许自己） -->
    <el-dialog v-model="issueLinkDialog.open" title="添加关联 Issue" width="520px" append-to-body destroy-on-close>
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="有向关联：A 阻塞 B 时，B 的详情会显示「被 A 阻塞」；同一对 Issue 不能重复建立同类型关联。" />
      <el-form label-width="90px">
        <el-form-item label="关联类型">
          <el-select v-model="issueLinkDialog.linkType" style="width: 100%">
            <el-option label="阻塞（BLOCKS）" value="BLOCKS" />
            <el-option label="重复（DUPLICATES）" value="DUPLICATES" />
            <el-option label="关联（RELATES）" value="RELATES" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标 Issue">
          <el-select v-model="issueLinkDialog.toIssueId" filterable remote :remote-method="searchLinkIssues"
            :loading="issueLinkDialog.searching" placeholder="输入编号 / 标题 / 标签搜索同项目 Issue" style="width: 100%">
            <el-option v-for="i in issueLinkDialog.candidates" :key="i.issueId"
              :label="`${i.issueNo} · ${i.title}`" :value="i.issueId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueLinkDialog.open = false">取 消</el-button>
        <el-button type="primary" :loading="issueLinkDialog.submitting" :disabled="!issueLinkDialog.toIssueId" @click="submitLinkIssue">关 联</el-button>
      </template>
    </el-dialog>

    <!-- 评论 AI 摘要（超过 20 条；markdown-it html:false 渲染，禁执行脚本） -->
    <el-dialog v-model="commentSummaryOpen" title="评论 AI 摘要" width="640px" append-to-body destroy-on-close>
      <div v-if="commentSummaryLoading" v-loading="commentSummaryLoading" style="min-height: 120px" />
      <div v-else class="md-content" v-html="renderedCommentSummary"></div>
      <template #footer>
        <el-button @click="commentSummaryOpen = false">关 闭</el-button>
        <el-button v-if="canRunAi" type="primary" :loading="commentSummaryLoading" @click="openCommentSummary">重新生成</el-button>
      </template>
    </el-dialog>

    <!-- 疑似重复（详情页「查重」：编号 + 相似度 + 理由） -->
    <el-dialog v-model="dupOpen" title="疑似重复检测" width="640px" append-to-body destroy-on-close>
      <el-alert v-if="!dupLoading && !dupResult.length" type="success" :closable="false" show-icon
        title="未发现同项目内的疑似重复 Issue" style="margin-bottom: 12px" />
      <div v-if="dupLoading" v-loading="dupLoading" style="min-height: 120px" />
      <div v-for="d in dupResult" :key="d.issueId" class="dup-item">
        <el-tag size="small" type="danger">{{ d.issueNo }}</el-tag>
        <span class="dup-title">{{ d.title }}</span>
        <span class="dup-score">相似度 {{ (d.score * 100).toFixed(0) }}%</span>
        <div class="dup-reason">{{ d.reason }}</div>
      </div>
      <template #footer>
        <el-button @click="dupOpen = false">关 闭</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="editOpen" :title="`编辑 ${issue?.issueNo || ''}`" width="680px" append-to-body destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="优先级">
              <el-select v-model="form.priority" style="width: 100%">
                <el-option v-for="p in priorityOptions" :key="p.value" :label="p.label" :value="p.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-select v-model="form.statusId" style="width: 100%">
                <el-option v-for="s in options.statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="经办人">
              <el-select v-model="form.assigneeId" placeholder="未指派" clearable filterable style="width: 100%">
                <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="截止日期">
              <el-date-picker v-model="form.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="描述">
              <el-input v-model="form.description" type="textarea" :rows="5" />
            </el-form-item>
          </el-col>
          <CustomFieldItems :fields="customFields" :values="form.customValues" :members="memberOptions" />
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="editOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, ArrowLeft, Position } from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import MarkdownIt from 'markdown-it'
import {
  getIssue, editIssue, issueOptions, fieldForm, issueHistory,
  listComments, addComment, editComment, delComment,
  listAttachments, uploadAttachments, downloadAttachment, delAttachment,
  issueWatchers, watchIssue, unwatchIssue,
  aiDuplicate, aiCommentSummary,
  issueLinks, addIssueLink, delIssueLink, quickSearchIssues
} from '@/api/jira'
import {
  projectMembers, issueWorklogs, addWorklog, editWorklog, delWorklog,
  linkWorkTask, unlinkWorkTask
} from '@/api/jira'
import { listTasks } from '@/api/work'
import { findSpaceByJiraProject, getSpaceByKey } from '@/api/wiki'
import CustomFieldItems from '@/views/jira/issue/components/CustomFieldItems.vue'
import TransitionDialog from '@/views/jira/issue/components/TransitionDialog.vue'
import { useUserStore } from '@/stores/modules/user'
import router from '@/router'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const submitting = ref(false)
const issue = ref(null)
const editOpen = ref(false)
const formRef = ref()
const options = reactive({ types: [], statuses: [], labels: [], epics: [], components: [] })
const memberOptions = ref([])

/* ------------------------------ 关注者 ------------------------------ */
const watchers = ref([])
const watching = ref(false)

/* ------------------------------ 评论 ------------------------------ */
const comments = ref([])
const newComment = ref('')
const commentSubmitting = ref(false)
const editingCommentId = ref(null)
const editingContent = ref('')

/* ------------------------------ 附件 ------------------------------ */
const attachments = ref([])
const uploading = ref(false)

/* ------------------------------ 转迁 / 变更历史 ------------------------------ */
const transitionOpen = ref(false)
const histories = ref([])

function openTransition() {
  transitionOpen.value = true
}

function loadHistory(issueId) {
  issueHistory(issueId)
    .then((res) => { histories.value = res || [] })
    .catch(() => { histories.value = [] })
}

const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

/** 评论 Markdown 渲染 + @提及高亮（markdown-it 已转义输入 HTML，输出后高亮安全） */
function renderComment(content) {
  const src = content || ''
  const html = src ? md.render(src) : ''
  return html.replace(/@([A-Za-z0-9_\-\u4e00-\u9fa5]+)/g, '<span class="jira-mention">@$1</span>')
}

const renderedDescription = computed(() => {
  const src = issue.value?.description || ''
  return src ? md.render(src) : '<div class="empty-tip">暂无描述</div>'
})

function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddComment = computed(() => hasPerm('jira:comment:add'))
const canRemoveAttachment = computed(() => hasPerm('jira:attachment:remove'))
const canWorklogEdit = computed(() => hasPerm('jira:worklog:edit'))
const canWorklogRemove = computed(() => hasPerm('jira:worklog:remove'))
const canEditIssue = computed(() => hasPerm('jira:issue:edit'))
const canRunAi = computed(() => hasPerm('jira:ai:run'))

/* ------------------------- AI 辅助（任务组 11） ------------------------- */

/** 评论摘要：超 20 条入口；markdown-it html:false 渲染（禁执行脚本） */
const commentSummaryOpen = ref(false)
const commentSummaryLoading = ref(false)
const commentSummary = ref('')

const renderedCommentSummary = computed(() => commentSummary.value ? md.render(commentSummary.value) : '')

function openCommentSummary() {
  const issueId = issue.value?.issueId
  if (!issueId) return
  commentSummaryLoading.value = true
  commentSummaryOpen.value = true
  aiCommentSummary(issueId)
    .then((res) => {
      commentSummary.value = res || ''
    })
    .finally(() => {
      commentSummaryLoading.value = false
    })
}

/** 查重：同项目疑似重复（编号 + 相似度 + 理由） */
const dupOpen = ref(false)
const dupLoading = ref(false)
const dupResult = ref([])

function handleDuplicate() {
  const i = issue.value
  if (!i) return
  dupLoading.value = true
  dupOpen.value = true
  aiDuplicate({ projectId: i.projectId, title: i.title, description: i.description, excludeIssueId: i.issueId })
    .then((res) => {
      dupResult.value = res || []
    })
    .finally(() => {
      dupLoading.value = false
    })
}

function isOwnComment(c) {
  const name = userStore.username
  return !!name && c.createBy === name
}

const priorityOptions = [
  { label: '最高', value: 'HIGHEST' },
  { label: '高', value: 'HIGH' },
  { label: '中', value: 'MEDIUM' },
  { label: '低', value: 'LOW' },
  { label: '最低', value: 'LOWEST' }
]

const defaultForm = () => ({
  issueId: undefined,
  title: '',
  description: '',
  priority: 'MEDIUM',
  statusId: undefined,
  assigneeId: undefined,
  dueDate: null,
  customValues: {}
})
const form = ref(defaultForm())
const rules = { title: [{ required: true, message: '标题不能为空', trigger: 'blur' }] }

// 自定义字段：表单字段定义 + 回显值
const customFields = ref([])

function priorityLabel(p) {
  return priorityOptions.find((o) => o.value === p)?.label || p || '中'
}
function priorityType(p) {
  return { HIGHEST: 'danger', HIGH: 'warning', MEDIUM: 'primary', LOW: 'info', LOWEST: 'info' }[p] || 'primary'
}
function typeTagType(name) {
  return { 缺陷: 'danger', 任务: 'info', 故事: 'primary', 史诗: 'warning' }[name] || 'info'
}
function categoryType(c) {
  return { TODO: 'info', DOING: 'primary', DONE: 'success' }[c] || 'info'
}

function loadIssue(issueId) {
  loading.value = true
  getIssue(issueId)
    .then((res) => {
      issue.value = res
      fetchOptions(res.projectId)
      loadCollab(res.issueId)
      loadHistory(res.issueId)
      loadWorklogs(res.issueId)
      loadLinks(res.issueId)
      loadLinkedWikiSpace(res.projectId)
    })
    .finally(() => {
      loading.value = false
    })
}

/* ------------------------- 相关文档（知识空间入口） ------------------------- */

/** 仅当项目已关联空间且当前用户有该空间读权限时显示入口 */
const linkedWikiSpace = ref(null)

function loadLinkedWikiSpace(projectId) {
  linkedWikiSpace.value = null
  if (!projectId) return
  findSpaceByJiraProject(projectId)
    .then((space) => {
      if (!space || !space.spaceKey) return
      // PUBLIC 空间全员可读；PRIVATE 需成员/超管（getSpaceByKey 会做读权限校验，
      // 无权限时返回业务错误 → 入口不显示）
      return getSpaceByKey(space.spaceKey).then(() => space)
    })
    .then((space) => {
      linkedWikiSpace.value = space || null
    })
    .catch(() => {
      linkedWikiSpace.value = null // 未关联 / 无读权限 → 不显示入口
    })
}

function gotoWikiSpace() {
  if (linkedWikiSpace.value) {
    router.push(`/wiki/page/${linkedWikiSpace.value.spaceKey}`)
  }
}

/* ------------------------------ 工时（任务组 9） ------------------------------ */

const issueWorklog = ref({})
const worklogDialog = reactive({ open: false, editing: false, submitting: false })
const worklogFormRef = ref()
const worklogForm = ref({ worklogId: undefined, workDate: '', hoursSpent: 1, note: '', remainingAfter: undefined })
const worklogRules = {
  workDate: [{ required: true, message: '请选择工作日期', trigger: 'change' }],
  hoursSpent: [{ required: true, message: '请填写耗时', trigger: 'change' }],
  note: [{ required: true, message: '请填写工作说明', trigger: 'blur' }]
}

function loadWorklogs(issueId) {
  if (!issueId) return
  issueWorklogs(issueId)
    .then((res) => { issueWorklog.value = res || {} })
    .catch(() => { issueWorklog.value = {} })
}

function openWorklogAdd() {
  worklogDialog.editing = false
  worklogForm.value = {
    worklogId: undefined,
    workDate: new Date().toISOString().slice(0, 10),
    hoursSpent: 1,
    note: '',
    remainingAfter: undefined
  }
  worklogDialog.open = true
}

function openWorklogEdit(row) {
  worklogDialog.editing = true
  worklogForm.value = {
    worklogId: row.worklogId,
    workDate: row.workDate,
    hoursSpent: Number(row.hoursSpent),
    note: row.note,
    remainingAfter: undefined
  }
  worklogDialog.open = true
}

function submitWorklog() {
  worklogFormRef.value.validate((valid) => {
    if (!valid) return
    worklogDialog.submitting = true
    const data = {
      workDate: worklogForm.value.workDate,
      hoursSpent: worklogForm.value.hoursSpent,
      note: worklogForm.value.note,
      remainingAfter: worklogForm.value.remainingAfter != null ? worklogForm.value.remainingAfter : undefined
    }
    const api = worklogDialog.editing
      ? editWorklog({ ...data, worklogId: worklogForm.value.worklogId })
      : addWorklog({ ...data, issueId: issue.value.issueId })
    api
      .then(() => {
        ElMessage.success(worklogDialog.editing ? '修改成功（重算差额）' : '登记成功')
        worklogDialog.open = false
        loadIssue(issue.value.issueId)
      })
      .finally(() => {
        worklogDialog.submitting = false
      })
  })
}

function removeWorklogRow(row) {
  ElMessageBox.confirm(`删除 ${row.workDate} 的 ${row.hoursSpent}h 登记？已同步的工作日志不受影响。`, '提示', { type: 'warning' })
    .then(() => delWorklog(row.worklogId))
    .then(() => {
      ElMessage.success('已删除（不再计入汇总）')
      loadIssue(issue.value.issueId)
    })
    .catch(() => { /* 取消 */ })
}

/* ------------------------------ 关联工作任务（任务组 9.3） ------------------------------ */

const linkDialog = reactive({ open: false, taskId: undefined, tasks: [], searching: false, submitting: false })

function workTaskStatusType(status) {
  return { TODO: 'info', DOING: 'primary', REVIEW: 'warning', DONE: 'success', CANCELLED: 'danger' }[status] || 'info'
}

function goWorkTask(taskId) {
  router.push({ path: '/work/task', query: { taskId } })
}

function openLinkTask() {
  linkDialog.taskId = undefined
  linkDialog.tasks = []
  linkDialog.open = true
}

function searchWorkTasks(keyword) {
  if (!keyword || !keyword.trim()) { linkDialog.tasks = []; return }
  linkDialog.searching = true
  listTasks({ pageNum: 1, pageSize: 20, taskTitle: keyword.trim() })
    .then((res) => { linkDialog.tasks = res?.rows || [] })
    .finally(() => { linkDialog.searching = false })
}

function submitLinkTask() {
  linkDialog.submitting = true
  linkWorkTask(issue.value.issueId, linkDialog.taskId)
    .then(() => {
      ElMessage.success('关联成功')
      linkDialog.open = false
      loadIssue(issue.value.issueId)
    })
    .finally(() => {
      linkDialog.submitting = false
    })
}

function handleUnlinkTask() {
  ElMessageBox.confirm('解除与该工作任务的关联？任务本身不受影响。', '提示', { type: 'warning' })
    .then(() => unlinkWorkTask(issue.value.issueId))
    .then(() => {
      ElMessage.success('已解除关联')
      loadIssue(issue.value.issueId)
    })
    .catch(() => { /* 取消 */ })
}

/* ------------------------------ Issue 间关联（G1） ------------------------------ */

/** 详情页关联区：发起（OUT）+ 被指向（IN），服务端已按数据权限过滤对端 */
const links = ref([])
const issueLinkDialog = reactive({
  open: false, linkType: 'BLOCKS', toIssueId: undefined, candidates: [], searching: false, submitting: false
})

/** 关系文案：BLOCKS 方向敏感（阻塞 / 被阻塞）；DUPLICATES 对称（重复 / 被重复）；RELATES 关联 */
function linkRelation(row) {
  const out = row.direction === 'OUT'
  if (row.linkType === 'BLOCKS') return out ? '阻塞' : '被阻塞'
  if (row.linkType === 'DUPLICATES') return out ? '重复' : '被重复'
  return '关联'
}

function linkTagType(row) {
  if (row.linkType === 'BLOCKS') return 'danger'
  if (row.linkType === 'DUPLICATES') return 'warning'
  return 'info'
}

function loadLinks(issueId) {
  if (!issueId) return
  issueLinks(issueId)
    .then((res) => { links.value = res || [] })
    .catch(() => { links.value = [] })
}

function openLinkIssue() {
  issueLinkDialog.linkType = 'BLOCKS'
  issueLinkDialog.toIssueId = undefined
  issueLinkDialog.candidates = []
  issueLinkDialog.open = true
}

/** 远程搜索同项目 Issue（排除自己；编号精确 > 标题 > 标签） */
function searchLinkIssues(keyword) {
  const kw = (keyword || '').trim()
  if (!kw) { issueLinkDialog.candidates = []; return }
  issueLinkDialog.searching = true
  quickSearchIssues({ keyword: kw, pageNum: 1, pageSize: 20 })
    .then((res) => {
      issueLinkDialog.candidates = (res?.rows || []).filter(
        (i) => i.projectId === issue.value?.projectId && i.issueId !== issue.value?.issueId
      )
    })
    .finally(() => { issueLinkDialog.searching = false })
}

function submitLinkIssue() {
  issueLinkDialog.submitting = true
  addIssueLink(issue.value.issueId, issueLinkDialog.toIssueId, issueLinkDialog.linkType)
    .then(() => {
      ElMessage.success('关联成功')
      issueLinkDialog.open = false
      loadLinks(issue.value.issueId)
      loadHistory(issue.value.issueId)
    })
    .finally(() => { issueLinkDialog.submitting = false })
}

function removeLink(row) {
  ElMessageBox.confirm(`确认移除与 ${row.issueNo} 的「${linkRelation(row)}」关联？`, '提示', { type: 'warning' })
    .then(() => delIssueLink(row.linkId))
    .then(() => {
      ElMessage.success('已移除关联')
      loadLinks(issue.value.issueId)
      loadHistory(issue.value.issueId)
    })
    .catch(() => { /* 取消 */ })
}

/** 加载协作数据：关注者 / 评论 / 附件 */
function loadCollab(issueId) {
  if (!issueId) return
  issueWatchers(issueId)
    .then((res) => {
      watchers.value = res?.watchers || []
      watching.value = !!res?.watching
    })
    .catch(() => { /* 忽略 */ })
  loadComments(issueId)
  listAttachments(issueId)
    .then((res) => {
      attachments.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function loadComments(issueId) {
  listComments(issueId)
    .then((res) => {
      comments.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}

function toggleWatch() {
  const issueId = issue.value?.issueId
  if (!issueId) return
  const action = watching.value ? unwatchIssue(issueId) : watchIssue(issueId)
  action
    .then(() => {
      ElMessage.success(watching.value ? '已取消关注' : '已关注')
      issueWatchers(issueId).then((res) => {
        watchers.value = res?.watchers || []
        watching.value = !!res?.watching
      })
    })
    .catch(() => { /* 拦截器已提示 */ })
}

/* ------------------------------ 评论操作 ------------------------------ */

function submitComment() {
  const issueId = issue.value?.issueId
  const content = newComment.value.trim()
  if (!issueId || !content) return
  commentSubmitting.value = true
  addComment({ issueId, content })
    .then(() => {
      newComment.value = ''
      loadComments(issueId)
    })
    .finally(() => {
      commentSubmitting.value = false
    })
}

function startEditComment(c) {
  editingCommentId.value = c.commentId
  editingContent.value = c.content
}
function cancelEditComment() {
  editingCommentId.value = null
  editingContent.value = ''
}
function saveEditComment(c) {
  const content = editingContent.value.trim()
  if (!content) {
    ElMessage.warning('评论内容不能为空')
    return
  }
  commentSubmitting.value = true
  editComment({ commentId: c.commentId, content })
    .then(() => {
      cancelEditComment()
      loadComments(issue.value.issueId)
    })
    .finally(() => {
      commentSubmitting.value = false
    })
}
function removeComment(c) {
  ElMessageBox.confirm(`确定删除该评论？`, '提示', { type: 'warning' })
    .then(() => delComment(c.commentId))
    .then(() => {
      ElMessage.success('已删除')
      loadComments(issue.value.issueId)
    })
    .catch(() => { /* 取消 */ })
}

/* ------------------------------ 附件操作 ------------------------------ */

function doUpload(option) {
  const issueId = issue.value?.issueId
  if (!issueId) return Promise.reject(new Error('Issue 未加载'))
  uploading.value = true
  return uploadAttachments(issueId, [option.file])
    .then(() => {
      ElMessage.success('上传成功')
      return listAttachments(issueId).then((res) => {
        attachments.value = res || []
      })
    })
    .finally(() => {
      uploading.value = false
    })
}

async function download(row) {
  try {
    const res = await downloadAttachment(row.attachmentId)
    const blob = res?.data instanceof Blob ? res.data : new Blob([res])
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.fileName || 'attachment'
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    /* 拦截器已提示 */
  }
}

function removeAttachment(row) {
  ElMessageBox.confirm(`确定删除附件「${row.fileName}」？`, '提示', { type: 'warning' })
    .then(() => delAttachment(row.attachmentId))
    .then(() => {
      ElMessage.success('已删除')
      return listAttachments(issue.value.issueId)
    })
    .then((res) => {
      attachments.value = res || []
    })
    .catch(() => { /* 取消 */ })
}

function formatSize(size) {
  if (size == null) return '-'
  if (size < 1024) return size + ' B'
  if (size < 1024 * 1024) return (size / 1024).toFixed(1) + ' KB'
  return (size / 1024 / 1024).toFixed(2) + ' MB'
}

function fetchOptions(projectId) {
  if (!projectId) return
  issueOptions(projectId)
    .then((res) => {
      Object.assign(options, {
        types: res?.types || [],
        statuses: res?.statuses || [],
        labels: res?.labels || [],
        epics: res?.epics || [],
        components: res?.components || []
      })
    })
    .catch(() => { /* 忽略 */ })
  projectMembers(projectId)
    .then((res) => {
      memberOptions.value = res || []
    })
    .catch(() => { /* 忽略 */ })
}
function openEdit() {
  form.value = {
    issueId: issue.value.issueId,
    title: issue.value.title,
    description: issue.value.description,
    priority: issue.value.priority,
    statusId: issue.value.statusId,
    assigneeId: issue.value.assigneeId,
    dueDate: issue.value.dueDate,
    customValues: {}
  }
  editOpen.value = true
  loadCustomFields(issue.value.projectId, issue.value.issueTypeId, issue.value.fieldValues)
}

/** 加载编辑表单的自定义字段并回显已有值 */
function loadCustomFields(projectId, issueTypeId, existing) {
  customFields.value = []
  if (!projectId || !issueTypeId) {
    form.value.customValues = {}
    return
  }
  fieldForm(projectId, issueTypeId)
    .then((res) => {
      const fields = res || []
      customFields.value = fields
      const values = {}
      for (const f of fields) {
        const existingItem = existing?.find((v) => v.fieldId === f.fieldId)
        const raw = existingItem ? existingItem.value : ''
        if (f.fieldType === 'MULTI_SELECT') {
          values[f.fieldId] = (raw || '').split(',').map((s) => s.trim()).filter(Boolean)
        } else if (f.fieldType === 'NUMBER') {
          const n = raw === '' || raw == null ? undefined : Number(raw)
          values[f.fieldId] = Number.isNaN(n) ? raw : n
        } else {
          values[f.fieldId] = raw || ''
        }
      }
      form.value.customValues = values
    })
    .catch(() => {
      customFields.value = []
      form.value.customValues = {}
    })
}

/** 序列化自定义字段值提交 */
function serializeFieldValues() {
  return customFields.value.map((f) => {
    const v = form.value.customValues?.[f.fieldId]
    let value = ''
    if (f.fieldType === 'MULTI_SELECT') {
      value = Array.isArray(v) ? v.join(',') : ''
    } else {
      value = v == null ? '' : String(v)
    }
    return { fieldId: f.fieldId, value }
  })
}

function submitForm() {
  formRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = { ...form.value, fieldValues: serializeFieldValues() }
    delete data.customValues
    editIssue(data)
      .then(() => {
        ElMessage.success('已保存')
        editOpen.value = false
        loadIssue(issue.value.issueId)
      })
      .finally(() => {
        submitting.value = false
      })
  })
}
function goBack() {
  router.push({ path: '/jira/issue', query: issue.value ? { projectId: issue.value.projectId } : {} })
}

onMounted(() => {
  loadIssue(route.params.issueId)
})
watch(
  () => route.params.issueId,
  (id) => {
    if (id && route.path.startsWith('/jira/issue/detail')) loadIssue(id)
  }
)
</script>

<style scoped>
.issue-header {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.issue-no {
  color: #909399;
  font-size: 13px;
}
.section-title {
  margin: 8px 0;
  color: #303133;
}
.md-content {
  padding: 12px;
  background: #fafafa;
  border-radius: 4px;
  min-height: 60px;
  line-height: 1.7;
}
.md-content :deep(pre) {
  background: #282c34;
  color: #abb2bf;
  padding: 12px;
  border-radius: 4px;
  overflow: auto;
}
.md-content :deep(code) {
  font-family: Consolas, Monaco, monospace;
  font-size: 13px;
}
.md-content :deep(p code) {
  background: #eef1f6;
  color: #c7254e;
  padding: 2px 4px;
  border-radius: 3px;
}

/* ------------------------------ 协作区样式 ------------------------------ */
.watcher-list {
  max-height: 240px;
  overflow: auto;
}
.watcher-item {
  padding: 4px 0;
  border-bottom: 1px dashed #ebeef5;
}
.watcher-item:last-child {
  border-bottom: none;
}
.comment-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.comment-input-actions {
  margin-top: 8px;
  text-align: right;
}
.dup-item {
  border: 1px solid #ebeef5;
  border-radius: 4px;
  padding: 8px 12px;
  margin-bottom: 8px;
  font-size: 13px;
}
.dup-title {
  margin-left: 4px;
  font-weight: 600;
}
.dup-score {
  color: #e6a23c;
  font-size: 12px;
  margin-left: 12px;
}
.dup-reason {
  color: #909399;
  font-size: 12px;
  margin-top: 4px;
}
.comment-item {
  padding: 10px 12px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  margin-bottom: 10px;
}
.comment-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: #909399;
  margin-bottom: 4px;
}
.comment-author {
  color: #303133;
  font-weight: 600;
}
.comment-actions {
  margin-left: auto;
}
.comment-content {
  background: #fafafa;
}
.empty-tip {
  color: #909399;
  font-size: 13px;
  padding: 8px 0;
}
.attach-limit {
  color: #909399;
  font-size: 12px;
  margin-left: 12px;
}
.work-task-meta {
  color: #909399;
  font-size: 12px;
  margin-top: 2px;
}
.jira-mention {
  color: #409eff;
  background: #ecf5ff;
  border-radius: 3px;
  padding: 0 4px;
}

/* ------------------------------ 变更历史样式 ------------------------------ */
.history-field {
  font-weight: 600;
  margin-right: 8px;
  color: #303133;
}
.history-change {
  color: #606266;
  font-size: 13px;
}
.history-old {
  color: #909399;
  text-decoration: line-through;
  margin-right: 4px;
}
.history-new {
  color: #409eff;
  margin-left: 4px;
}
</style>
