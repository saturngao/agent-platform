package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraIssue;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 数据访问
 */
public interface JiraIssueMapper extends BaseMapper<JiraIssue> {

    /** 数据权限：非超管只能看「被指派给自己的」或「自己是项目成员的」项目内的 Issue */
    String DATA_PERMISSION = "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
            + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
            + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>";

    /** 查询列：联查项目/类型/状态/Epic/组件/报告人取展示名 */
    String SELECT_LIST = "SELECT j.*, p.name AS project_name, t.name AS type_name, "
            + "s.name AS status_name, s.category AS status_category, e.name AS epic_name, "
            + "c.name AS component_name, ur.nickname AS reporter_name ";

    /** 联查与基础过滤 */
    String FROM_WHERE = "FROM jira_issue j "
            + "LEFT JOIN jira_project p ON j.project_id = p.project_id "
            + "LEFT JOIN jira_issue_type t ON j.issue_type_id = t.type_id "
            + "LEFT JOIN jira_status s ON j.status_id = s.status_id "
            + "LEFT JOIN jira_epic e ON j.epic_id = e.epic_id "
            + "LEFT JOIN jira_component c ON j.component_id = c.component_id "
            + "LEFT JOIN sys_user ur ON j.reporter_id = ur.user_id "
            + "WHERE j.del_flag = 0 ";

    /** 完整查询列（SELECT + FROM/WHERE 基础段） */
    String ISSUE_COLUMNS = SELECT_LIST + FROM_WHERE;

    /** 动态条件 + 数据权限 */
    String ISSUE_CONDITIONS =
            "<if test=\"q.issueId != null\"> AND j.issue_id = #{q.issueId}</if>"
                    + "<if test=\"q.projectId != null\"> AND j.project_id = #{q.projectId}</if>"
                    + "<if test=\"q.issueTypeId != null\"> AND j.issue_type_id = #{q.issueTypeId}</if>"
                    + "<if test=\"q.statusId != null\"> AND j.status_id = #{q.statusId}</if>"
                    + "<if test=\"q.assigneeId != null\"> AND j.assignee_id = #{q.assigneeId}</if>"
                    + "<if test=\"q.priority != null and q.priority != ''\"> AND j.priority = #{q.priority}</if>"
                    + "<if test=\"q.sprintId != null\"> AND j.sprint_id = #{q.sprintId}</if>"
                    + "<if test=\"q.epicId != null\"> AND j.epic_id = #{q.epicId}</if>"
                    + "<if test=\"q.parentId != null\"> AND j.parent_id = #{q.parentId}</if>"
                    + "<if test=\"q.componentId != null\"> AND j.component_id = #{q.componentId}</if>"
                    + "<if test=\"q.issueNo != null and q.issueNo != ''\"> AND j.issue_no = #{q.issueNo}</if>"
                    + "<if test=\"q.title != null and q.title != ''\"> AND j.title LIKE concat('%', #{q.title}, '%')</if>"
                    + "<if test=\"q.inBacklog != null and q.inBacklog\"> AND j.sprint_id IS NULL</if>"
                    // 创建时间区间（beginTime/endTime 为 yyyy-MM-dd）
                    + "<if test=\"q.beginTime != null and q.beginTime != ''\">"
                    + " AND j.create_time &gt;= #{q.beginTime}</if>"
                    + "<if test=\"q.endTime != null and q.endTime != ''\">"
                    + " AND j.create_time &lt;= concat(#{q.endTime}, ' 23:59:59')</if>"
                    // 数据权限
                    + DATA_PERMISSION
                    + " ORDER BY j.issue_id DESC";

