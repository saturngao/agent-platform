package com.aip.platform.jira.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.entity.JiraFieldValue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 自定义字段值的纯逻辑工具（类型校验/归一化/实体转换/展示解析，可独立单元测试）
 */
public final class JiraFieldValues {

    /** 严格日期格式（yyyy-MM-dd，拒绝 2026-2-30 等非法日期） */
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    /** 文本值最大长度（与 DDL val_text 一致） */
    private static final int TEXT_MAX = 1000;

    private JiraFieldValues() {
    }

    /**
     * 值是否为空（null 或去空白后为空）
     */
    public static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 单字段保存取值合并与校验：
     * 未提交取现值 → 空值且非显式清除时应用默认值 → 必填拒绝（指明字段名）→ 按类型归一化
     *
     * @param hasProvided 提交中是否包含该字段（区分「未提交」与「提交空值清除」；
     *                    提交空字符串视为显式清除，不再回填默认值）
     * @param existingRaw 当前已保存的原始值（可 null）
     */
    public static String resolveSaving(JiraField field, Integer required, String defaultValue,
                                       boolean hasProvided, String provided, String existingRaw,
                                       List<JiraFieldOption> options) {
        String value = hasProvided ? provided : existingRaw;
        boolean explicitClear = hasProvided && provided != null && provided.trim().isEmpty();
        if (isEmpty(value) && !explicitClear && !isEmpty(defaultValue)) {
            value = defaultValue;
        }
        if (required != null && required == 1 && isEmpty(value)) {
            throw new BusinessException(field.getName() + "不能为空");
        }
        return normalize(field, value, options);
    }

    /**
     * 按字段类型校验并归一化值；不合法抛业务异常（消息含字段名）
     *
     * @param field       字段定义（含 fieldType/name）
     * @param raw         原始值（统一字符串；多选为逗号分隔）
     * @param fieldOptions 字段全部有效选项（SELECT/MULTI_SELECT 校验用，可为 null）
     * @return 归一化后的字符串值（数字保留原样字符串、日期格式化为 ISO、多选去空格保序）
     */
    public static String normalize(JiraField field, String raw, List<JiraFieldOption> fieldOptions) {
        String name = field.getName();
        String type = field.getFieldType();
        if (isEmpty(raw)) {
            return null;
        }
        String value = raw.trim();
        switch (type == null ? "" : type) {
            case JiraConstants.FIELD_TEXT:
                if (value.length() > TEXT_MAX) {
                    throw new BusinessException(name + "长度不能超过 " + TEXT_MAX + " 字");
                }
                return value;
            case JiraConstants.FIELD_NUMBER:
                try {
                    new BigDecimal(value);
                } catch (NumberFormatException e) {
                    throw new BusinessException(name + "必须为数字");
                }
                return value;
            case JiraConstants.FIELD_DATE:
                try {
                    LocalDate.parse(value, DATE_FORMAT);
                } catch (DateTimeParseException e) {
                    throw new BusinessException(name + "必须为合法日期（yyyy-MM-dd）");
                }
                return value;
            case JiraConstants.FIELD_SELECT:
                return matchOption(name, value, fieldOptions);
            case JiraConstants.FIELD_MULTI_SELECT:
                return matchOptions(name, value, fieldOptions);
            case JiraConstants.FIELD_USER:
                long uid = parsePositiveLong(name, value);
                return String.valueOf(uid);
            default:
                throw new BusinessException("不支持的字段类型：" + type);
        }
    }

    /**
     * 归一化值写入实体（按类型写对应列）
     */
    public static JiraFieldValue toEntity(Long issueId, JiraField field, String normalized) {
        JiraFieldValue value = new JiraFieldValue();
        value.setIssueId(issueId);
        value.setFieldId(field.getFieldId());
        if (normalized == null) {
            return value;
        }
        switch (field.getFieldType()) {
            case JiraConstants.FIELD_TEXT:
                value.setValText(normalized);
                break;
            case JiraConstants.FIELD_NUMBER:
                value.setValNum(new BigDecimal(normalized));
                break;
            case JiraConstants.FIELD_DATE:
                value.setValDate(LocalDate.parse(normalized, DATE_FORMAT));
                break;
            case JiraConstants.FIELD_USER:
                value.setValUserId(Long.valueOf(normalized));
                break;
            case JiraConstants.FIELD_SELECT:
            case JiraConstants.FIELD_MULTI_SELECT:
                value.setValOptionIds(normalized);
                break;
            default:
                throw new BusinessException("不支持的字段类型：" + field.getFieldType());
        }
        return value;
    }

