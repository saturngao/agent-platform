<template>
  <div class="page-container">
    <el-card shadow="never" class="page-card">
      <el-form :inline="true" @submit.prevent>
        <el-form-item label="项目">
          <el-select v-model="projectId" placeholder="选择项目（转迁规则/自动化/webhook 均为项目级配置）" filterable style="width: 320px" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.projectId" :label="`${p.projectKey} · ${p.name}`" :value="p.projectId" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button :icon="Refresh" @click="reloadActiveTab">刷新</el-button>
        </el-form-item>
      </el-form>

      <el-tabs v-model="activeTab" @tab-change="reloadActiveTab">
        <!-- ============ 字段管理（任务组 3） ============ -->
        <el-tab-pane label="自定义字段" name="field">
          <el-table v-loading="fieldLoading" :data="fieldRows" border>
            <el-table-column label="字段键" prop="fieldKey" width="150" />
            <el-table-column label="名称" prop="name" width="150" />
            <el-table-column label="类型" width="90" align="center">
              <template #default="{ row }">
                <el-tag size="small">{{ typeLabel(row.fieldType) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="选项" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="isSelect(row)">{{ (row.options || []).map((o) => o.value).join(' / ') || '-' }}</span>
                <span v-else>-</span>
              </template>
            </el-table-column>
            <el-table-column label="绑定类型" min-width="140" show-overflow-tooltip>
              <template #default="{ row }">
                <template v-if="projectId">
                  <el-tag v-for="t in boundTypeNames(row)" :key="t" size="small" type="info" style="margin-right: 4px">{{ t }}</el-tag>
                  <span v-if="!boundTypeNames(row).length">-</span>
                </template>
                <span v-else style="color: #909399">选择项目后显示</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-switch v-model="row.enabled" :active-value="1" :inactive-value="0" @change="toggleEnabled(row)" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="260" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="isSelect(row) && canEditField" link type="primary" @click="openOptions(row)">选项管理</el-button>
                <el-button v-if="canEditField" link type="primary" :disabled="!projectId" @click="openBindings(row)">类型绑定</el-button>
                <el-button v-if="canEditField" link type="primary" @click="openEditField(row)">编辑</el-button>
                <el-button v-if="canRemoveField" link type="danger" @click="handleDeleteField(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无自定义字段</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canAddField" type="primary" :icon="Plus" @click="openAddField">新建字段</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ 转迁规则（任务组 7.1） ============ -->
        <el-tab-pane label="转迁规则" name="transition">
          <el-table v-loading="transitionLoading" :data="transitionRows" border>
            <el-table-column label="名称" prop="name" width="130" />
            <el-table-column label="起始状态" prop="fromStatusName" width="110" align="center" />
            <el-table-column label="目标状态" prop="toStatusName" width="110" align="center" />
            <el-table-column label="允许角色" width="150" align="center">
              <template #default="{ row }">
                <span v-if="row.allowedRoles">{{ roleLabels(row.allowedRoles) }}</span>
                <span v-else style="color: #909399">不限</span>
              </template>
            </el-table-column>
            <el-table-column label="条件表达式" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.conditionExpr">{{ row.conditionExpr }}</span>
                <span v-else style="color: #909399">-</span>
              </template>
            </el-table-column>
            <el-table-column label="必填字段" min-width="130" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag v-for="k in row.requiredFieldList || requiredList(row.requiredFields)" :key="k" size="small" type="warning" style="margin-right: 4px">{{ requiredLabel(k) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="绑定工作流" width="110" align="center">
              <template #default="{ row }">
                <span v-if="row.workflowDefId">#{{ row.workflowDefId }}</span>
                <span v-else style="color: #909399">无</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditWorkflow" link type="primary" @click="openEditTransition(row)">编辑</el-button>
                <el-button v-if="canEditWorkflow" link type="danger" @click="handleDeleteTransition(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无转迁规则（无规则的起止状态间转迁将被拒绝）</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canEditWorkflow" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddTransition">新建转迁规则</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ 自动化规则（任务组 7.4） ============ -->
        <el-tab-pane label="自动化规则" name="automation">
          <el-table v-loading="automationLoading" :data="automationRows" border>
            <el-table-column label="名称" prop="name" width="160" />
            <el-table-column label="触发器" width="120" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="triggerTag(row.trigger)">{{ triggerLabel(row.trigger) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="触发条件" min-width="170" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.conditionJson">{{ row.conditionJson }}</span>
                <span v-else style="color: #909399">无条件</span>
              </template>
            </el-table-column>
            <el-table-column label="动作" min-width="170" show-overflow-tooltip prop="actionJson" />
            <el-table-column label="启用" width="90" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled === 1" @change="toggleAutomation(row, $event)" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditAutomation" link type="primary" @click="openEditAutomation(row)">编辑</el-button>
                <el-button v-if="canEditAutomation" link type="danger" @click="handleDeleteAutomation(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无自动化规则</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canEditAutomation" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddAutomation">新建自动化规则</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ Webhook（任务组 7.5） ============ -->
        <el-tab-pane label="Webhook" name="webhook">
          <el-table v-loading="webhookLoading" :data="webhookRows" border>
            <el-table-column label="推送地址" prop="url" min-width="240" show-overflow-tooltip />
            <el-table-column label="订阅事件" width="200" align="center">
              <template #default="{ row }">
                <el-tag v-for="e in (row.events || '').split(',').filter(Boolean)" :key="e" size="small" style="margin-right: 4px">{{ eventLabel(e) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="签名密钥" width="130" align="center">
              <template #default="{ row }">
                <span>{{ row.secret ? '已设置' : '未设置' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="启用" width="90" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled === 1" @change="toggleWebhook(row, $event)" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="170" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" @click="openLogs(row)">投递日志</el-button>
                <el-button v-if="canEditWebhook" link type="primary" @click="openEditWebhook(row)">编辑</el-button>
                <el-button v-if="canEditWebhook" link type="danger" @click="handleDeleteWebhook(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无 Webhook</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canEditWebhook" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddWebhook">注册 Webhook</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ 标签管理（验收缺口 G2） ============ -->
        <el-tab-pane label="标签" name="label">
          <el-table v-loading="labelLoading" :data="labelRows" border>
            <el-table-column label="标签名" prop="name" width="160" />
            <el-table-column label="颜色" width="110" align="center">
              <template #default="{ row }">
                <span class="label-dot" :style="{ background: row.color || '#909399' }" />
                <span style="margin-left: 6px">{{ row.color || '-' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditLabel" link type="primary" @click="openEditLabel(row)">编辑</el-button>
                <el-button v-if="canRemoveLabel" link type="danger" @click="handleDeleteLabel(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无标签（Issue 表单的标签下拉数据源）</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canAddLabel" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddLabel">新建标签</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ 组件管理（验收缺口 G3） ============ -->
        <el-tab-pane label="组件" name="component">
          <el-table v-loading="componentLoading" :data="componentRows" border>
            <el-table-column label="组件名" prop="name" width="160" />
            <el-table-column label="描述" prop="description" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">{{ row.description || '-' }}</template>
            </el-table-column>
            <el-table-column label="默认经办人" width="130" align="center">
              <template #default="{ row }">{{ row.defaultAssigneeName || '-' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="150" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditComponent" link type="primary" @click="openEditComponent(row)">编辑</el-button>
                <el-button v-if="canRemoveComponent" link type="danger" @click="handleDeleteComponent(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无组件（Issue 归属组件且未指定经办人时按默认经办人填入）</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canAddComponent" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddComponent">新建组件</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ Issue 类型（验收缺口 G5） ============ -->
        <el-tab-pane label="Issue 类型" name="type">
          <el-table v-loading="typeLoading" :data="typeRows" border>
            <el-table-column label="类型名" prop="name" width="120" />
            <el-table-column label="图标" prop="icon" width="110" align="center">
              <template #default="{ row }">{{ row.icon || '-' }}</template>
            </el-table-column>
            <el-table-column label="颜色" width="100" align="center">
              <template #default="{ row }">{{ row.color || '-' }}</template>
            </el-table-column>
            <el-table-column label="允许子任务" width="110" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.enableSubtask ? 'success' : 'info'">{{ row.enableSubtask ? '允许' : '禁止' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="启用" width="90" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.enabled === 1" :disabled="!canEditType" @change="toggleType(row, $event)" />
              </template>
            </el-table-column>
            <el-table-column label="排序" prop="sort" width="80" align="center" />
            <el-table-column label="操作" width="150" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditType" link type="primary" @click="openEditType(row)">编辑</el-button>
                <el-button v-if="canRemoveType" link type="danger" @click="handleDeleteType(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无类型（停用后不可用于新建，既有 Issue 不受影响）</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canAddType" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddType">新增类型</el-button>
          </div>
        </el-tab-pane>

        <!-- ============ 状态（验收缺口 G6） ============ -->
        <el-tab-pane label="状态" name="status">
          <el-table v-loading="statusLoading" :data="statusRows" border>
            <el-table-column label="状态名" prop="name" width="140" />
            <el-table-column label="类别" width="130" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="categoryTag(row.category)">{{ categoryLabel(row.category) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="排序" prop="sort" width="80" align="center" />
            <el-table-column label="操作" width="150" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="canEditStatus" link type="primary" @click="openEditStatus(row)">编辑</el-button>
                <el-button v-if="canRemoveStatus" link type="danger" @click="handleDeleteStatus(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="empty-tip">暂无状态（报表与看板按 TODO/DOING/DONE 类别聚合）</div>
            </template>
          </el-table>
          <div class="table-toolbar">
            <el-button v-if="canAddStatus" type="primary" :icon="Plus" :disabled="!projectId" @click="openAddStatus">新增状态</el-button>
          </div>
        </el-tab-pane>

        <el-tab-pane label="导入导出" name="transfer">
          <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px"
            title="CSV 批量导入 Issue：先下载模板，在列头下填写数据（示例行请删除或修改）；单次上限 1000 行，任一行校验失败整批不入库。" />
          <div class="transfer-actions">
            <el-button :icon="Download" @click="handleDownloadTemplate">下载导入模板</el-button>
            <el-upload
              :show-file-list="false"
              accept=".csv"
              :disabled="!projectId"
              :before-upload="handleImportUpload"
            >
              <el-button type="primary" :icon="Upload" :disabled="!projectId" :loading="importing">
                {{ projectId ? '上传 CSV 导入' : '请先选择项目' }}
              </el-button>
            </el-upload>
            <span v-if="importResult" class="transfer-result">
              成功导入 {{ importResult.imported }} 条：
              <el-tag v-for="no in (importResult.issueNos || []).slice(0, 10)" :key="no" size="small" style="margin-right: 4px">{{ no }}</el-tag>
              <span v-if="(importResult.issueNos || []).length > 10">等 {{ importResult.issueNos.length }} 条</span>
            </span>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新建/编辑字段 -->
    <el-dialog v-model="fieldOpen" :title="fieldForm_.fieldId ? '编辑字段' : '新建字段'" width="640px" append-to-body destroy-on-close>
      <el-form ref="fieldRef" :model="fieldForm_" :rules="fieldRules" label-width="90px">
        <el-form-item label="字段键" prop="fieldKey">
          <el-input v-model="fieldForm_.fieldKey" :disabled="!!fieldForm_.fieldId" placeholder="如 severity，创建后不可修改" />
        </el-form-item>
        <el-form-item label="名称" prop="name">
          <el-input v-model="fieldForm_.name" placeholder="如 严重级别" />
        </el-form-item>
        <el-form-item label="类型" prop="fieldType">
          <el-select v-model="fieldForm_.fieldType" :disabled="!!fieldForm_.fieldId" style="width: 100%">
            <el-option v-for="t in typeOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="fieldForm_.description" type="textarea" :rows="2" placeholder="字段用途说明" />
        </el-form-item>
        <el-form-item v-if="isSelect(fieldForm_)" label="选项">
          <div style="width: 100%">
            <div v-for="(o, i) in fieldForm_.options" :key="i" style="display: flex; gap: 8px; margin-bottom: 8px">
              <el-input v-model="o.value" placeholder="选项值，如 致命" />
              <el-button :icon="Delete" circle @click="fieldForm_.options.splice(i, 1)" />
            </div>
            <el-button :icon="Plus" size="small" @click="fieldForm_.options.push({ value: '' })">添加选项</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="fieldOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitField">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 选项管理 -->
    <el-dialog v-model="optionOpen" :title="`选项管理 · ${currentField?.name || ''}`" width="560px" append-to-body>
      <el-table :data="currentField?.options || []" border size="small">
        <el-table-column label="选项值">
          <template #default="{ row }">
            <el-input v-if="row._editing" v-model="row._value" size="small" />
            <span v-else>{{ row.value }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" align="center">
          <template #default="{ row, $index }">
            <template v-if="row._editing">
              <el-button link type="primary" size="small" @click="saveOption(row)">保存</el-button>
              <el-button link size="small" @click="cancelOption(row)">取消</el-button>
            </template>
            <template v-else>
              <el-button link type="primary" size="small" @click="editOption(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="removeOption(row, $index)">删除</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 12px; display: flex; gap: 8px">
        <el-input v-model="newOptionValue" placeholder="新选项值" style="width: 240px" />
        <el-button :icon="Plus" @click="addOption">添加</el-button>
      </div>
    </el-dialog>

    <!-- 类型绑定 -->
    <el-dialog v-model="bindingOpen" :title="`类型绑定 · ${currentField?.name || ''}`" width="720px" append-to-body>
      <el-alert type="info" :closable="false" show-icon title="勾选需要展示该字段的 Issue 类型；必填字段保存时强制校验；默认值在创建未填写时自动应用。" style="margin-bottom: 12px" />
      <el-table :data="bindingRows" border size="small">
        <el-table-column label="Issue 类型" prop="typeName" width="120" />
        <el-table-column label="绑定" width="70" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.bound" />
          </template>
        </el-table-column>
        <el-table-column label="必填" width="70" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.required" :disabled="!row.bound" />
          </template>
        </el-table-column>
        <el-table-column label="默认值">
          <template #default="{ row }">
            <el-select v-if="currentField?.fieldType === 'SELECT'" v-model="row.defaultValue" :disabled="!row.bound" clearable placeholder="无" style="width: 100%">
              <el-option v-for="o in currentField.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
            </el-select>
            <el-select v-else-if="currentField?.fieldType === 'MULTI_SELECT'" v-model="row.defaultList" :disabled="!row.bound" multiple clearable placeholder="无" style="width: 100%">
              <el-option v-for="o in currentField.options || []" :key="o.optionId" :label="o.value" :value="String(o.optionId)" />
            </el-select>
            <el-select v-else-if="currentField?.fieldType === 'USER'" v-model="row.defaultValue" :disabled="!row.bound" clearable filterable placeholder="无" style="width: 100%">
              <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="String(m.userId)" />
            </el-select>
            <el-date-picker v-else-if="currentField?.fieldType === 'DATE'" v-model="row.defaultValue" :disabled="!row.bound" type="date" value-format="YYYY-MM-DD" placeholder="无" style="width: 100%" />
            <el-input-number v-else-if="currentField?.fieldType === 'NUMBER'" v-model="row.defaultNumber" :disabled="!row.bound" style="width: 100%" />
            <el-input v-else v-model="row.defaultValue" :disabled="!row.bound" placeholder="默认值" />
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="bindingOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitBindings">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑转迁规则 -->
    <el-dialog v-model="transitionOpen" :title="transitionForm.transitionId ? '编辑转迁规则' : '新建转迁规则'" width="640px" append-to-body destroy-on-close>
      <el-form ref="transitionRef" :model="transitionForm" :rules="transitionRules" label-width="110px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="transitionForm.name" placeholder="如 开始处理 / 完成" />
        </el-form-item>
        <el-form-item label="起始状态" prop="fromStatusId">
          <el-select v-model="transitionForm.fromStatusId" style="width: 100%" placeholder="转迁前的状态">
            <el-option v-for="s in statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
          </el-select>
        </el-form-item>
        <el-form-item label="目标状态" prop="toStatusId">
          <el-select v-model="transitionForm.toStatusId" style="width: 100%" placeholder="转迁后的状态">
            <el-option v-for="s in statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
          </el-select>
        </el-form-item>
        <el-form-item label="允许角色">
          <el-select v-model="transitionForm.allowedRoleList" multiple clearable placeholder="不限（全部角色可执行）" style="width: 100%">
            <el-option label="项目管理员" value="ADMIN" />
            <el-option label="项目成员" value="MEMBER" />
            <el-option label="访客" value="GUEST" />
          </el-select>
        </el-form-item>
        <el-form-item label="条件表达式">
          <el-input v-model="transitionForm.conditionExpr" placeholder="如 priority = HIGH and assignee IS NOT EMPTY" />
          <div class="form-tip">白名单字段：priority/assignee/reporter/status/issue_type/title/epic/component；运算符：= / != / IS [NOT] EMPTY；仅支持 and 连接</div>
        </el-form-item>
        <el-form-item label="必填字段">
          <el-select v-model="transitionForm.requiredFieldList_" multiple clearable placeholder="转迁前必须已填写的字段" style="width: 100%">
            <el-option v-for="k in requiredFieldOptions" :key="k.value" :label="k.label" :value="k.value" />
          </el-select>
          <div class="form-tip">未填写时转迁被拒并提示"请先填写必填字段：X"（经办人提示"请先指派经办人"）</div>
        </el-form-item>
        <el-form-item label="绑定工作流">
          <el-select v-model="transitionForm.workflowDefId" clearable placeholder="转迁成功后异步触发（可空）" style="width: 100%">
            <el-option v-for="d in publishedDefs" :key="d.defId" :label="`${d.defName}（#${d.defId}）`" :value="d.defId" />
          </el-select>
          <div class="form-tip">仅已发布流程可选；实例以业务单号 JIRA-ISSUE-{issueId} 追溯，失败仅记通知不回滚转迁</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="transitionForm.sort" :min="0" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transitionOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitTransition">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑自动化规则 -->
    <el-dialog v-model="automationOpen" :title="automationForm.ruleId ? '编辑自动化规则' : '新建自动化规则'" width="640px" append-to-body destroy-on-close>
      <el-form ref="automationRef" :model="automationForm" :rules="automationRules" label-width="110px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="automationForm.name" placeholder="如 指派即转迁" />
        </el-form-item>
        <el-form-item label="触发器" prop="trigger">
          <el-select v-model="automationForm.trigger" style="width: 100%">
            <el-option label="Issue 创建" value="CREATED" />
            <el-option label="状态转迁" value="TRANSITIONED" />
            <el-option label="指派变更" value="ASSIGNED" />
            <el-option label="评论添加" value="COMMENTED" />
          </el-select>
        </el-form-item>
        <el-form-item label="触发条件">
          <el-select v-model="automationForm.condField" clearable placeholder="字段（可空）" style="width: 150px">
            <el-option v-for="f in conditionFieldOptions" :key="f" :label="f" :value="f" />
          </el-select>
          <el-select v-model="automationForm.condOperator" clearable placeholder="运算符" style="width: 130px; margin-left: 8px">
            <el-option label="等于" value="=" />
            <el-option label="不等于" value="!=" />
            <el-option label="为空" value="EMPTY" />
            <el-option label="非空" value="NOT_EMPTY" />
          </el-select>
          <el-input v-if="automationForm.condOperator !== 'EMPTY' && automationForm.condOperator !== 'NOT_EMPTY'" v-model="automationForm.condValue" placeholder="值" style="width: 170px; margin-left: 8px" />
          <div class="form-tip">条件不填则对所有触发事件执行动作</div>
        </el-form-item>
        <el-form-item label="动作" required>
          <el-select v-model="automationForm.action" style="width: 100%" @change="onActionChange">
            <el-option label="设置字段值" value="SET_FIELD" />
            <el-option label="转迁状态" value="TRANSITION" />
            <el-option label="发送通知" value="NOTIFY" />
            <el-option label="调用 Webhook" value="WEBHOOK" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="automationForm.action === 'SET_FIELD'" label="字段 / 值">
          <el-select v-model="automationForm.actionField" style="width: 170px">
            <el-option v-for="f in setFieldOptions" :key="f.value" :label="f.label" :value="f.value" />
          </el-select>
          <el-input v-model="automationForm.actionValue" placeholder="值" style="width: 260px; margin-left: 8px" />
        </el-form-item>
        <el-form-item v-else-if="automationForm.action === 'TRANSITION'" label="目标状态">
          <el-select v-model="automationForm.actionStatusId" style="width: 100%">
            <el-option v-for="s in statuses" :key="s.statusId" :label="s.name" :value="s.statusId" />
          </el-select>
        </el-form-item>
        <el-form-item v-else-if="automationForm.action === 'NOTIFY'" label="通知内容">
          <el-input v-model="automationForm.actionContent" placeholder="通知给关注者与直接相关人" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="automationForm.enabled" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="automationOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitAutomation">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑 Webhook -->
    <el-dialog v-model="webhookOpen" :title="webhookForm.webhookId ? '编辑 Webhook' : '注册 Webhook'" width="620px" append-to-body destroy-on-close>
      <el-form ref="webhookRef" :model="webhookForm" :rules="webhookRules" label-width="110px">
        <el-form-item label="推送地址" prop="url">
          <el-input v-model="webhookForm.url" placeholder="http://receiver.example/hook" />
        </el-form-item>
        <el-form-item label="签名密钥">
          <el-input v-model="webhookForm.secret" placeholder="用于 HMAC-SHA256 签名（可空）" show-password />
        </el-form-item>
        <el-form-item label="订阅事件" prop="eventList">
          <el-select v-model="webhookForm.eventList" multiple placeholder="选择要推送的事件" style="width: 100%">
            <el-option label="Issue 创建" value="CREATED" />
            <el-option label="状态转迁" value="TRANSITIONED" />
            <el-option label="指派变更" value="ASSIGNED" />
            <el-option label="评论添加" value="COMMENTED" />
          </el-select>
          <div class="form-tip">POST JSON 推送（事件类型 / Issue 编号 / 变更摘要），签名头 X-Jira-Signature；失败重试后记入投递日志</div>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="webhookForm.enabled" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="webhookOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitWebhook">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 投递日志 -->
    <el-dialog v-model="logOpen" title="Webhook 投递日志" width="760px" append-to-body>
      <el-table :data="logRows" border size="small">
        <el-table-column label="事件" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ eventLabel(row.event) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'SUCCESS' ? 'success' : 'danger'">{{ row.status === 'SUCCESS' ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="重试次数" prop="retryCount" width="90" align="center" />
        <el-table-column label="最后错误" prop="lastError" min-width="130" show-overflow-tooltip />
        <el-table-column label="时间" prop="createTime" width="170" />
      </el-table>
    </el-dialog>

    <!-- 新建/编辑标签 -->
    <el-dialog v-model="labelOpen" :title="labelForm.labelId ? '编辑标签' : '新建标签'" width="440px" append-to-body destroy-on-close>
      <el-form ref="labelRef" :model="labelForm" :rules="labelRules" label-width="80px">
        <el-form-item label="标签名" prop="name">
          <el-input v-model="labelForm.name" maxlength="50" show-word-limit placeholder="如 后端 / 性能" />
        </el-form-item>
        <el-form-item label="颜色">
          <el-color-picker v-model="labelForm.color" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="labelOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitLabel">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑组件 -->
    <el-dialog v-model="componentOpen" :title="componentForm.componentId ? '编辑组件' : '新建组件'" width="480px" append-to-body destroy-on-close>
      <el-form ref="componentRef" :model="componentForm" :rules="componentRules" label-width="100px">
        <el-form-item label="组件名" prop="name">
          <el-input v-model="componentForm.name" maxlength="100" show-word-limit placeholder="如 网关" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="componentForm.description" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="组件职责说明" />
        </el-form-item>
        <el-form-item label="默认经办人">
          <el-select v-model="componentForm.defaultAssigneeId" placeholder="无（可空）" clearable filterable style="width: 100%">
            <el-option v-for="m in memberOptions" :key="m.userId" :label="m.nickname || m.username" :value="m.userId" />
          </el-select>
          <div class="form-tip">创建 Issue 归属该组件且未指定经办人时按默认经办人填入</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="componentOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitComponent">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑 Issue 类型 -->
    <el-dialog v-model="typeOpen" :title="typeForm.typeId ? '编辑 Issue 类型' : '新增 Issue 类型'" width="480px" append-to-body destroy-on-close>
      <el-form ref="typeRef" :model="typeForm" :rules="typeRules" label-width="100px">
        <el-form-item label="类型名" prop="name">
          <el-input v-model="typeForm.name" maxlength="50" show-word-limit placeholder="如 需求" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="typeForm.icon" placeholder="如 EPIC / TASK（展示用）" />
        </el-form-item>
        <el-form-item label="颜色">
          <el-select v-model="typeForm.color" clearable placeholder="无" style="width: 100%">
            <el-option v-for="c in typeColorOptions" :key="c" :label="c" :value="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="允许子任务">
          <el-switch v-model="typeForm.enableSubtask" active-text="允许" inactive-text="禁止" />
          <div class="form-tip">关闭后该类型下不能再挂子任务（既有子任务不受影响）</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="typeForm.sort" :min="0" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="typeOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitType">确 定</el-button>
      </template>
    </el-dialog>

    <!-- 新建/编辑状态 -->
    <el-dialog v-model="statusOpen" :title="statusForm.statusId ? '编辑状态' : '新增状态'" width="440px" append-to-body destroy-on-close>
      <el-form ref="statusRef" :model="statusForm" :rules="statusRules" label-width="80px">
        <el-form-item label="状态名" prop="name">
          <el-input v-model="statusForm.name" maxlength="50" show-word-limit placeholder="如 待验收" />
        </el-form-item>
        <el-form-item label="类别" prop="category">
          <el-select v-model="statusForm.category" style="width: 100%">
            <el-option label="待办（TODO）" value="TODO" />
            <el-option label="进行中（DOING）" value="DOING" />
            <el-option label="完成（DONE）" value="DONE" />
          </el-select>
          <div class="form-tip">类别是报表与看板的聚合口径，创建后可改</div>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="statusForm.sort" :min="0" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="statusOpen = false">取 消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitStatus">确 定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Delete, Download, Upload } from '@element-plus/icons-vue'
import {
  listFields, addField, editField, delField,
  addFieldOption, editFieldOption, delFieldOption, saveFieldBindings,
  listTransitions, addTransition, editTransition, delTransition,
  listAutomation, addAutomation, editAutomation, enableAutomation, delAutomation,
  listWebhooks, addWebhook, editWebhook, enableWebhook, delWebhook, webhookLogs,
  listLabels, addLabel, editLabel, delLabel,
  listComponents, addComponent, editComponent, delComponent,
  listIssueTypes, addIssueType, editIssueType, delIssueType,
  listStatuses, addStatus, editStatus, delStatus,
  importTemplate, importIssues
} from '@/api/jira'
import { allProjects, projectMembers, issueOptions } from '@/api/jira'
import { listDefs } from '@/api/workflow'
import { useUserStore } from '@/stores/modules/user'

const userStore = useUserStore()

/** 按钮权限：超管角色或拥有指定权限字符 */
function hasPerm(perms) {
  return userStore.permissions?.includes(perms) || userStore.roles?.includes('admin')
}
const canAddField = computed(() => hasPerm('jira:field:add'))
const canEditField = computed(() => hasPerm('jira:field:edit'))
const canRemoveField = computed(() => hasPerm('jira:field:remove'))
const canEditWorkflow = computed(() => hasPerm('jira:workflow:edit'))
const canEditAutomation = computed(() => hasPerm('jira:automation:edit'))
const canEditWebhook = computed(() => hasPerm('jira:webhook:edit'))
const canAddLabel = computed(() => hasPerm('jira:label:add'))
const canEditLabel = computed(() => hasPerm('jira:label:edit'))
const canRemoveLabel = computed(() => hasPerm('jira:label:remove'))
const canAddComponent = computed(() => hasPerm('jira:component:add'))
const canEditComponent = computed(() => hasPerm('jira:component:edit'))
const canRemoveComponent = computed(() => hasPerm('jira:component:remove'))
const canAddType = computed(() => hasPerm('jira:type:add'))
const canEditType = computed(() => hasPerm('jira:type:edit'))
const canRemoveType = computed(() => hasPerm('jira:type:remove'))
const canAddStatus = computed(() => hasPerm('jira:status:add'))
const canEditStatus = computed(() => hasPerm('jira:status:edit'))
const canRemoveStatus = computed(() => hasPerm('jira:status:remove'))

const submitting = ref(false)
const projects = ref([])
const projectId = ref(undefined)
const activeTab = ref('field')
const memberOptions = ref([])
const issueTypes = ref([])
const statuses = ref([])
const publishedDefs = ref([])

const typeOptions = [
  { label: '文本', value: 'TEXT' },
  { label: '数字', value: 'NUMBER' },
  { label: '日期', value: 'DATE' },
  { label: '单选', value: 'SELECT' },
  { label: '多选', value: 'MULTI_SELECT' },
  { label: '人员', value: 'USER' }
]

const requiredFieldOptions = [
  { label: '经办人', value: 'assignee_id' },
  { label: '优先级', value: 'priority' },
  { label: '标题', value: 'title' },
  { label: '描述', value: 'description' },
  { label: '截止日期', value: 'due_date' },
  { label: '开始日期', value: 'start_date' },
  { label: '预估工时', value: 'estimate_hours' },
  { label: '标签', value: 'label_ids' },
  { label: '组件', value: 'component_id' },
  { label: 'Epic', value: 'epic_id' },
  { label: 'Sprint', value: 'sprint_id' },
  { label: '修复版本', value: 'fix_version_ids' },
  { label: '影响版本', value: 'affected_version_ids' }
]

const conditionFieldOptions = ['priority', 'assignee', 'reporter', 'status', 'issue_type', 'title', 'epic', 'component']
const setFieldOptions = [
  { label: '优先级', value: 'priority' },
  { label: '经办人ID', value: 'assignee_id' },
  { label: '标题', value: 'title' },
  { label: 'Epic ID', value: 'epic_id' },
  { label: 'Sprint ID', value: 'sprint_id' },
  { label: '组件 ID', value: 'component_id' },
  { label: '标签ID串', value: 'label_ids' }
]

function typeLabel(t) {
  return typeOptions.find((o) => o.value === t)?.label || t
}
function isSelect(f) {
  return f?.fieldType === 'SELECT' || f?.fieldType === 'MULTI_SELECT'
}
function boundTypeNames(row) {
  const map = new Map((issueTypes.value || []).map((t) => [t.typeId, t.name]))
  return (row.bindings || []).filter((b) => b.projectId === projectId.value).map((b) => map.get(b.issueTypeId) || b.issueTypeId)
}
function roleLabels(roles) {
  return roles.split(',').filter(Boolean).map((r) => ({ ADMIN: '项目管理员', MEMBER: '项目成员', GUEST: '访客' }[r] || r)).join('/')
}
function triggerLabel(t) {
  return { CREATED: 'Issue 创建', TRANSITIONED: '状态转迁', ASSIGNED: '指派变更', COMMENTED: '评论添加' }[t] || t
}
function triggerTag(t) {
  return { CREATED: 'info', TRANSITIONED: 'primary', ASSIGNED: 'warning', COMMENTED: 'success' }[t] || 'info'
}
function eventLabel(e) {
  return { CREATED: '创建', TRANSITIONED: '转迁', ASSIGNED: '指派', COMMENTED: '评论', AUTOMATION: '自动化' }[e] || e
}
function requiredLabel(k) {
  return requiredFieldOptions.find((o) => o.value === k)?.label || k
}
function requiredList(json) {
  try {
    return JSON.parse(json || '[]')
  } catch (e) {
    return []
  }
}

/* ------------------------------ 字段管理 ------------------------------ */

const fieldLoading = ref(false)
const fieldRows = ref([])
const fieldOpen = ref(false)
const fieldRef = ref()
const currentField = ref(null)
const defaultFieldForm = () => ({
  fieldId: undefined,
  fieldKey: '',
  name: '',
  fieldType: 'TEXT',
  description: '',
  options: []
})
const fieldForm_ = ref(defaultFieldForm())
const fieldRules = {
  fieldKey: [
    { required: true, message: '字段键不能为空', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9_]{1,49}$/, message: '小写字母开头，仅字母/数字/下划线，长度 2-50', trigger: 'blur' }
  ],
  name: [{ required: true, message: '字段名称不能为空', trigger: 'blur' }],
  fieldType: [{ required: true, message: '请选择类型', trigger: 'change' }]
}

function fetchFields() {
  fieldLoading.value = true
  listFields(projectId.value ? { projectId: projectId.value } : {})
    .then((res) => {
      fieldRows.value = res || []
    })
    .finally(() => {
      fieldLoading.value = false
    })
}
/* ------------------------------ 导入导出（任务组 10） ------------------------------ */

const importing = ref(false)
const importResult = ref(null)

function saveBlob(res, fileName) {
  const blob = res?.data instanceof Blob ? res.data : new Blob([res])
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = fileName
  a.click()
  URL.revokeObjectURL(url)
}

function handleDownloadTemplate() {
  importTemplate().then((res) => {
    saveBlob(res, 'jira-issue-import-template.csv')
    ElMessage.success('模板已下载（UTF-8 with BOM）')
  })
}

/** el-upload before-upload：返回 false 阻止默认上传，手动走 FormData 提交 */
function handleImportUpload(file) {
  if (!projectId.value) {
    ElMessage.warning('请先选择项目')
    return false
  }
  importing.value = true
  importResult.value = null
  importIssues(projectId.value, file)
    .then((res) => {
      importResult.value = res
      ElMessage.success(`导入成功：${res?.imported ?? 0} 条`)
    })
    .finally(() => {
      importing.value = false
    })
  return false
}

function onProjectChange() {
  reloadActiveTab()
  importResult.value = null
  if (projectId.value) {
    issueOptions(projectId.value)
      .then((res) => {
        issueTypes.value = res?.types || []
        statuses.value = res?.statuses || []
      })
      .catch(() => {
        issueTypes.value = []
        statuses.value = []
      })
    projectMembers(projectId.value)
      .then((res) => { memberOptions.value = res || [] })
      .catch(() => { memberOptions.value = [] })
    listDefs({ pageSize: 100, pageNum: 1 })
      .then((res) => {
        const rows = res?.rows || res || []
        publishedDefs.value = rows.filter((d) => d.status === 1)
      })
      .catch(() => { publishedDefs.value = [] })
  } else {
    issueTypes.value = []
    statuses.value = []
    memberOptions.value = []
    publishedDefs.value = []
  }
}
function reloadActiveTab() {
  if (activeTab.value === 'field') fetchFields()
  if (activeTab.value === 'transition') fetchTransitions()
  if (activeTab.value === 'automation') fetchAutomation()
  if (activeTab.value === 'webhook') fetchWebhooks()
  if (activeTab.value === 'label') fetchLabels()
  if (activeTab.value === 'component') fetchComponents()
  if (activeTab.value === 'type') fetchTypes()
  if (activeTab.value === 'status') fetchStatuses()
}
function openAddField() {
  fieldForm_.value = defaultFieldForm()
  fieldOpen.value = true
}
function openEditField(row) {
  fieldForm_.value = {
    fieldId: row.fieldId,
    fieldKey: row.fieldKey,
    name: row.name,
    fieldType: row.fieldType,
    description: row.description,
    options: []
  }
  fieldOpen.value = true
}
function submitField() {
  fieldRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const data = { ...fieldForm_.value }
    if (data.fieldId) {
      editField({ fieldId: data.fieldId, name: data.name, description: data.description })
        .then(() => {
          ElMessage.success('已保存')
          fieldOpen.value = false
          fetchFields()
        })
        .finally(() => { submitting.value = false })
    } else {
      addField(data)
        .then(() => {
          ElMessage.success('新增成功')
          fieldOpen.value = false
          fetchFields()
        })
        .finally(() => { submitting.value = false })
    }
  })
}
function toggleEnabled(row) {
  editField({ fieldId: row.fieldId, enabled: row.enabled })
    .then(() => {
      ElMessage.success(row.enabled ? '已启用' : '已停用（历史值保留，表单不再显示）')
    })
    .catch(() => {
      row.enabled = row.enabled === 1 ? 0 : 1
    })
}
function handleDeleteField(row) {
  ElMessageBox.confirm(`确认删除字段「${row.name}」？其全部值与绑定关系将一并删除。`, '警告', { type: 'warning' }).then(() => {
    delField(row.fieldId).then(() => {
      ElMessage.success('删除成功')
      fetchFields()
    })
  })
}

/* 选项管理 */
const optionOpen = ref(false)
const newOptionValue = ref('')
function openOptions(row) {
  currentField.value = row
  ;(row.options || []).forEach((o) => { o._editing = false })
  newOptionValue.value = ''
  optionOpen.value = true
}
function editOption(row) {
  row._editing = true
  row._value = row.value
}
function cancelOption(row) {
  row._editing = false
  row._value = undefined
}
function saveOption(row) {
  const value = (row._value || '').trim()
  if (!value) {
    ElMessage.warning('选项值不能为空')
    return
  }
  editFieldOption({ optionId: row.optionId, value })
    .then(() => {
      row.value = value
      row._editing = false
      row._value = undefined
      ElMessage.success('已保存')
    })
}
function addOption() {
  const value = (newOptionValue.value || '').trim()
  if (!value) {
    ElMessage.warning('选项值不能为空')
    return
  }
  addFieldOption({ fieldId: currentField.value.fieldId, value })
    .then((res) => {
      currentField.value.options = currentField.value.options || []
      currentField.value.options.push({ optionId: res?.optionId, fieldId: currentField.value.fieldId, value, sort: currentField.value.options.length })
      newOptionValue.value = ''
      ElMessage.success('已添加')
    })
}
function removeOption(row) {
  delFieldOption(row.optionId)
    .then(() => {
      currentField.value.options = (currentField.value.options || []).filter((o) => o.optionId !== row.optionId)
      ElMessage.success('已删除')
    })
    .catch(() => { /* 被引用时后端拒绝并提示受影响数量 */ })
}

/* 类型绑定 */
const bindingOpen = ref(false)
const bindingRows = ref([])
function openBindings(row) {
  currentField.value = row
  const existing = new Map((row.bindings || []).filter((b) => b.projectId === projectId.value).map((b) => [b.issueTypeId, b]))
  bindingRows.value = (issueTypes.value || []).map((t) => {
    const b = existing.get(t.typeId)
    const row2 = {
      issueTypeId: t.typeId,
      typeName: t.name,
      bound: !!b,
      required: !!b?.required,
      defaultValue: '',
      defaultList: [],
      defaultNumber: undefined
    }
    const dv = b?.defaultValue || ''
    if (dv) {
      if (row.fieldType === 'MULTI_SELECT') row2.defaultList = dv.split(',').map((s) => s.trim()).filter(Boolean)
      else if (row.fieldType === 'NUMBER') row2.defaultNumber = Number(dv)
      else row2.defaultValue = dv
    }
    return row2
  })
  bindingOpen.value = true
}
function submitBindings() {
  const bindings = bindingRows.value
    .filter((r) => r.bound)
    .map((r) => {
      let defaultValue = ''
      if (currentField.value.fieldType === 'MULTI_SELECT') defaultValue = (r.defaultList || []).join(',')
      else if (currentField.value.fieldType === 'NUMBER') defaultValue = r.defaultNumber == null ? '' : String(r.defaultNumber)
      else defaultValue = r.defaultValue || ''
      return { issueTypeId: r.issueTypeId, required: r.required ? 1 : 0, defaultValue }
    })
  submitting.value = true
  saveFieldBindings({ fieldId: currentField.value.fieldId, projectId: projectId.value, bindings })
    .then(() => {
      ElMessage.success('绑定已保存')
      bindingOpen.value = false
      fetchFields()
    })
    .finally(() => { submitting.value = false })
}

/* ------------------------------ 转迁规则 ------------------------------ */

const transitionLoading = ref(false)
const transitionRows = ref([])
const transitionOpen = ref(false)
const transitionRef = ref()
const defaultTransitionForm = () => ({
  transitionId: undefined,
  projectId: undefined,
  name: '',
  fromStatusId: undefined,
  toStatusId: undefined,
  allowedRoleList: [],
  conditionExpr: '',
  requiredFieldList_: [],
  workflowDefId: undefined,
  sort: 0
})
const transitionForm = ref(defaultTransitionForm())
const transitionRules = {
  name: [{ required: true, message: '名称不能为空', trigger: 'blur' }],
  fromStatusId: [{ required: true, message: '请选择起始状态', trigger: 'change' }],
  toStatusId: [{ required: true, message: '请选择目标状态', trigger: 'change' }]
}

function fetchTransitions() {
  if (!projectId.value) {
    transitionRows.value = []
    return
  }
  transitionLoading.value = true
  listTransitions(projectId.value)
    .then((res) => { transitionRows.value = res || [] })
    .finally(() => { transitionLoading.value = false })
}
function openAddTransition() {
  transitionForm.value = { ...defaultTransitionForm(), projectId: projectId.value }
  transitionOpen.value = true
}
function openEditTransition(row) {
  transitionForm.value = {
    transitionId: row.transitionId,
    projectId: row.projectId,
    name: row.name,
    fromStatusId: row.fromStatusId,
    toStatusId: row.toStatusId,
    allowedRoleList: (row.allowedRoles || '').split(',').filter(Boolean),
    conditionExpr: row.conditionExpr || '',
    requiredFieldList_: requiredList(row.requiredFields),
    workflowDefId: row.workflowDefId || undefined,
    sort: row.sort || 0
  }
  transitionOpen.value = true
}
function submitTransition() {
  transitionRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = transitionForm.value
    const data = {
      transitionId: f.transitionId,
      projectId: f.projectId || projectId.value,
      name: f.name,
      fromStatusId: f.fromStatusId,
      toStatusId: f.toStatusId,
      allowedRoles: (f.allowedRoleList || []).join(','),
      conditionExpr: f.conditionExpr || '',
      requiredFields: JSON.stringify(f.requiredFieldList_ || []),
      workflowDefId: f.workflowDefId || null,
      sort: f.sort || 0
    }
    const api = data.transitionId ? editTransition(data) : addTransition(data)
    api
      .then(() => {
        ElMessage.success(data.transitionId ? '已保存' : '新增成功')
        transitionOpen.value = false
        fetchTransitions()
      })
      .finally(() => { submitting.value = false })
  })
}
function handleDeleteTransition(row) {
  ElMessageBox.confirm(`确认删除转迁规则「${row.name}」？删除后该起止状态间转迁将被拒绝。`, '警告', { type: 'warning' }).then(() => {
    delTransition(row.transitionId).then(() => {
      ElMessage.success('删除成功')
      fetchTransitions()
    })
  })
}

/* ------------------------------ 自动化规则 ------------------------------ */

const automationLoading = ref(false)
const automationRows = ref([])
const automationOpen = ref(false)
const automationRef = ref()
const defaultAutomationForm = () => ({
  ruleId: undefined,
  projectId: undefined,
  name: '',
  trigger: 'ASSIGNED',
  condField: undefined,
  condOperator: undefined,
  condValue: '',
  action: 'TRANSITION',
  actionField: 'priority',
  actionValue: '',
  actionStatusId: undefined,
  actionContent: '',
  enabled: true
})
const automationForm = ref(defaultAutomationForm())
const automationRules = {
  name: [{ required: true, message: '规则名称不能为空', trigger: 'blur' }],
  trigger: [{ required: true, message: '请选择触发器', trigger: 'change' }]
}

function fetchAutomation() {
  if (!projectId.value) {
    automationRows.value = []
    return
  }
  automationLoading.value = true
  listAutomation(projectId.value)
    .then((res) => { automationRows.value = res || [] })
    .finally(() => { automationLoading.value = false })
}
function openAddAutomation() {
  automationForm.value = { ...defaultAutomationForm(), projectId: projectId.value }
  automationOpen.value = true
}
function openEditAutomation(row) {
  const a = {}
  const action = {}
  try {
    Object.assign(action, JSON.parse(row.actionJson || '{}'))
  } catch (e) { /* 忽略 */ }
  a.action = action.action || 'TRANSITION'
  a.actionField = action.field || 'priority'
  a.actionValue = action.value || ''
  a.actionStatusId = action.statusId
  a.actionContent = action.content || ''
  const cond = {}
  const c = {}
  try {
    const parsed = JSON.parse(row.conditionJson || '{}')
    if (parsed.conditions && parsed.conditions.length) Object.assign(c, parsed.conditions[0])
  } catch (e) { /* 忽略 */ }
  a.condField = c.field
  a.condOperator = c.operator
  a.condValue = c.value || ''
  automationForm.value = {
    ruleId: row.ruleId,
    projectId: row.projectId,
    name: row.name,
    trigger: row.trigger,
    ...a,
    enabled: row.enabled === 1
  }
  automationOpen.value = true
}
function onActionChange() { /* 切换动作类型时重置参数由弹窗销毁重建 */ }

function buildConditionJson() {
  const f = automationForm.value
  if (!f.condField || !f.condOperator) return ''
  const cond = { field: f.condField, operator: f.condOperator }
  if (f.condOperator !== 'EMPTY' && f.condOperator !== 'NOT_EMPTY') {
    if (!f.condValue) {
      ElMessage.warning('请填写条件值')
      return null
    }
    cond.value = f.condValue
  }
  return JSON.stringify({ conditions: [cond] })
}

function buildActionJson() {
  const f = automationForm.value
  switch (f.action) {
    case 'SET_FIELD': {
      if (!f.actionField || f.actionValue === '') {
        ElMessage.warning('请填写动作字段与值')
        return null
      }
      return JSON.stringify({ action: 'SET_FIELD', field: f.actionField, value: String(f.actionValue) })
    }
    case 'TRANSITION': {
      if (!f.actionStatusId) {
        ElMessage.warning('请选择目标状态')
        return null
      }
      return JSON.stringify({ action: 'TRANSITION', statusId: f.actionStatusId })
    }
    case 'NOTIFY':
      return JSON.stringify({ action: 'NOTIFY', content: f.actionContent || '' })
    case 'WEBHOOK':
      return JSON.stringify({ action: 'WEBHOOK' })
    default:
      return null
  }
}

function submitAutomation() {
  automationRef.value.validate((valid) => {
    if (!valid) return
    const conditionJson = buildConditionJson()
    if (conditionJson === null) return
    const actionJson = buildActionJson()
    if (actionJson === null) return
    submitting.value = true
    const f = automationForm.value
    const data = {
      ruleId: f.ruleId,
      projectId: f.projectId || projectId.value,
      name: f.name,
      trigger: f.trigger,
      conditionJson,
      actionJson,
      enabled: f.enabled ? 1 : 0
    }
    const api = data.ruleId ? editAutomation(data) : addAutomation(data)
    api
      .then(() => {
        ElMessage.success(data.ruleId ? '已保存' : '新增成功')
        automationOpen.value = false
        fetchAutomation()
      })
      .finally(() => { submitting.value = false })
  })
}
function toggleAutomation(row, enabled) {
  enableAutomation(row.ruleId, enabled).then(() => {
    row.enabled = enabled ? 1 : 0
    ElMessage.success(enabled ? '已启用' : '已停用')
  })
}
function handleDeleteAutomation(row) {
  ElMessageBox.confirm(`确认删除自动化规则「${row.name}」？`, '警告', { type: 'warning' }).then(() => {
    delAutomation(row.ruleId).then(() => {
      ElMessage.success('删除成功')
      fetchAutomation()
    })
  })
}

/* ------------------------------ Webhook ------------------------------ */

const webhookLoading = ref(false)
const webhookRows = ref([])
const webhookOpen = ref(false)
const webhookRef = ref()
const logOpen = ref(false)
const logRows = ref([])
const defaultWebhookForm = () => ({
  webhookId: undefined,
  projectId: undefined,
  url: '',
  secret: '',
  eventList: [],
  enabled: true
})
const webhookForm = ref(defaultWebhookForm())
const webhookRules = {
  url: [
    { required: true, message: '推送地址不能为空', trigger: 'blur' },
    { pattern: /^https?:\/\//, message: '必须以 http:// 或 https:// 开头', trigger: 'blur' }
  ],
  eventList: [{ required: true, type: 'array', message: '请选择订阅事件', trigger: 'change' }]
}

function fetchWebhooks() {
  if (!projectId.value) {
    webhookRows.value = []
    return
  }
  webhookLoading.value = true
  listWebhooks(projectId.value)
    .then((res) => { webhookRows.value = res || [] })
    .finally(() => { webhookLoading.value = false })
}
function openAddWebhook() {
  webhookForm.value = { ...defaultWebhookForm(), projectId: projectId.value }
  webhookOpen.value = true
}
function openEditWebhook(row) {
  webhookForm.value = {
    webhookId: row.webhookId,
    projectId: row.projectId,
    url: row.url,
    secret: row.secret || '',
    eventList: (row.events || '').split(',').filter(Boolean),
    enabled: row.enabled === 1
  }
  webhookOpen.value = true
}
function submitWebhook() {
  webhookRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = webhookForm.value
    const data = {
      webhookId: f.webhookId,
      projectId: f.projectId || projectId.value,
      url: f.url,
      secret: f.secret,
      events: (f.eventList || []).join(','),
      enabled: f.enabled ? 1 : 0
    }
    const api = data.webhookId ? editWebhook(data) : addWebhook(data)
    api
      .then(() => {
        ElMessage.success(data.webhookId ? '已保存' : '注册成功')
        webhookOpen.value = false
        fetchWebhooks()
      })
      .finally(() => { submitting.value = false })
  })
}
function toggleWebhook(row, enabled) {
  enableWebhook(row.webhookId, enabled).then(() => {
    row.enabled = enabled ? 1 : 0
    ElMessage.success(enabled ? '已启用' : '已停用')
  })
}
function handleDeleteWebhook(row) {
  ElMessageBox.confirm(`确认删除 Webhook「${row.url}」？`, '警告', { type: 'warning' }).then(() => {
    delWebhook(row.webhookId).then(() => {
      ElMessage.success('删除成功')
      fetchWebhooks()
    })
  })
}
function openLogs(row) {
  webhookLogs(row.webhookId).then((res) => {
    logRows.value = res || []
    logOpen.value = true
  })
}

/* ------------------------------ 标签管理（G2） ------------------------------ */

const labelLoading = ref(false)
const labelRows = ref([])
const labelOpen = ref(false)
const labelRef = ref()
const defaultLabelForm = () => ({ labelId: undefined, name: '', color: '#409eff' })
const labelForm = ref(defaultLabelForm())
const labelRules = { name: [{ required: true, message: '标签名不能为空', trigger: 'blur' }] }

function fetchLabels() {
  if (!projectId.value) {
    labelRows.value = []
    return
  }
  labelLoading.value = true
  listLabels(projectId.value)
    .then((res) => { labelRows.value = res || [] })
    .finally(() => { labelLoading.value = false })
}
function openAddLabel() {
  labelForm.value = defaultLabelForm()
  labelOpen.value = true
}
function openEditLabel(row) {
  labelForm.value = { labelId: row.labelId, name: row.name, color: row.color || '#409eff' }
  labelOpen.value = true
}
function submitLabel() {
  labelRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = labelForm.value
    const api = f.labelId
      ? editLabel({ labelId: f.labelId, name: f.name, color: f.color })
      : addLabel({ projectId: projectId.value, name: f.name, color: f.color })
    api
      .then(() => {
        ElMessage.success(f.labelId ? '已保存' : '新增成功')
        labelOpen.value = false
        fetchLabels()
      })
      .finally(() => { submitting.value = false })
  })
}
function handleDeleteLabel(row) {
  ElMessageBox.confirm(`确认删除标签「${row.name}」？它将从所有 Issue 的标签中移除，Issue 本身不受影响。`, '警告', { type: 'warning' }).then(() => {
    delLabel(row.labelId).then(() => {
      ElMessage.success('删除成功')
      fetchLabels()
    })
  })
}

/* ------------------------------ 组件管理（G3） ------------------------------ */

const componentLoading = ref(false)
const componentRows = ref([])
const componentOpen = ref(false)
const componentRef = ref()
const defaultComponentForm = () => ({ componentId: undefined, name: '', description: '', defaultAssigneeId: undefined })
const componentForm = ref(defaultComponentForm())
const componentRules = { name: [{ required: true, message: '组件名不能为空', trigger: 'blur' }] }

function fetchComponents() {
  if (!projectId.value) {
    componentRows.value = []
    return
  }
  componentLoading.value = true
  listComponents(projectId.value)
    .then((res) => { componentRows.value = res || [] })
    .finally(() => { componentLoading.value = false })
}
function openAddComponent() {
  componentForm.value = defaultComponentForm()
  componentOpen.value = true
}
function openEditComponent(row) {
  componentForm.value = {
    componentId: row.componentId,
    name: row.name,
    description: row.description || '',
    defaultAssigneeId: row.defaultAssigneeId || undefined
  }
  componentOpen.value = true
}
function submitComponent() {
  componentRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = componentForm.value
    const api = f.componentId
      ? editComponent({ componentId: f.componentId, name: f.name, description: f.description, defaultAssigneeId: f.defaultAssigneeId || null })
      : addComponent({ projectId: projectId.value, name: f.name, description: f.description, defaultAssigneeId: f.defaultAssigneeId || null })
    api
      .then(() => {
        ElMessage.success(f.componentId ? '已保存' : '新增成功')
        componentOpen.value = false
        fetchComponents()
      })
      .finally(() => { submitting.value = false })
  })
}
function handleDeleteComponent(row) {
  ElMessageBox.confirm(`确认删除组件「${row.name}」？引用它的 Issue 将移出该组件归属。`, '警告', { type: 'warning' }).then(() => {
    delComponent(row.componentId).then(() => {
      ElMessage.success('删除成功')
      fetchComponents()
    })
  })
}

/* ---------------------------- Issue 类型（G5） ---------------------------- */

const typeLoading = ref(false)
const typeRows = ref([])
const typeOpen = ref(false)
const typeRef = ref()
const typeColorOptions = ['primary', 'success', 'warning', 'danger', 'info']
const defaultTypeForm = () => ({ typeId: undefined, name: '', icon: '', color: '', enableSubtask: true, sort: undefined })
const typeForm = ref(defaultTypeForm())
const typeRules = { name: [{ required: true, message: '类型名不能为空', trigger: 'blur' }] }

function fetchTypes() {
  if (!projectId.value) {
    typeRows.value = []
    return
  }
  typeLoading.value = true
  listIssueTypes(projectId.value)
    .then((res) => { typeRows.value = res || [] })
    .finally(() => { typeLoading.value = false })
}
function openAddType() {
  typeForm.value = { ...defaultTypeForm() }
  typeOpen.value = true
}
function openEditType(row) {
  typeForm.value = {
    typeId: row.typeId,
    name: row.name,
    icon: row.icon || '',
    color: row.color || '',
    enableSubtask: row.enableSubtask === 1,
    sort: row.sort
  }
  typeOpen.value = true
}
function submitType() {
  typeRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = typeForm.value
    const data = {
      typeId: f.typeId,
      name: f.name,
      icon: f.icon || '',
      color: f.color || '',
      enableSubtask: f.enableSubtask ? 1 : 0,
      sort: f.sort
    }
    const api = f.typeId ? editIssueType(data) : addIssueType({ ...data, projectId: projectId.value })
    api
      .then(() => {
        ElMessage.success(f.typeId ? '已保存' : '新增成功')
        typeOpen.value = false
        fetchTypes()
      })
      .finally(() => { submitting.value = false })
  })
}
function toggleType(row, enabled) {
  editIssueType({ typeId: row.typeId, enabled: enabled ? 1 : 0 })
    .then(() => {
      row.enabled = enabled ? 1 : 0
      ElMessage.success(enabled ? '已启用' : '已停用（不可用于新建，既有 Issue 不受影响）')
    })
    .catch(() => { /* 拦截器已提示 */ })
}
function handleDeleteType(row) {
  ElMessageBox.confirm(`确认删除类型「${row.name}」？被 Issue 或字段绑定引用时将被拒绝。`, '警告', { type: 'warning' }).then(() => {
    delIssueType(row.typeId).then(() => {
      ElMessage.success('删除成功')
      fetchTypes()
    })
  })
}

/* ------------------------------ 状态（G6） ------------------------------ */

const statusLoading = ref(false)
const statusRows = ref([])
const statusOpen = ref(false)
const statusRef = ref()
const defaultStatusForm = () => ({ statusId: undefined, name: '', category: 'TODO', sort: undefined })
const statusForm = ref(defaultStatusForm())
const statusRules = {
  name: [{ required: true, message: '状态名不能为空', trigger: 'blur' }],
  category: [{ required: true, message: '请选择类别', trigger: 'change' }]
}

function categoryLabel(c) {
  return { TODO: '待办', DOING: '进行中', DONE: '完成' }[c] || c
}
function categoryTag(c) {
  return { TODO: 'info', DOING: 'primary', DONE: 'success' }[c] || 'info'
}

function fetchStatuses() {
  if (!projectId.value) {
    statusRows.value = []
    return
  }
  statusLoading.value = true
  listStatuses(projectId.value)
    .then((res) => { statusRows.value = res || [] })
    .finally(() => { statusLoading.value = false })
}
function openAddStatus() {
  statusForm.value = { ...defaultStatusForm() }
  statusOpen.value = true
}
function openEditStatus(row) {
  statusForm.value = { statusId: row.statusId, name: row.name, category: row.category, sort: row.sort }
  statusOpen.value = true
}
function submitStatus() {
  statusRef.value.validate((valid) => {
    if (!valid) return
    submitting.value = true
    const f = statusForm.value
    const api = f.statusId
      ? editStatus({ statusId: f.statusId, name: f.name, category: f.category, sort: f.sort })
      : addStatus({ projectId: projectId.value, name: f.name, category: f.category, sort: f.sort })
    api
      .then(() => {
        ElMessage.success(f.statusId ? '已保存' : '新增成功')
        statusOpen.value = false
        fetchStatuses()
      })
      .finally(() => { submitting.value = false })
  })
}
function handleDeleteStatus(row) {
  ElMessageBox.confirm(`确认删除状态「${row.name}」？被 Issue/转迁规则/看板列引用时将被拒绝。`, '警告', { type: 'warning' }).then(() => {
    delStatus(row.statusId).then(() => {
      ElMessage.success('删除成功')
      fetchStatuses()
    })
  })
}

onMounted(() => {
  allProjects().then((res) => {
    projects.value = res || []
  })
  fetchFields()
})
</script>

<style scoped>
.form-tip {
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
  margin-top: 4px;
  width: 100%;
}
.empty-tip {
  color: #909399;
  font-size: 13px;
  padding: 8px 0;
}
.transfer-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.transfer-result {
  color: #67c23a;
  font-size: 13px;
}
.label-dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
}
</style>