    /**
     * 分页查询 Issue
     */
    @Select("<script>" + ISSUE_COLUMNS + ISSUE_CONDITIONS + "</script>")
    IPage<JiraIssue> selectIssuePage(IPage<JiraIssue> page, @Param("q") JiraIssue q,
                                     @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * 不分页查询 Issue（导出/详情）
     */
    @Select("<script>" + ISSUE_COLUMNS + ISSUE_CONDITIONS + "</script>")
    List<JiraIssue> selectIssueList(@Param("q") JiraIssue q,
                                    @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * Backlog 尾部排序键（追加新 Issue 用）
     */
    @Select("SELECT COALESCE(MAX(backlog_rank), 0) FROM jira_issue "
            + "WHERE project_id = #{projectId} AND del_flag = 0 AND sprint_id IS NULL")
    Double selectMaxBacklogRank(@Param("projectId") Long projectId);

    /**
     * 级联逻辑删除子任务
     */
    @Update("UPDATE jira_issue SET del_flag = 2 WHERE parent_id = #{issueId} AND del_flag = 0")
    int deleteChildren(@Param("issueId") Long issueId);

    /**
     * 按状态类别统计（数据权限 + 可选项目过滤）
     */
    @Select("<script>SELECT s.category AS category, COUNT(1) AS cnt FROM jira_issue j "
            + "JOIN jira_status s ON j.status_id = s.status_id WHERE j.del_flag = 0 "
            + "<if test=\"projectId != null\"> AND j.project_id = #{projectId}</if>"
            + "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
            + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
            + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>"
            + " GROUP BY s.category</script>")
    List<Map<String, Object>> selectCategoryStat(@Param("projectId") Long projectId,
                                                 @Param("isAdmin") boolean isAdmin,
                                                 @Param("userId") Long userId);

    /**
     * 按 Issue 编号反查 ID（通知跳转解析用，编号全局唯一）
     */
    @Select("SELECT issue_id FROM jira_issue WHERE issue_no = #{issueNo} AND del_flag = 0 LIMIT 1")
    Long selectIssueIdByNo(@Param("issueNo") String issueNo);

    // ==================== 版本与时间线（任务组 8） ====================

    /** Issue 与版本的逗号列边界匹配片段（H2/MySQL 双兼容，无 FIND_IN_SET） */
    String FIX_VERSION_MATCH = "CONCAT(',', j.fix_version_ids, ',') LIKE CONCAT('%,', #{versionId}, ',%')";

    /**
     * 修复版本为指定版本的 Issue（联查类型/状态展示名；详情聚合与发布说明草稿生成用）
     */
    @Select("<script>" + ISSUE_COLUMNS
            + " AND " + FIX_VERSION_MATCH
            + " ORDER BY COALESCE(t.name, ''), j.issue_id ASC</script>")
    List<JiraIssue> selectIssuesByFixVersion(@Param("versionId") Long versionId);

    /**
     * 修复版本为指定版本且未完成（状态类别 != DONE）的 Issue 编号（发布校验用）
     */
    @Select("SELECT j.issue_no FROM jira_issue j "
            + "JOIN jira_status s ON j.status_id = s.status_id "
            + "WHERE j.del_flag = 0 AND s.category <> 'DONE' AND " + FIX_VERSION_MATCH
            + " ORDER BY j.issue_id ASC")
    List<String> selectUnfinishedFixIssueNos(@Param("versionId") Long versionId);

    /**
     * 路线图时间线 Issue：项目内有计划开始/截止日期的 Issue（无日期不出现，spec releases-roadmap），
     * 可选经办人过滤（泳道），三参数数据权限
     */
    @Select("<script>" + ISSUE_COLUMNS
            + " AND j.project_id = #{projectId}"
            + " AND (j.start_date IS NOT NULL OR j.due_date IS NOT NULL)"
            + "<if test=\"assigneeId != null\"> AND j.assignee_id = #{assigneeId}</if>"
            + DATA_PERMISSION
            + " ORDER BY COALESCE(j.start_date, j.due_date) ASC, j.issue_id ASC</script>")
    List<JiraIssue> selectRoadmapIssues(@Param("projectId") Long projectId,
                                         @Param("assigneeId") Long assigneeId,
                                         @Param("isAdmin") boolean isAdmin,
                                         @Param("userId") Long userId);

    // ==================== 敏捷规划（任务组 6） ====================

    /**
     * Backlog 视图：项目内未进 Sprint 的 Issue，按 backlog_rank 升序（null 排尾）+ 三参数数据权限
     */
    @Select("<script>" + ISSUE_COLUMNS
            + " AND j.project_id = #{projectId} AND j.sprint_id IS NULL "
            + DATA_PERMISSION
            + " ORDER BY COALESCE(j.backlog_rank, 1.0E18) ASC, j.issue_id ASC</script>")
    List<JiraIssue> selectBacklogByRank(@Param("projectId") Long projectId,
                                        @Param("isAdmin") boolean isAdmin,
                                        @Param("userId") Long userId);

    /**
     * Sprint 内 Issue：按 sprint_rank 升序（null 排尾）
     */
    @Select("<script>" + ISSUE_COLUMNS
            + " AND j.sprint_id = #{sprintId} "
            + DATA_PERMISSION
            + " ORDER BY COALESCE(j.sprint_rank, 1.0E18) ASC, j.issue_id ASC</script>")
    List<JiraIssue> selectSprintIssuesByRank(@Param("sprintId") Long sprintId,
                                             @Param("isAdmin") boolean isAdmin,
                                             @Param("userId") Long userId);

    /**
     * Sprint 尾部排序键（移入 Issue 追加用）
     */
    @Select("SELECT COALESCE(MAX(sprint_rank), 0) FROM jira_issue "
            + "WHERE sprint_id = #{sprintId} AND del_flag = 0")
    Double selectMaxSprintRank(@Param("sprintId") Long sprintId);

    /**
     * Sprint 内未完成（状态类别 != DONE）Issue（关闭 Sprint 时需处理遗留）
     */
    @Select("SELECT j.* FROM jira_issue j "
            + "JOIN jira_status s ON j.status_id = s.status_id "
            + "WHERE j.sprint_id = #{sprintId} AND j.del_flag = 0 AND s.category <> 'DONE' "
            + "ORDER BY COALESCE(j.sprint_rank, 1.0E18) ASC, j.issue_id ASC")
    List<JiraIssue> selectSprintIssuesNotDone(@Param("sprintId") Long sprintId);

    /**
     * Sprint 内全部 Issue（关闭时批量通知接收人计算）
     */
    @Select("SELECT j.* FROM jira_issue j "
            + "WHERE j.sprint_id = #{sprintId} AND j.del_flag = 0")
    List<JiraIssue> selectSprintIssuesAll(@Param("sprintId") Long sprintId);

    /**
     * 看板卡片：按项目 + 可选 Sprint 范围 + 快速筛选（我的/类型/Epic/标签），
     * 联查展示列；列内排序由 Service 按 sprint_rank 分组完成
     */
    String BOARD_CARD_CONDITIONS =
            " AND j.project_id = #{q.projectId}"
                    + "<if test=\"q.sprintId != null\"> AND j.sprint_id = #{q.sprintId}</if>"
                    + "<if test=\"q.assigneeId != null\"> AND j.assignee_id = #{q.assigneeId}</if>"
                    + "<if test=\"q.issueTypeId != null\"> AND j.issue_type_id = #{q.issueTypeId}</if>"
                    + "<if test=\"q.epicId != null\"> AND j.epic_id = #{q.epicId}</if>"
                    + "<if test=\"q.labelId != null\">"
                    + " AND CONCAT(',', j.label_ids, ',') LIKE CONCAT('%,', #{q.labelId}, ',%')</if>"
                    + DATA_PERMISSION;

    @Select("<script>" + ISSUE_COLUMNS + BOARD_CARD_CONDITIONS + "</script>")
    List<JiraIssue> selectBoardCards(@Param("q") com.aip.platform.jira.vo.JiraBoardQuery q,
                                     @Param("isAdmin") boolean isAdmin,
                                     @Param("userId") Long userId);

    /**
     * 看板列内卡片 ID 与排序键（按 sprint_rank 升序；拖拽排序/整段重整用）。
     * Scrum 看板列作用域 = 项目 + 状态 + Issue 所在 Sprint；Kanban 作用域 = 项目 + 状态（不区分 Sprint）。
     */
    @Select("<script>SELECT j.issue_id AS issueId, j.sprint_rank AS sprintRank FROM jira_issue j "
            + "WHERE j.project_id = #{projectId} AND j.status_id = #{statusId} AND j.del_flag = 0 "
            + "<if test=\"bySprint\"> AND j.sprint_id = #{sprintId}</if>"
            + " ORDER BY COALESCE(j.sprint_rank, 1.0E18) ASC, j.issue_id ASC</script>")
    List<JiraIssue> selectColumnCardRanks(@Param("projectId") Long projectId,
                                          @Param("statusId") Long statusId,
                                          @Param("sprintId") Long sprintId,
                                          @Param("bySprint") boolean bySprint);

    /**
     * Epic 面板分组统计：按 epic_id 分组的总数与已完成数（epic_id 为 NULL 归入"无 Epic"）
     */
    @Select("SELECT j.epic_id AS epicId, COUNT(1) AS total, "
            + "SUM(CASE WHEN s.category = 'DONE' THEN 1 ELSE 0 END) AS doneCnt "
            + "FROM jira_issue j "
            + "JOIN jira_status s ON j.status_id = s.status_id "
            + "WHERE j.project_id = #{projectId} AND j.del_flag = 0 "
            + "GROUP BY j.epic_id")
    List<Map<String, Object>> selectEpicStat(@Param("projectId") Long projectId);


    // ==================== JQL 搜索与快速搜索（任务 4.3 / 4.5） ====================

    /**
     * JQL 搜索共用条件：机器生成的白名单条件片段（${jqlSql} 仅来自 JqlTranslator，
     * 值一律为 #{jqlParams[N]} 预编译参数）+ 三参数数据权限。
     */
    String JQL_CONDITIONS = "<if test=\"jqlSql != null and jqlSql != ''\"> AND (${jqlSql})</if>"
            + DATA_PERMISSION;

    /** JQL 搜索查询：ORDER BY 走白名单片段，固定以 issue_id 兜底保证分页稳定 */
    String JQL_PAGE_SQL = "<script>" + ISSUE_COLUMNS + JQL_CONDITIONS
            + "<choose><when test=\"orderBySql != null and orderBySql != ''\">"
            + " ORDER BY ${orderBySql}, j.issue_id DESC</when>"
            + "<otherwise> ORDER BY j.issue_id DESC</otherwise></choose>"
            + "</script>";

    /**
     * JQL 搜索（分页）
     */
    @Select(JQL_PAGE_SQL)
    IPage<JiraIssue> selectJqlPage(IPage<JiraIssue> page,
                                   @Param("jqlSql") String jqlSql,
                                   @Param("jqlParams") List<Object> jqlParams,
                                   @Param("orderBySql") String orderBySql,
                                   @Param("isAdmin") boolean isAdmin,
                                   @Param("userId") Long userId);

    /**
     * JQL 搜索（全量，page<=0 或 size<=0 时）
     */
    @Select(JQL_PAGE_SQL)
    List<JiraIssue> selectJqlList(@Param("jqlSql") String jqlSql,
                                  @Param("jqlParams") List<Object> jqlParams,
                                  @Param("orderBySql") String orderBySql,
                                  @Param("isAdmin") boolean isAdmin,
                                  @Param("userId") Long userId);

    /**
     * 快速搜索匹配条件：编号精确 > 标题模糊 > 标签相关度（全部 #{kw} 参数化）
     */
    String QUICK_MATCH = " AND (j.issue_no = #{kw}"
            + " OR j.title LIKE concat('%', #{kw}, '%')"
            + " OR EXISTS (SELECT 1 FROM jira_label l WHERE l.del_flag = 0"
            + " AND CONCAT(',', j.label_ids, ',') LIKE CONCAT('%,', l.label_id, ',%')"
            + " AND l.name LIKE concat('%', #{kw}, '%')))";

    /**
     * 快速搜索查询：相关度在子查询里计算（含 #{kw} 参数），外层 ORDER BY 无参数，
     * 保证分页 COUNT 优化可安全去除 ORDER BY（参数化 ORDER BY 会使 COUNT SQL 非法）。
     */
    String QUICK_PAGE_SQL = "<script>SELECT t.* FROM (" + SELECT_LIST
            + ", (CASE WHEN j.issue_no = #{kw} THEN 0"
            + " WHEN j.title LIKE concat('%', #{kw}, '%') THEN 1 ELSE 2 END) AS search_rank "
            + FROM_WHERE
            + "<if test=\"kw != null and kw != ''\">" + QUICK_MATCH + "</if>"
            + DATA_PERMISSION
            + ") t "
            + "<choose><when test=\"kw != null and kw != ''\">"
            + " ORDER BY t.search_rank, t.issue_id DESC</when>"
            + "<otherwise> ORDER BY t.issue_id DESC</otherwise></choose>"
            + "</script>";

    /**
     * 快速搜索（分页）
     */
    @Select(QUICK_PAGE_SQL)
    IPage<JiraIssue> selectQuickPage(IPage<JiraIssue> page,
                                     @Param("kw") String kw,
                                     @Param("isAdmin") boolean isAdmin,
                                     @Param("userId") Long userId);

    /**
     * 快速搜索（全量）
     */
    @Select(QUICK_PAGE_SQL)
    List<JiraIssue> selectQuickList(@Param("kw") String kw,
                                    @Param("isAdmin") boolean isAdmin,
                                    @Param("userId") Long userId);

    // ==================== 报表统计（任务组 10） ====================

    /**
     * 按经办人分布（未指派归「未指派」，数据权限 + 可选项目过滤）
     */
    @Select("<script>SELECT COALESCE(NULLIF(j.assignee_name, ''), '未指派') AS name, COUNT(1) AS cnt "
            + "FROM jira_issue j WHERE j.del_flag = 0 "
            + "<if test=\"projectId != null\"> AND j.project_id = #{projectId}</if>"
            + DATA_PERMISSION
            + " GROUP BY COALESCE(NULLIF(j.assignee_name, ''), '未指派') ORDER BY cnt DESC, name ASC</script>")
    List<Map<String, Object>> selectAssigneeStat(@Param("projectId") Long projectId,
                                                 @Param("isAdmin") boolean isAdmin,
                                                 @Param("userId") Long userId);

    /**
     * 按优先级分布（数据权限 + 可选项目过滤）
     */
    @Select("<script>SELECT COALESCE(NULLIF(j.priority, ''), 'MEDIUM') AS priority, COUNT(1) AS cnt "
            + "FROM jira_issue j WHERE j.del_flag = 0 "
            + "<if test=\"projectId != null\"> AND j.project_id = #{projectId}</if>"
            + DATA_PERMISSION
            + " GROUP BY COALESCE(NULLIF(j.priority, ''), 'MEDIUM')</script>")
    List<Map<String, Object>> selectPriorityStat(@Param("projectId") Long projectId,
                                                 @Param("isAdmin") boolean isAdmin,
                                                 @Param("userId") Long userId);

    /**
     * 按 ID 批量取 Issue（联查展示名；燃尽图「已关闭 Sprint 的移出 Issue」回放范围用），三参数数据权限
     */
    @Select("<script>" + ISSUE_COLUMNS + " AND j.issue_id IN "
            + "<foreach collection=\"ids\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>"
            + DATA_PERMISSION
            + " ORDER BY j.issue_id ASC</script>")
    List<JiraIssue> selectIssuesByIds(@Param("ids") List<Long> ids,
                                      @Param("isAdmin") boolean isAdmin,
                                      @Param("userId") Long userId);
}
