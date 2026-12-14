package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldBinding;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.entity.JiraFieldValue;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.mapper.JiraFieldBindingMapper;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraFieldOptionMapper;
import com.aip.platform.jira.mapper.JiraFieldValueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.util.JiraFieldValues;
import com.aip.platform.jira.vo.JiraFieldValueVO;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * JIRA 自定义字段业务实现
 *
 * <p>字段定义为全局实体；通过 {@code jira_field_binding} 绑定到「项目 + Issue 类型」上下文；
 * 值按行式 EAV 存 {@code jira_field_value}（design D7）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraFieldServiceImpl extends ServiceImpl<JiraFieldMapper, JiraField> implements IJiraFieldService {

    /** 字段键：小写字母开头，字母/数字/下划线，长度 2-50 */
    private static final Pattern FIELD_KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,49}$");

    private static final Set<String> FIELD_TYPES = Set.of(
            JiraConstants.FIELD_TEXT, JiraConstants.FIELD_NUMBER, JiraConstants.FIELD_DATE,
            JiraConstants.FIELD_SELECT, JiraConstants.FIELD_MULTI_SELECT, JiraConstants.FIELD_USER);

    private final JiraFieldOptionMapper optionMapper;
    private final JiraFieldBindingMapper bindingMapper;
    private final JiraFieldValueMapper valueMapper;
    private final JiraIssueTypeMapper typeMapper;
    private final IJiraProjectService projectService;
    private final ISysUserService userService;

    // ==================== 字段定义 ====================

    @Override
    public List<JiraField> selectFields(Long projectId) {
        List<JiraField> fields = list(new LambdaQueryWrapper<JiraField>()
                .orderByAsc(JiraField::getFieldId));
        if (fields.isEmpty()) {
            return fields;
        }
        List<Long> fieldIds = fields.stream().map(JiraField::getFieldId).collect(Collectors.toList());
        Map<Long, List<JiraFieldOption>> optionMap = optionMapper.selectList(
                        new LambdaQueryWrapper<JiraFieldOption>()
                                .in(JiraFieldOption::getFieldId, fieldIds)
                                .orderByAsc(JiraFieldOption::getSort))
                .stream().collect(Collectors.groupingBy(JiraFieldOption::getFieldId));
        LambdaQueryWrapper<JiraFieldBinding> bq = new LambdaQueryWrapper<JiraFieldBinding>()
                .in(JiraFieldBinding::getFieldId, fieldIds)
                .orderByAsc(JiraFieldBinding::getBindingId);
        if (projectId != null) {
            bq.eq(JiraFieldBinding::getProjectId, projectId);
        }
        Map<Long, List<JiraFieldBinding>> bindingMap = bindingMapper.selectList(bq).stream()
                .collect(Collectors.groupingBy(JiraFieldBinding::getFieldId));
        for (JiraField field : fields) {
            field.setOptions(optionMap.get(field.getFieldId()));
            field.setBindings(bindingMap.get(field.getFieldId()));
        }
        return fields;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraField insertField(JiraField field) {
        if (field == null) {
            throw new BusinessException("字段不能为空");
        }
        field.setFieldKey(normalizeFieldKey(field.getFieldKey()));
        if (StrUtil.isBlank(field.getName())) {
            throw new BusinessException("字段名称不能为空");
        }
        String type = field.getFieldType() == null ? "" : field.getFieldType().trim().toUpperCase(Locale.ROOT);
        if (!FIELD_TYPES.contains(type)) {
            throw new BusinessException("不支持的字段类型：" + field.getFieldType());
        }
        field.setFieldType(type);
        if (field.getEnabled() == null) {
            field.setEnabled(1);
        }
        if (baseMapper.countByKey(field.getFieldKey(), null) > 0) {
            throw new BusinessException("字段键已存在");
        }
        // uk_field_key 与逻辑删除共存：键命中已删除行时复活该行，避免撞唯一键
        JiraField deletedRow = baseMapper.selectAnyByKey(field.getFieldKey());
        if (deletedRow != null) {
            baseMapper.resurrect(deletedRow.getFieldId(), field.getName().trim(), type,
                    field.getDescription(), field.getEnabled());
            field.setFieldId(deletedRow.getFieldId());
        } else {
            save(field);
        }
        // 选项按提交顺序保存（design D7 / spec：选项按提交顺序保存）
        insertOptions(field.getFieldId(), field.getOptions());
        // 初始绑定（可空）
        if (CollUtil.isNotEmpty(field.getBindings())) {
            for (JiraFieldBinding binding : field.getBindings()) {
                binding.setFieldId(field.getFieldId());
                insertOrResurrectBinding(field, binding);
            }
        }
        return field;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateField(JiraField field) {
        if (field == null || field.getFieldId() == null) {
            throw new BusinessException("字段 ID 不能为空");
        }
        JiraField db = requireField(field.getFieldId());
        // 键与类型不可变（spec：字段键创建后不可修改、类型不可变）
        if (StrUtil.isNotBlank(field.getFieldKey()) && !db.getFieldKey().equals(field.getFieldKey().trim())) {
            throw new BusinessException("字段键不可修改");
        }
        if (StrUtil.isNotBlank(field.getFieldType())
                && !db.getFieldType().equals(field.getFieldType().trim().toUpperCase(Locale.ROOT))) {
            throw new BusinessException("字段类型不可修改");
        }
        if (StrUtil.isNotBlank(field.getName())) {
            if (field.getName().trim().isEmpty()) {
                throw new BusinessException("字段名称不能为空");
            }
        }
        JiraField patch = new JiraField();
        patch.setFieldId(field.getFieldId());
        patch.setName(StrUtil.isBlank(field.getName()) ? null : field.getName().trim());
        patch.setDescription(field.getDescription());
        patch.setEnabled(field.getEnabled());
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteFields(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的字段");
        }
        int n = 0;
        for (Long id : ids) {
            requireField(id);
            // 级联逻辑删除：选项、绑定、全部值（spec：删除字段级联删除其全部值与绑定关系）
            optionMapper.delete(new LambdaQueryWrapper<JiraFieldOption>()
                    .eq(JiraFieldOption::getFieldId, id));
            bindingMapper.delete(new LambdaQueryWrapper<JiraFieldBinding>()
                    .eq(JiraFieldBinding::getFieldId, id));
            valueMapper.delete(new LambdaQueryWrapper<JiraFieldValue>()
                    .eq(JiraFieldValue::getFieldId, id));
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 选项管理 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraFieldOption insertOption(JiraFieldOption option) {
        if (option == null || option.getFieldId() == null) {
            throw new BusinessException("字段 ID 不能为空");
        }
        JiraField field = requireField(option.getFieldId());
        if (!JiraConstants.FIELD_SELECT.equals(field.getFieldType())
                && !JiraConstants.FIELD_MULTI_SELECT.equals(field.getFieldType())) {
            throw new BusinessException("仅单选/多选字段支持选项");
        }
        String value = option.getValue() == null ? "" : option.getValue().trim();
        if (value.isEmpty()) {
            throw new BusinessException("选项值不能为空");
        }
        assertOptionValueUnique(field.getFieldId(), option.getProjectId(), value, null);
        Integer maxSort = optionMapper.selectList(new LambdaQueryWrapper<JiraFieldOption>()
                        .eq(JiraFieldOption::getFieldId, field.getFieldId())
                        .eq(option.getProjectId() == null, JiraFieldOption::getProjectId, null)
                        .orderByDesc(JiraFieldOption::getSort).last("LIMIT 1"))
                .stream().findFirst().map(JiraFieldOption::getSort).orElse(null);
        option.setValue(value);
        option.setSort(maxSort == null ? 0 : maxSort + 1);
        optionMapper.insert(option);
        return option;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateOption(JiraFieldOption option) {
        if (option == null || option.getOptionId() == null) {
            throw new BusinessException("选项 ID 不能为空");
        }
        JiraFieldOption db = optionMapper.selectById(option.getOptionId());
        if (db == null) {
            throw new BusinessException("选项不存在");
        }
        JiraFieldOption patch = new JiraFieldOption();
        patch.setOptionId(option.getOptionId());
        if (option.getValue() != null) {
            String value = option.getValue().trim();
            if (value.isEmpty()) {
                throw new BusinessException("选项值不能为空");
            }
            if (!value.equals(db.getValue())) {
                assertOptionValueUnique(db.getFieldId(), db.getProjectId(), value, option.getOptionId());
            }
            patch.setValue(value);
        }
        if (option.getSort() != null) {
            patch.setSort(option.getSort());
        }
        return optionMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteOption(Long optionId) {
        if (optionId == null) {
            throw new BusinessException("选项 ID 不能为空");
        }
        JiraFieldOption db = optionMapper.selectById(optionId);
        if (db == null) {
            throw new BusinessException("选项不存在");
        }
        // 被引用保护：提示受影响 Issue 数量，不得静默置空（spec：选项管理）
        int refs = baseMapper.countValuesByOption(optionId);
        if (refs > 0) {
            throw new BusinessException("选项已被 " + refs + " 个 Issue 使用，请先解除引用后再删除");
        }
        return optionMapper.deleteById(optionId);
    }

    // ==================== 类型绑定 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int saveBindings(Long fieldId, Long projectId, List<JiraFieldBinding> bindings) {
        JiraField field = requireField(fieldId);
        if (projectId == null) {
            throw new BusinessException("项目 ID 不能为空");
        }
        projectService.requireProject(projectId);
        // 已有行（含逻辑删除行）：uk_binding 与逻辑删除共存，替换语义 = 复活更新 + 逻辑删除多余行
        List<JiraFieldBinding> existingRows = bindingMapper.selectAnyList(fieldId, projectId);
        Map<Long, JiraFieldBinding> existingByType = existingRows.stream()
                .collect(Collectors.toMap(JiraFieldBinding::getIssueTypeId, b -> b, (a, b) -> a));

        Set<Long> keepTypeIds = new HashSet<>();
        int n = 0;
        if (CollUtil.isNotEmpty(bindings)) {
            for (JiraFieldBinding binding : bindings) {
                if (binding.getIssueTypeId() == null) {
                    throw new BusinessException("绑定必须指定 Issue 类型");
                }
                if (!keepTypeIds.add(binding.getIssueTypeId())) {
                    throw new BusinessException("同一 Issue 类型不能重复绑定");
                }
                binding.setBindingId(null);
                binding.setFieldId(fieldId);
                binding.setProjectId(projectId);
                insertOrResurrectBinding(field, binding);
                n++;
            }
        }
        // 不在新绑定集内的存活行 → 逻辑删除
        for (JiraFieldBinding row : existingRows) {
            if (row.getDelFlag() != null && row.getDelFlag() == 0
                    && !keepTypeIds.contains(row.getIssueTypeId())) {
                bindingMapper.deleteById(row.getBindingId());
            }
        }
        return n;
    }

    // ==================== Issue 表单与值 ====================

    @Override
    public List<JiraFieldValueVO> formFields(Long projectId, Long issueTypeId) {
        if (projectId == null || issueTypeId == null) {
            throw new BusinessException("项目与 Issue 类型不能为空");
        }
        projectService.assertProjectVisible(projectId);
        // 绑定关系 → 启用字段（停用字段不出现在表单）
        List<JiraFieldBinding> bindings = bindingMapper.selectList(
                new LambdaQueryWrapper<JiraFieldBinding>()
                        .eq(JiraFieldBinding::getProjectId, projectId)
                        .eq(JiraFieldBinding::getIssueTypeId, issueTypeId)
                        .orderByAsc(JiraFieldBinding::getBindingId));
        if (bindings.isEmpty()) {
            return List.of();
        }
        List<Long> fieldIds = bindings.stream().map(JiraFieldBinding::getFieldId).collect(Collectors.toList());
        Map<Long, JiraField> fieldMap = list(new LambdaQueryWrapper<JiraField>().in(JiraField::getFieldId, fieldIds))
                .stream().collect(Collectors.toMap(JiraField::getFieldId, f -> f));
        Map<Long, List<JiraFieldOption>> optionMap = loadProjectOptions(fieldIds, projectId);
        List<JiraFieldValueVO> result = new ArrayList<>();
        for (JiraFieldBinding binding : bindings) {
            JiraField field = fieldMap.get(binding.getFieldId());
            if (field == null || field.getEnabled() == null || field.getEnabled() != 1) {
                continue;
            }
            JiraFieldValueVO vo = toFormVO(field, binding);
            vo.setOptions(optionMap.get(field.getFieldId()));
            result.add(vo);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveIssueValues(Long issueId, Long projectId, Long issueTypeId, List<JiraFieldValueVO> values) {
        if (issueId == null || projectId == null || issueTypeId == null) {
            throw new BusinessException("保存字段值参数不完整");
        }
        // 表单上下文：该项目该类型绑定的启用字段（未绑定/停用字段不参与保存与校验）
        List<JiraFieldBinding> bindings = bindingMapper.selectList(
                new LambdaQueryWrapper<JiraFieldBinding>()
                        .eq(JiraFieldBinding::getProjectId, projectId)
                        .eq(JiraFieldBinding::getIssueTypeId, issueTypeId));
        Map<Long, JiraField> fieldMap = bindings.isEmpty() ? Map.of()
                : list(new LambdaQueryWrapper<JiraField>()
                        .in(JiraField::getFieldId,
                                bindings.stream().map(JiraFieldBinding::getFieldId).collect(Collectors.toList())))
                        .stream().collect(Collectors.toMap(JiraField::getFieldId, f -> f));

        Map<Long, String> provided = new LinkedHashMap<>();
        if (CollUtil.isNotEmpty(values)) {
            for (JiraFieldValueVO item : values) {
                if (item != null && item.getFieldId() != null) {
                    provided.put(item.getFieldId(), item.getValue());
                }
            }
        }
        Map<Long, List<JiraFieldOption>> optionMap = loadAllOptions(
                bindings.stream().map(JiraFieldBinding::getFieldId).collect(Collectors.toList()));
        Map<Long, JiraFieldValue> existing = valueMapper.selectByIssue(issueId).stream()
                .filter(v -> fieldMap.containsKey(v.getFieldId()))
                .collect(Collectors.toMap(JiraFieldValue::getFieldId, v -> v));

        for (JiraFieldBinding binding : bindings) {
            JiraField field = fieldMap.get(binding.getFieldId());
            if (field == null || field.getEnabled() == null || field.getEnabled() != 1) {
                // 停用/删除字段：不校验、不写入（历史值保留在详情）
                continue;
            }
            String existingRaw = existing.containsKey(field.getFieldId())
                    ? JiraFieldValues.rawOf(existing.get(field.getFieldId()), field.getFieldType())
                    : null;
            // 必填校验、默认值应用、类型归一化（人员存在性单独校验）
            String normalized = JiraFieldValues.resolveSaving(field, binding.getRequired(),
                    binding.getDefaultValue(), provided.containsKey(field.getFieldId()),
                    provided.get(field.getFieldId()), existingRaw, optionMap.get(field.getFieldId()));
            if (normalized != null && JiraConstants.FIELD_USER.equals(field.getFieldType())) {
                User user = userService.selectUserById(Long.valueOf(normalized));
                if (user == null) {
                    throw new BusinessException(field.getName() + "的用户不存在");
                }
            }
            upsertValue(field, issueId, normalized);
        }
    }

    @Override
    public List<JiraFieldValueVO> resolveIssueValues(Long issueId) {
        if (issueId == null) {
            return List.of();
        }
        List<JiraFieldValue> values = valueMapper.selectByIssue(issueId);
        if (values.isEmpty()) {
            return List.of();
        }
        Map<Long, JiraField> fieldMap = list(new LambdaQueryWrapper<JiraField>()
                .in(JiraField::getFieldId, values.stream().map(JiraFieldValue::getFieldId)
                        .collect(Collectors.toList())))
                .stream().collect(Collectors.toMap(JiraField::getFieldId, f -> f));
        Map<Long, List<JiraFieldOption>> optionMap = loadAllOptions(new ArrayList<>(fieldMap.keySet()));
        Map<Long, String> optionValues = new LinkedHashMap<>();
        optionMap.values().stream().flatMap(List::stream)
                .forEach(o -> optionValues.put(o.getOptionId(), o.getValue()));
        Set<Long> userIds = new HashSet<>();
        for (JiraFieldValue v : values) {
            JiraField field = fieldMap.get(v.getFieldId());
            if (field != null && JiraConstants.FIELD_USER.equals(field.getFieldType()) && v.getValUserId() != null) {
                userIds.add(v.getValUserId());
            }
        }
        Map<Long, String> userNames = new LinkedHashMap<>();
        for (Long uid : userIds) {
            User user = userService.selectUserById(uid);
            userNames.put(uid, user == null ? String.valueOf(uid)
                    : StrUtil.blankToDefault(user.getNickname(), user.getUsername()));
        }
        List<JiraFieldValueVO> result = new ArrayList<>();
        for (JiraFieldValue v : values) {
            JiraField field = fieldMap.get(v.getFieldId());
            if (field == null) {
                // 字段已删除：值行在级联删除时已清理，理论不会出现；跳过防御
                continue;
            }
            JiraFieldValueVO vo = new JiraFieldValueVO();
            vo.setFieldId(field.getFieldId());
            vo.setFieldKey(field.getFieldKey());
            vo.setName(field.getName());
            vo.setFieldType(field.getFieldType());
            String raw = JiraFieldValues.rawOf(v, field.getFieldType());
            if (JiraFieldValues.isEmpty(raw)) {
                continue;
            }
            vo.setValue(raw);
            vo.setDisplay(JiraFieldValues.display(field.getFieldType(), raw, optionValues, userNames));
            result.add(vo);
        }
        return result;
    }

    // ==================== 私有辅助 ====================

    private JiraField requireField(Long fieldId) {
        if (fieldId == null) {
            throw new BusinessException("字段 ID 不能为空");
        }
        JiraField field = baseMapper.selectById(fieldId);
        if (field == null) {
            throw new BusinessException("字段不存在");
        }
        return field;
    }

    private static String normalizeFieldKey(String raw) {
        String key = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            throw new BusinessException("字段键不能为空");
        }
        if (!FIELD_KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException("字段键仅支持小写字母、数字与下划线，长度 2-50，字母开头");
        }
        return key;
    }

    /** 新建字段时按提交顺序写入选项 */
    private void insertOptions(Long fieldId, List<JiraFieldOption> options) {
        if (CollUtil.isEmpty(options)) {
            return;
        }
        Set<String> seen = new HashSet<>();
        int sort = 0;
        for (JiraFieldOption option : options) {
            String value = option.getValue() == null ? "" : option.getValue().trim();
            if (value.isEmpty()) {
                throw new BusinessException("选项值不能为空");
            }
            if (!seen.add(value)) {
                throw new BusinessException("选项值重复：" + value);
            }
            option.setOptionId(null);
            option.setFieldId(fieldId);
            option.setValue(value);
            option.setSort(sort++);
            optionMapper.insert(option);
        }
    }

    /** 校验同字段同项目范围内选项值唯一（排除自身） */
    private void assertOptionValueUnique(Long fieldId, Long projectId, String value, Long excludeOptionId) {
        Long cnt = optionMapper.selectCount(new LambdaQueryWrapper<JiraFieldOption>()
                .eq(JiraFieldOption::getFieldId, fieldId)
                .eq(JiraFieldOption::getValue, value)
                .eq(projectId == null, JiraFieldOption::getProjectId, null)
                .eq(projectId != null, JiraFieldOption::getProjectId, projectId)
                .ne(excludeOptionId != null, JiraFieldOption::getOptionId, excludeOptionId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("选项值已存在：" + value);
        }
    }

    /** 绑定合法性：类型属于项目；默认值满足字段类型校验 */
    private void validateBinding(JiraField field, JiraFieldBinding binding) {
        if (binding.getIssueTypeId() == null) {
            throw new BusinessException("绑定必须指定 Issue 类型");
        }
        JiraIssueType type = typeMapper.selectById(binding.getIssueTypeId());
        if (type == null || !binding.getProjectId().equals(type.getProjectId())) {
            throw new BusinessException("Issue 类型不存在或不属于该项目");
        }
        if (binding.getRequired() == null) {
            binding.setRequired(0);
        }
        if (binding.getRequired() != 0 && binding.getRequired() != 1) {
            throw new BusinessException("必填标记仅支持 0/1");
        }
        if (JiraFieldValues.isEmpty(binding.getDefaultValue())) {
            binding.setDefaultValue(null);
        } else {
            // 默认值同样按类型校验（含选项范围）
            binding.setDefaultValue(JiraFieldValues.normalize(field, binding.getDefaultValue(),
                    optionMapper.selectList(new LambdaQueryWrapper<JiraFieldOption>()
                            .eq(JiraFieldOption::getFieldId, field.getFieldId()))));
        }
    }

    /**
     * 插入绑定或复活已有（含逻辑删除）绑定行。
     * uk_binding(field_id, project_id, issue_type_id) 与逻辑删除共存：
     * 直接 insert 会撞唯一键，因此命中已有行时覆盖更新并复活。
     */
    private void insertOrResurrectBinding(JiraField field, JiraFieldBinding binding) {
        validateBinding(field, binding);
        JiraFieldBinding existing = bindingMapper.selectAny(binding.getFieldId(),
                binding.getProjectId(), binding.getIssueTypeId());
        if (existing != null) {
            binding.setBindingId(existing.getBindingId());
            bindingMapper.resurrect(binding);
        } else {
            bindingMapper.insert(binding);
        }
    }

    /** 字段在项目上下文的选项（全局 NULL + 项目专属，按 sort） */
    private Map<Long, List<JiraFieldOption>> loadProjectOptions(List<Long> fieldIds, Long projectId) {
        if (CollUtil.isEmpty(fieldIds)) {
            return Map.of();
        }
        return optionMapper.selectList(new LambdaQueryWrapper<JiraFieldOption>()
                        .in(JiraFieldOption::getFieldId, fieldIds)
                        .and(w -> w.isNull(JiraFieldOption::getProjectId)
                                .or().eq(JiraFieldOption::getProjectId, projectId))
                        .orderByAsc(JiraFieldOption::getSort))
                .stream().collect(Collectors.groupingBy(JiraFieldOption::getFieldId));
    }

    /** 字段全部选项（保存校验用，不做项目过滤） */
    private Map<Long, List<JiraFieldOption>> loadAllOptions(List<Long> fieldIds) {
        if (CollUtil.isEmpty(fieldIds)) {
            return Map.of();
        }
        return optionMapper.selectList(new LambdaQueryWrapper<JiraFieldOption>()
                        .in(JiraFieldOption::getFieldId, fieldIds)
                        .orderByAsc(JiraFieldOption::getSort))
                .stream().collect(Collectors.groupingBy(JiraFieldOption::getFieldId));
    }

    private JiraFieldValueVO toFormVO(JiraField field, JiraFieldBinding binding) {
        JiraFieldValueVO vo = new JiraFieldValueVO();
        vo.setFieldId(field.getFieldId());
        vo.setFieldKey(field.getFieldKey());
        vo.setName(field.getName());
        vo.setFieldType(field.getFieldType());
        vo.setRequired(binding.getRequired() != null && binding.getRequired() == 1);
        vo.setDefaultValue(binding.getDefaultValue());
        return vo;
    }

    /** 值行 upsert：已有行（含逻辑删除行）覆盖更新并复活，否则插入 */
    private void upsertValue(JiraField field, Long issueId, String normalized) {
        JiraFieldValue entity = JiraFieldValues.toEntity(issueId, field, normalized);
        JiraFieldValue existing = valueMapper.selectAny(issueId, field.getFieldId());
        if (existing != null) {
            entity.setValueId(existing.getValueId());
            valueMapper.upsert(entity);
        } else {
            valueMapper.insert(entity);
        }
    }
}
