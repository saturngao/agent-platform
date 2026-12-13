package com.aip.platform.jira.ai;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraChangeHistory;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.entity.JiraVersion;
import com.aip.platform.jira.entity.JiraComment;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraCommentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.mapper.JiraWorklogMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.vo.JiraAiDuplicateItemVO;
import com.aip.platform.jira.vo.JiraAiDuplicateVO;
import com.aip.platform.jira.vo.JiraAiSuggestResultVO;
import com.aip.platform.jira.vo.JiraAiSuggestVO;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * JIRA AI 辅助服务（任务组 11）
 *
 * <p>全部能力委托平台 {@link LlmClient}（默认聊天模型），调用日志由 LlmClient
 * 写入既有 llm_call_log，业务类型固定 {@link #BIZ_TYPE}；未配置可用模型时
 * 各入口返回友好业务异常（GlobalExceptionHandler → R.fail 业务提示，非 500）。</p>
 *
 * <p>AI 结果安全边界（spec）：建议/查重/摘要仅返回文本供用户参考，
 * 不自动写入任何表单或正文；仅 Sprint 总结按用户显式触发落库到
 * {@code jira_sprint.summary_md}（可重新生成覆盖）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraAiService {

    /** llm_call_log 业务类型标记（spec：JIRA） */
    public static final String BIZ_TYPE = "JIRA";

    /** 评论摘要入口阈值（spec：超过 20 条提供入口） */
    static final int COMMENT_SUMMARY_THRESHOLD = 20;

    /** 疑似重复返回 Top N（spec 默认 5） */
    static final int DUPLICATE_TOP_N = 5;

    /** 候选召回上限（送模型判定的数量） */
    static final int RECALL_LIMIT = 10;

    /** 候选召回最低相似度（低于此不送模型） */
    static final double RECALL_MIN_SCORE = 0.25;

    private static final String FIELD_STATUS = "状态";
    private static final String FIELD_SPRINT = "Sprint";

    /** 优先级中文标签 → 枚举值 */
    private static final Map<String, String> PRIORITY_LABELS = Map.of(
            "最高", "HIGHEST", "高", "HIGH", "中", "MEDIUM", "低", "LOW", "最低", "LOWEST");

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraIssueTypeMapper issueTypeMapper;
    private final JiraCommentMapper commentMapper;
    private final JiraSprintMapper sprintMapper;
    private final JiraVersionMapper versionMapper;
    private final JiraChangeHistoryMapper historyMapper;
    private final JiraWorklogMapper worklogMapper;
    private final IJiraProjectService projectService;

    // ==================== 11.2 类型与优先级建议 ====================

    /**
     * 类型与优先级建议：标题/描述 + 项目类型列表 → 建议类型 + 优先级 + 理由。
     * 结果仅供前端展示，不写库（spec：表单不被自动修改）。
     */
    public JiraAiSuggestResultVO suggestTypeAndPriority(JiraAiSuggestVO vo) {
        if (vo == null || vo.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        if (StrUtil.isBlank(vo.getTitle())) {
            throw new BusinessException("标题不能为空");
        }
        projectService.assertProjectVisible(vo.getProjectId());

        List<JiraIssueType> types = enabledTypes(vo.getProjectId());
        String typeNames = types.isEmpty() ? "（项目暂无类型）" : types.stream()
                .map(JiraIssueType::getName).collect(Collectors.joining("、"));

        String system = "你是 JIRA 项目管理助手，负责为新建 Issue 推荐类型与优先级。"
                + "规则：1) type 必须从候选类型列表中选择（找不到合适的选最接近的一个）；"
                + "2) priority 必须从 最高/高/中/低/最低 中选择，核心流程不可用、资损、安全问题选最高或高；"
                + "3) reason 用一句中文说明判断依据。"
                + "只返回一个 JSON 对象，格式：{\"type\":\"缺陷\",\"priority\":\"高\",\"reason\":\"一句话理由\"}，"
                + "不要输出 JSON 以外的任何内容。";
        String user = "候选类型：" + typeNames + "\n\n标题：" + vo.getTitle().trim()
                + (StrUtil.isBlank(vo.getDescription()) ? "" : "\n描述：" + truncate(vo.getDescription(), 2000));

        JsonNode node = callAndParseJson(system, user, "issue-suggest");
        JiraAiSuggestResultVO result = new JiraAiSuggestResultVO();
        result.setTypeName(StrUtil.trimToEmpty(node.path("type").asText()));
        result.setReason(StrUtil.trimToEmpty(node.path("reason").asText()));
        String priority = StrUtil.trimToEmpty(node.path("priority").asText());
        result.setPriorityLabel(priority);
        result.setPriorityValue(PRIORITY_LABELS.getOrDefault(priority, priority.toUpperCase()));
        // 同名启用类型回填 typeId（前端一键采纳用）
        for (JiraIssueType t : types) {
            if (t.getName() != null && t.getName().equals(result.getTypeName())) {
                result.setTypeId(t.getTypeId());
                break;
            }
        }
        return result;
    }

    // ==================== 11.3 疑似重复检测 ====================

    /**
     * 疑似重复检测：同项目候选召回（纯 Java 相似度）→ 模型判定 → Top N。
     * 不阻塞保存；无候选时直接返回空列表（不调模型）。
     */
    public List<JiraAiDuplicateItemVO> detectDuplicates(JiraAiDuplicateVO vo) {
        if (vo == null || vo.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        if (StrUtil.isBlank(vo.getTitle())) {
            throw new BusinessException("标题不能为空");
        }
        projectService.assertProjectVisible(vo.getProjectId());

        // 候选召回：同项目可见 Issue，标题/描述相似度加权
        JiraIssue q = new JiraIssue();
        q.setProjectId(vo.getProjectId());
        List<JiraIssue> all = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        List<Candidate> candidates = new ArrayList<>();
        for (JiraIssue issue : all) {
            if (vo.getExcludeIssueId() != null && vo.getExcludeIssueId().equals(issue.getIssueId())) {
                continue;
            }
            double score = similarity(vo.getTitle(), vo.getDescription(), issue);
            if (score >= RECALL_MIN_SCORE) {
                candidates.add(new Candidate(issue, score));
            }
        }
        candidates.sort(Comparator.comparingDouble((Candidate c) -> c.score).reversed());
        if (candidates.size() > RECALL_LIMIT) {
            candidates = candidates.subList(0, RECALL_LIMIT);
        }
        if (candidates.isEmpty()) {
            return new ArrayList<>();
        }

        // 模型判定
        StringBuilder list = new StringBuilder();
        for (Candidate c : candidates) {
            list.append("- ").append(c.issue.getIssueNo()).append("｜").append(c.issue.getTitle())
                    .append("｜相似度 ").append(String.format("%.2f", c.score))
                    .append(StrUtil.isBlank(c.issue.getDescription()) ? "" :
                            "｜" + truncate(c.issue.getDescription(), 200))
                    .append("\n");
        }
        String system = "你是 JIRA 项目管理助手，负责判断新建 Issue 是否与既有 Issue 重复。"
                + "对候选列表逐个判断是否疑似重复（描述同一问题/同一需求），"
                + "只返回疑似重复的条目，按重复可能性从高到低排序。"
                + "只返回一个 JSON 对象，格式："
                + "{\"duplicates\":[{\"issueNo\":\"NRM-1\",\"score\":0.92,\"reason\":\"一句话理由\"}]}，"
                + "score 为 0~1 的重复可能性分数，不要输出 JSON 以外的任何内容。";
        String user = "新 Issue：\n标题：" + vo.getTitle().trim()
                + (StrUtil.isBlank(vo.getDescription()) ? "" : "\n描述：" + truncate(vo.getDescription(), 2000))
                + "\n\n候选既有 Issue：\n" + list;

        JsonNode node = callAndParseJson(system, user, "issue-duplicate");
        Map<String, Candidate> byNo = new LinkedHashMap<>();
        for (Candidate c : candidates) {
            byNo.put(c.issue.getIssueNo(), c);
        }
        List<JiraAiDuplicateItemVO> result = new ArrayList<>();
        for (JsonNode item : node.path("duplicates")) {
            String issueNo = StrUtil.trimToEmpty(item.path("issueNo").asText());
            Candidate c = byNo.get(issueNo);
            if (c == null) {
                continue; // 模型幻觉出的编号丢弃
            }
            JiraAiDuplicateItemVO row = new JiraAiDuplicateItemVO();
            row.setIssueId(c.issue.getIssueId());
            row.setIssueNo(c.issue.getIssueNo());
            row.setTitle(c.issue.getTitle());
            double score = item.path("score").asDouble(c.score);
            row.setScore(Math.max(0.0, Math.min(1.0, score)));
            row.setReason(StrUtil.trimToEmpty(item.path("reason").asText()));
            result.add(row);
        }
        result.sort(Comparator.comparingDouble(JiraAiDuplicateItemVO::getScore).reversed());
        return result.size() > DUPLICATE_TOP_N ? new ArrayList<>(result.subList(0, DUPLICATE_TOP_N)) : result;
    }

    // ==================== 11.4 三类总结 ====================

    /**
     * Sprint 总结：聚合本期 Issue（完成/遗留/转迁热点/工时）生成 Markdown，
     * 保存到 {@code jira_sprint.summary_md}，可重新生成（覆盖）。
     * 仅已关闭 Sprint（spec：对已关闭 Sprint 生成总结）。
     */
    @Transactional(rollbackFor = Exception.class)
    public JiraSprint generateSprintSummary(Long sprintId) {
        JiraSprint sprint = requireSprint(sprintId);
        if (!JiraConstants.SPRINT_CLOSED.equals(sprint.getStatus())) {
            throw new BusinessException("仅已关闭的 Sprint 可生成总结");
        }
        projectService.assertProjectVisible(sprint.getProjectId());
        boolean isAdmin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();

        // 本期成员：当前仍在 Sprint 内 + 曾移出（Sprint 留痕）
        List<JiraIssue> inSprint = issueMapper.selectSprintIssuesByRank(sprintId, isAdmin, userId);
        List<JiraChangeHistory> sprintEvents = historyMapper.selectProjectFieldChanges(
                sprint.getProjectId(), FIELD_SPRINT, isAdmin, userId);
        Map<Long, JiraIssue> members = new LinkedHashMap<>();
        for (JiraIssue issue : inSprint) {
            members.put(issue.getIssueId(), issue);
        }
        // 曾在本期后又被移出（Sprint 留痕：oldValue = 本 Sprint 名）的 Issue 一并纳入统计
        for (JiraChangeHistory e : sprintEvents) {
            if (sprint.getName().equals(StrUtil.trimToEmpty(e.getNewValue()))
                    && !members.containsKey(e.getIssueId())) {
                JiraIssue issue = requireVisibleIssue(e.getIssueId());
                if (issue != null) {
                    members.put(issue.getIssueId(), issue);
                }
            } else if (sprint.getName().equals(StrUtil.trimToEmpty(e.getOldValue()))
                    && !sprint.getName().equals(StrUtil.trimToEmpty(e.getNewValue()))) {
                members.putIfAbsent(e.getIssueId(), requireVisibleIssue(e.getIssueId()));
            }
        }

        // 完成情况 / 遗留风险
        List<JiraIssue> done = new ArrayList<>();
        List<JiraIssue> leftover = new ArrayList<>();
        for (JiraIssue issue : members.values()) {
            if (issue == null) {
                continue;
            }
            if (JiraConstants.CATEGORY_DONE.equals(issue.getStatusCategory())) {
                done.add(issue);
            } else {
                leftover.add(issue);
            }
        }

        // 转迁热点（本期成员的状态变更 oldValue → newValue 计数）
        List<JiraChangeHistory> statusEvents = historyMapper.selectProjectFieldChanges(
                sprint.getProjectId(), FIELD_STATUS, isAdmin, userId);
        Map<String, Long> transitions = new LinkedHashMap<>();
        for (JiraChangeHistory e : statusEvents) {
            if (!members.containsKey(e.getIssueId())) {
                continue;
            }
            transitions.merge(StrUtil.blankToDefault(e.getOldValue(), "空") + " → "
                    + StrUtil.blankToDefault(e.getNewValue(), "空"), 1L, Long::sum);
        }

        // 工时（按成员 Issue 汇总登记工时）
        BigDecimal totalHours = BigDecimal.ZERO;
        for (Long issueId : members.keySet()) {
            totalHours = totalHours.add(worklogMapper.sumHoursByIssue(issueId));
        }

        // 提示词
        StringBuilder facts = new StringBuilder();
        facts.append("Sprint：").append(sprint.getName())
                .append(StrUtil.isBlank(sprint.getGoal()) ? "" : "（目标：" + sprint.getGoal() + "）").append("\n");
        if (sprint.getStartDate() != null || sprint.getEndDate() != null) {
            facts.append("周期：").append(StrUtil.blankToDefault(sprint.getStartDate() == null ? null
                    : sprint.getStartDate().toString(), "?")).append(" ~ ")
                    .append(StrUtil.blankToDefault(sprint.getEndDate() == null ? null
                            : sprint.getEndDate().toString(), "?")).append("\n");
        }
        facts.append("本期 Issue 共 ").append(done.size() + leftover.size()).append(" 个：完成 ")
                .append(done.size()).append(" 个，遗留 ").append(leftover.size()).append(" 个。\n");
        facts.append("已完成：").append(issueLines(done)).append("\n");
        facts.append("遗留（关闭时移出/未完成）：").append(issueLines(leftover)).append("\n");
        facts.append("转迁热点：").append(transitions.isEmpty() ? "无" : transitions.entrySet().stream()
                .map(e -> e.getKey() + " × " + e.getValue()).collect(Collectors.joining("，"))).append("\n");
        facts.append("登记工时合计：").append(totalHours.stripTrailingZeros().toPlainString()).append(" h\n");

        String system = "你是敏捷教练，为已关闭的 Sprint 生成回顾总结。"
                + "基于给定事实输出结构化 Markdown 报告，章节固定为："
                + "「# Sprint 回顾：{Sprint名}」「## 完成情况」「## 遗留与风险」「## 转迁热点」「## 工时投入」「## 改进建议」。"
                + "只用给定事实，不要编造数据；改进建议可基于事实做 2~3 条。只返回 Markdown 文本。";
        String user = facts.toString();

        String markdown = callChat(system, user, "sprint-" + sprintId);
        JiraSprint patch = new JiraSprint();
        patch.setSprintId(sprintId);
        patch.setSummaryMd(markdown);
        sprintMapper.updateById(patch);
        return requireSprint(sprintId);
    }

    /**
     * 发布说明润色：以现有草稿与 Issue 汇总为输入生成面向读者的发布说明。
     * 仅返回润色文本（前端替换编辑器内容，用户可继续修改后显式保存），
     * 不落库、不修改 Issue 数据（spec：润色结果仅覆盖草稿文本）。
     */
    public String polishReleaseNotes(Long versionId) {
        if (versionId == null) {
            throw new BusinessException("版本ID不能为空");
        }
        JiraVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("版本不存在或已被删除");
        }
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException("版本已发布，发布说明为只读快照，不可润色");
        }
        projectService.assertProjectVisible(version.getProjectId());

        List<JiraIssue> fixIssues = issueMapper.selectIssuesByFixVersion(versionId);
        StringBuilder facts = new StringBuilder();
        facts.append("版本：").append(version.getName());
        if (version.getReleaseDate() != null) {
            facts.append("（发布日期：").append(version.getReleaseDate()).append("）");
        }
        facts.append("\n当前草稿：\n").append(StrUtil.blankToDefault(version.getNotesMd(), "（空，请基于 Issue 汇总重写）"))
                .append("\n\n修复版本关联的 Issue：\n").append(issueLines(fixIssues));

        String system = "你是产品发布负责人，把发布说明草稿润色为面向读者的正式发布说明。"
                + "要求：保留草稿与 Issue 汇总中的全部事实（编号与标题不得改动/删除），"
                + "按「## 新增」「## 优化」「## 缺陷修复」等面向读者的分类组织语言，"
                + "开头用一两句话概括本版本亮点。只返回 Markdown 文本。";
        return callChat(system, facts.toString(), "version-" + versionId);
    }

    /**
     * 评论摘要：聚合 Issue 全部评论生成分歧点/结论/待办的 Markdown 摘要。
     * 仅评论数超过阈值（默认 20）时提供；即时生成不落库。
     */
    public String summarizeComments(Long issueId) {
        JiraIssue issue = requireVisibleIssue(issueId);
        List<JiraComment> comments = commentMapper.selectByIssue(issueId);
        if (comments.size() <= COMMENT_SUMMARY_THRESHOLD) {
            throw new BusinessException("评论数为 " + comments.size()
                    + "，超过 " + COMMENT_SUMMARY_THRESHOLD + " 条时才提供 AI 摘要");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Issue：").append(issue.getIssueNo()).append(" ").append(issue.getTitle()).append("\n评论（")
                .append(comments.size()).append(" 条，按时间正序）：\n");
        int total = 0;
        for (JiraComment c : comments) {
            String line = "- " + StrUtil.blankToDefault(c.getAuthorName(), c.getCreateBy())
                    + "：" + StrUtil.trimToEmpty(c.getContent()) + "\n";
            if (total + line.length() > 30000) {
                sb.append("（其余评论因长度限制省略）\n");
                break;
            }
            sb.append(line);
            total += line.length();
        }
        String system = "你是 JIRA 项目管理助手，对长讨论评论做摘要。"
                + "输出结构化 Markdown，章节固定为：「## 讨论概要」「## 主要分歧点」"
                + "「## 结论」「## 待办清单」（无则写 暂无）。只基于给定评论，不要编造。只返回 Markdown 文本。";
        return callChat(system, sb.toString(), "issue-" + issueId + "-comments");
    }

    // ==================== 模型调用基座（11.1） ====================

    /**
     * 委托 LlmClient（默认聊天模型，日志走 llm_call_log，业务类型 JIRA）。
     * 未配置可用模型时 LlmClient 抛出友好 BusinessException（含模型中心指引），
     * 这里透传保证各入口返回业务错误而非 500；其余异常统一包装为业务错误。
     */
    private String callChat(String systemPrompt, String userPrompt, String bizId) {
        LlmResponse response;
        try {
            response = llmClient.chat(null, systemPrompt, userPrompt, 0.3, 2000, BIZ_TYPE, bizId);
        } catch (BusinessException e) {
            // LlmClient 的友好提示（如「尚未配置可用的大模型，请先在【模型中心】…」）直接透传
            throw e;
        } catch (Exception e) {
            log.warn("JIRA AI 调用异常 bizId={}: {}", bizId, e.getMessage());
            throw new BusinessException("AI 调用失败：" + e.getMessage());
        }
        if (response == null || !response.isSuccess() || StrUtil.isBlank(response.getContent())) {
            String msg = response == null ? "模型未返回任何结果"
                    : StrUtil.blankToDefault(response.getErrorMsg(), "模型未返回任何结果");
            throw new BusinessException("AI 调用失败：" + msg);
        }
        return response.getContent().trim();
    }

    /** 调用模型并解析 JSON 输出（容错剥离 ``` 代码围栏） */
    private JsonNode callAndParseJson(String systemPrompt, String userPrompt, String bizId) {
        String content = callChat(systemPrompt, userPrompt, bizId);
        String json = stripCodeFence(content);
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node == null || node.isMissingNode() || node.isNull()) {
                throw new BusinessException("AI 返回内容无法解析为 JSON");
            }
            return node;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("AI 返回内容解析失败（非 JSON）：" + truncate(content, 200));
        }
    }

    private static String stripCodeFence(String content) {
        String text = content.trim();
        if (text.startsWith("```")) {
            int firstLine = text.indexOf('\n');
            if (firstLine > 0) {
                text = text.substring(firstLine + 1);
            }
            int fence = text.lastIndexOf("```");
            if (fence >= 0) {
                text = text.substring(0, fence);
            }
        }
        return text.trim();
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private List<JiraIssueType> enabledTypes(Long projectId) {
        return issueTypeMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<JiraIssueType>()
                .eq(JiraIssueType::getProjectId, projectId)
                .eq(JiraIssueType::getEnabled, 1)
                .orderByAsc(JiraIssueType::getTypeId));
    }

    /** 标题 0.7 + 描述 0.3 加权相似度（任一描述为空则仅按标题） */
    private static double similarity(String title, String description, JiraIssue issue) {
        double titleSim = JiraTextSimilarity.similarity(title, issue.getTitle());
        if (StrUtil.isBlank(description) || StrUtil.isBlank(issue.getDescription())) {
            return titleSim;
        }
        return 0.7 * titleSim + 0.3 * JiraTextSimilarity.similarity(description, issue.getDescription());
    }

    private JiraSprint requireSprint(Long sprintId) {
        if (sprintId == null) {
            throw new BusinessException("Sprint ID 不能为空");
        }
        JiraSprint sprint = sprintMapper.selectById(sprintId);
        if (sprint == null) {
            throw new BusinessException("Sprint 不存在或已被删除");
        }
        return sprint;
    }

    /** Issue 可见性（三参数数据权限；不可见视同不存在） */
    private JiraIssue requireVisibleIssue(Long issueId) {
        if (issueId == null) {
            return null;
        }
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Issue 清单（编号 + 标题 + 状态） */
    private static String issueLines(List<JiraIssue> issues) {
        if (CollUtil.isEmpty(issues)) {
            return "无";
        }
        return issues.stream()
                .map(i -> i.getIssueNo() + " " + StrUtil.trimToEmpty(i.getTitle())
                        + "（" + StrUtil.blankToDefault(i.getStatusName(), "-") + "）")
                .collect(Collectors.joining("；"));
    }

    /** 候选召回中间结构 */
    private static final class Candidate {
        final JiraIssue issue;
        final double score;

        Candidate(JiraIssue issue, double score) {
            this.issue = issue;
            this.score = score;
        }
    }
}