    /**
     * 实体值还原为原始字符串（多选为逗号分隔）
     */
    public static String rawOf(JiraFieldValue value, String fieldType) {
        if (value == null) {
            return null;
        }
        switch (fieldType == null ? "" : fieldType) {
            case JiraConstants.FIELD_TEXT:
                return value.getValText();
            case JiraConstants.FIELD_NUMBER:
                return value.getValNum() == null ? null : value.getValNum().stripTrailingZeros().toPlainString();
            case JiraConstants.FIELD_DATE:
                return value.getValDate() == null ? null : value.getValDate().format(DATE_FORMAT);
            case JiraConstants.FIELD_USER:
                return value.getValUserId() == null ? null : String.valueOf(value.getValUserId());
            case JiraConstants.FIELD_SELECT:
            case JiraConstants.FIELD_MULTI_SELECT:
                return value.getValOptionIds();
            default:
                return null;
        }
    }

    /**
     * 解析展示值：选项 → 选项值文本，人员 → 昵称/用户名，其余原样
     */
    public static String display(String fieldType, String raw,
                                 Map<Long, String> optionValues, Map<Long, String> userNames) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        switch (fieldType == null ? "" : fieldType) {
            case JiraConstants.FIELD_SELECT:
            case JiraConstants.FIELD_MULTI_SELECT:
                List<String> parts = new ArrayList<>();
                for (String s : raw.split(",")) {
                    String t = s.trim();
                    if (t.isEmpty()) {
                        continue;
                    }
                    String shown = optionValues == null ? null : optionValues.get(Long.valueOf(t));
                    parts.add(shown == null ? t : shown);
                }
                return String.join(",", parts);
            case JiraConstants.FIELD_USER:
                String un = userNames == null ? null : userNames.get(Long.valueOf(raw));
                return un == null ? raw : un;
            default:
                return raw;
        }
    }

    // ==================== 私有辅助 ====================

    private static String matchOption(String fieldName, String raw, List<JiraFieldOption> options) {
        long id = parsePositiveLong(fieldName, raw);
        if (options != null && options.stream().noneMatch(o -> o.getOptionId() == id)) {
            throw new BusinessException(fieldName + "的取值不在选项范围内");
        }
        return String.valueOf(id);
    }

    private static String matchOptions(String fieldName, String raw, List<JiraFieldOption> options) {
        Set<Long> seen = new LinkedHashSet<>();
        for (String s : raw.split(",")) {
            String t = s.trim();
            if (t.isEmpty()) {
                continue;
            }
            long id = parsePositiveLong(fieldName, t);
            if (!seen.add(id)) {
                throw new BusinessException(fieldName + "不能包含重复选项");
            }
            if (options != null && options.stream().noneMatch(o -> o.getOptionId() == id)) {
                throw new BusinessException(fieldName + "的取值不在选项范围内");
            }
        }
        if (seen.isEmpty()) {
            return null;
        }
        List<String> ids = new ArrayList<>(seen.size());
        for (Long id : seen) {
            ids.add(String.valueOf(id));
        }
        return String.join(",", ids);
    }

    private static long parsePositiveLong(String fieldName, String raw) {
        long v;
        try {
            v = Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(fieldName + "的取值不合法");
        }
        if (v <= 0) {
            throw new BusinessException(fieldName + "的取值不合法");
        }
        return v;
    }

    /** 供外部空列表常量复用 */
    static List<JiraFieldOption> noOptions() {
        return Collections.emptyList();
    }

    static boolean containsOption(List<JiraFieldOption> options, Long optionId) {
        return options != null && options.stream().anyMatch(o -> Objects.equals(o.getOptionId(), optionId));
    }
}
