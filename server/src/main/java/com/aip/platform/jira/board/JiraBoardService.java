package com.aip.platform.jira.board;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraBoard;
import com.aip.platform.jira.entity.JiraBoardColumn;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.mapper.JiraBoardColumnMapper;
import com.aip.platform.jira.mapper.JiraBoardMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.util.JiraRanks;
import com.aip.platform.jira.vo.JiraBoardQuery;
import com.aip.platform.jira.vo.JiraEpicStatVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JIRA 看板服务（design D1 board/ 包：看板列 / 泳道 / rank 聚合）
 *
 * <p>看板数据实时聚合（design D2，不落中间表）：卡片查询按列（状态）分组，
 * 列内按 sprint_rank 升序；泳道仅是前端展示分组方式，切换不影响数据；
 * 快速筛选仅过滤当前视图。WIP 上限不阻止放置，仅给出超限标记（spec 看板列配置）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraBoardService {

    private static final Set<String> BOARD_TYPES = Set.of(JiraConstants.BOARD_SCRUM, JiraConstants.BOARD_KANBAN);
    private static final Set<String> SWIMLANES = Set.of(JiraConstants.SWIMLANE_NONE,
            JiraConstants.SWIMLANE_ASSIGNEE, JiraConstants.SWIMLANE_EPIC,
            JiraConstants.SWIMLANE_PRIORITY, JiraConstants.SWIMLANE_TYPE);

    private final JiraBoardMapper boardMapper;
    private final JiraBoardColumnMapper columnMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraSprintMapper sprintMapper;
    private final JiraStatusMapper statusMapper;
    private final JiraEpicMapper epicMapper;
    private final IJiraProjectService projectService;
    private final IJiraIssueService issueService;

    // ==================== 看板定义 ====================

    /**
     * 项目看板列表（含列配置）
     */
    public List<JiraBoard> listBoards(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        List<JiraBoard> boards = boardMapper.selectBoardList(projectId);
        for (JiraBoard board : boards) {
            board.setColumns(columnMapper.selectColumnsByBoardId(board.getBoardId()));
        }
        return boards;
    }

    /**
     * 创建看板：类型/泳道校验；按项目状态自动生成列（列与状态一一映射，列序=状态 sort）
     */
    @Transactional(rollbackFor = Exception.class)
    public JiraBoard createBoard(JiraBoard board) {
        if (board == null || board.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        if (StrUtil.isBlank(board.getName())) {
            throw new BusinessException("看板名称不能为空");
        }
        JiraProject project = projectService.requireProject(board.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法创建看板");
        }
        projectService.assertIssueWritable(board.getProjectId());
        board.setType(normalize(board.getType(), BOARD_TYPES, JiraConstants.BOARD_SCRUM));
        board.setSwimlane(normalize(board.getSwimlane(), SWIMLANES, JiraConstants.SWIMLANE_NONE));
        board.setBoardId(null);
        boardMapper.insert(board);

        // 列与项目状态一一映射（默认列名=状态名，顺序=状态 sort）
        List<JiraStatus> statuses = statusMapper.selectList(new LambdaQueryWrapper<JiraStatus>()
                .eq(JiraStatus::getProjectId, board.getProjectId())
                .orderByAsc(JiraStatus::getSort));
        int sort = 1;
        for (JiraStatus status : statuses) {
            JiraBoardColumn column = new JiraBoardColumn();
            column.setBoardId(board.getBoardId());
            column.setStatusId(status.getStatusId());
            column.setName(status.getName());
            column.setSort(sort++);
            columnMapper.insert(column);
        }
        board.setColumns(columnMapper.selectColumnsByBoardId(board.getBoardId()));
        return board;
    }

    /**
     * 编辑看板（名称/类型/泳道）
     */
    @Transactional(rollbackFor = Exception.class)
    public int updateBoard(JiraBoard board) {
        if (board == null || board.getBoardId() == null) {
            throw new BusinessException("看板ID不能为空");
        }
        JiraBoard db = requireBoard(board.getBoardId());
        projectService.assertIssueWritable(db.getProjectId());
        if (StrUtil.isNotBlank(board.getType()) && !BOARD_TYPES.contains(board.getType())) {
            throw new BusinessException("看板类型无效");
        }
        if (StrUtil.isNotBlank(board.getSwimlane()) && !SWIMLANES.contains(board.getSwimlane())) {
            throw new BusinessException("泳道方式无效");
        }
        board.setProjectId(null);
        return boardMapper.updateById(board);
    }

    /**
     * 删除看板（连带列配置；列配置变更不影响 Issue 本身）
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteBoard(Long boardId) {
        JiraBoard db = requireBoard(boardId);
        projectService.assertIssueWritable(db.getProjectId());
        for (JiraBoardColumn column : columnMapper.selectColumnsByBoardId(boardId)) {
            columnMapper.deleteById(column.getColumnId());
        }
        return boardMapper.deleteById(boardId);
    }

    // ==================== 看板列 ====================

    /**
     * 新增列：状态须属于看板项目且未被映射（一一映射约束）
     */
    @Transactional(rollbackFor = Exception.class)
    public JiraBoardColumn insertColumn(JiraBoardColumn column) {
        if (column == null || column.getBoardId() == null || column.getStatusId() == null) {
            throw new BusinessException("看板与映射状态不能为空");
        }
        JiraBoard board = requireBoard(column.getBoardId());
        projectService.assertIssueWritable(board.getProjectId());
        JiraStatus status = requireStatus(column.getStatusId(), board.getProjectId());
        if (columnMapper.countStatusMapping(column.getBoardId(), column.getStatusId(), null) > 0) {
            throw new BusinessException("该状态已映射到看板列（列与状态一一对应）");
        }
        if (StrUtil.isBlank(column.getName())) {
            column.setName(status.getName());
        }
        if (column.getWipLimit() != null && column.getWipLimit() < 1) {
            throw new BusinessException("WIP 上限必须为正整数");
        }
        if (column.getSort() == null) {
            column.setSort(columnMapper.countByBoardId(column.getBoardId()) + 1);
        }
        column.setColumnId(null);
        columnMapper.insert(column);
        return column;
    }

    /**
     * 编辑列（名称 / WIP 上限 / 排序 / 换映射状态）
     */
    @Transactional(rollbackFor = Exception.class)
    public int updateColumn(JiraBoardColumn column) {
        if (column == null || column.getColumnId() == null) {
            throw new BusinessException("列ID不能为空");
        }
        JiraBoardColumn db = requireColumn(column.getColumnId());
        JiraBoard board = requireBoard(db.getBoardId());
        projectService.assertIssueWritable(board.getProjectId());
        if (column.getWipLimit() != null && column.getWipLimit() < 1) {
            throw new BusinessException("WIP 上限必须为正整数");
        }
        if (column.getStatusId() != null && !column.getStatusId().equals(db.getStatusId())) {
            JiraStatus status = requireStatus(column.getStatusId(), board.getProjectId());
            if (columnMapper.countStatusMapping(db.getBoardId(), column.getStatusId(),
                    db.getColumnId()) > 0) {
                throw new BusinessException("该状态已映射到看板列（列与状态一一对应）");
            }
            if (StrUtil.isBlank(column.getName())) {
                column.setName(status.getName());
            }
        }
        column.setBoardId(null);
        return columnMapper.updateById(column);
    }

    /**
     * 删除列（不改动 Issue 状态与数据）
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteColumn(Long columnId) {
        JiraBoardColumn db = requireColumn(columnId);
        JiraBoard board = requireBoard(db.getBoardId());
        projectService.assertIssueWritable(board.getProjectId());
        return columnMapper.deleteById(columnId);
    }

    // ==================== 看板数据聚合 ====================

    /**
     * 看板数据：列（含卡片数/超 WIP 标记）+ 卡片（联查展示列，列内按 rank 升序）。
     * Scrum 看板范围 = 指定 Sprint（默认当前进行中）；Kanban = 全项目。
     * 快速筛选（我的/类型/Epic/标签）仅过滤视图。泳道为纯前端分组，不影响本接口数据。
     */
    public Map<String, Object> loadBoardData(Long boardId, JiraBoardQuery q) {
        JiraBoard board = requireBoard(boardId);
        projectService.assertProjectVisible(board.getProjectId());
        JiraBoardQuery query = q == null ? new JiraBoardQuery() : q;
        query.setProjectId(board.getProjectId());

        JiraSprint sprint = null;
        if (JiraConstants.BOARD_SCRUM.equals(board.getType())) {
            if (query.getSprintId() == null) {
                // 默认展示当前进行中的 Sprint
                sprint = sprintMapper.selectActiveSprint(board.getProjectId());
                query.setSprintId(sprint == null ? null : sprint.getSprintId());
            } else {
                sprint = sprintMapper.selectById(query.getSprintId());
                if (sprint == null || !sprint.getProjectId().equals(board.getProjectId())) {
                    throw new BusinessException("Sprint 不存在或不属于该看板项目");
                }
            }
        } else {
            // Kanban：不按 Sprint 过滤（全项目卡片）
            query.setSprintId(null);
        }

        List<JiraBoardColumn> columns = columnMapper.selectColumnsByBoardId(boardId);
        List<JiraIssue> cards = CollUtil.isEmpty(columns) ? List.of()
                : issueMapper.selectBoardCards(query, SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());

        // 按列分组（未映射到列的状态不展示），列内按 sprint_rank 升序（null 排尾）
        Map<Long, List<JiraIssue>> byStatus = new LinkedHashMap<>();
        for (JiraIssue card : cards) {
            byStatus.computeIfAbsent(card.getStatusId(), k -> new ArrayList<>()).add(card);
        }
        Map<Long, JiraBoardColumn> statusToColumn = new LinkedHashMap<>();
        for (JiraBoardColumn column : columns) {
            statusToColumn.put(column.getStatusId(), column);
            List<JiraIssue> columnCards = byStatus.getOrDefault(column.getStatusId(), new ArrayList<>());
            columnCards.sort(Comparator
                    .comparing(JiraIssue::getSprintRank, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(JiraIssue::getIssueId));
            column.setCardCount(columnCards.size());
            // spec：允许放置但高亮告警该列已超限
            column.setOverWip(column.getWipLimit() != null && columnCards.size() > column.getWipLimit());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("board", board);
        data.put("sprint", sprint);
        data.put("columns", columns);
        data.put("cards", cards);
        return data;
    }

    /**
     * 跨列拖拽卡片 = 状态转迁 + 落点排序持久化。
     * 转迁走 Issue 更新链路（权限/通知；任务组 7 完成后其转迁校验在同一链路生效），
     * 转迁被拒时事务回滚、卡片位置不变（前端回弹）；同列拖拽仅调整 sprint_rank。
     */
    @Transactional(rollbackFor = Exception.class)
    public int moveCard(Long issueId, Long columnId, Long prevIssueId, Long nextIssueId) {
        if (issueId == null || columnId == null) {
            throw new BusinessException("卡片与目标列不能为空");
        }
        JiraBoardColumn column = requireColumn(columnId);
        JiraBoard board = requireBoard(column.getBoardId());
        JiraIssue issue = requireIssue(issueId);
        if (!issue.getProjectId().equals(board.getProjectId())) {
            throw new BusinessException("卡片与看板不属于同一项目");
        }

        // 跨列 = 转迁（经 Issue 更新接口改 status_id，转迁校验链在同一链路生效；
        // 历史留痕来源为 BOARD，spec：历史记录显示"待办 → 进行中（看板拖拽）"）
        if (!column.getStatusId().equals(issue.getStatusId())) {
            JiraIssue patch = new JiraIssue();
            patch.setIssueId(issueId);
            patch.setStatusId(column.getStatusId());
            patch.setChangeSource(JiraConstants.SOURCE_BOARD);
            issueService.updateIssue(patch);
        } else {
            projectService.assertIssueWritable(issue.getProjectId());
        }

        // 落点排序：列作用域 = 项目 + 目标状态 +（Scrum）卡片所在 Sprint
        boolean bySprint = JiraConstants.BOARD_SCRUM.equals(board.getType());
        Long sprintScope = issue.getSprintId();
        if (bySprint && sprintScope == null) {
            throw new BusinessException("Scrum 看板的卡片必须属于 Sprint");
        }
        List<JiraIssue> columnCards = issueMapper.selectColumnCardRanks(
                board.getProjectId(), column.getStatusId(), sprintScope, bySprint);
        List<Long> ids = new ArrayList<>();
        Map<Long, Double> ranks = new LinkedHashMap<>();
        for (JiraIssue card : columnCards) {
            if (card.getIssueId().equals(issueId)) {
                continue;
            }
            ids.add(card.getIssueId());
            ranks.put(card.getIssueId(), card.getSprintRank());
        }
        JiraRanks.RankResult result = JiraRanks.resolve(ids, ranks, prevIssueId, nextIssueId);
        for (Map.Entry<Long, Double> e : result.rebalanced().entrySet()) {
            updateSprintRank(e.getKey(), e.getValue());
        }
        return updateSprintRank(issueId, result.newRank());
    }

    // ==================== Epic 面板统计 ====================

    /**
     * Epic 分组统计：每组 Issue 数 / 完成数 / 完成度%；未挂 Epic 的归入"无 Epic"（排最后）
     */
    public List<JiraEpicStatVO> epicStat(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        Map<Long, Map<String, Object>> statByEpic = new LinkedHashMap<>();
        for (Map<String, Object> row : issueMapper.selectEpicStat(projectId)) {
            Number epicIdNum = num(row, "epicId");
            statByEpic.put(epicIdNum == null ? null : epicIdNum.longValue(), row);
        }
        List<JiraEpicStatVO> result = new ArrayList<>();
        List<JiraEpic> epics = epicMapper.selectList(new LambdaQueryWrapper<JiraEpic>()
                .eq(JiraEpic::getProjectId, projectId)
                .orderByDesc(JiraEpic::getEpicId));
        for (JiraEpic epic : epics) {
            JiraEpicStatVO vo = new JiraEpicStatVO();
            vo.setEpicId(epic.getEpicId());
            vo.setName(epic.getName());
            vo.setColor(epic.getColor());
            fillStat(vo, statByEpic.get(epic.getEpicId()));
            result.add(vo);
        }
        if (statByEpic.containsKey(null)) {
            JiraEpicStatVO vo = new JiraEpicStatVO();
            vo.setEpicId(null);
            vo.setName("无 Epic");
            fillStat(vo, statByEpic.get(null));
            result.add(vo);
        }
        return result;
    }

    private void fillStat(JiraEpicStatVO vo, Map<String, Object> row) {
        Number totalNum = row == null ? null : num(row, "total");
        Number doneNum = row == null ? null : num(row, "doneCnt");
        long total = totalNum == null ? 0 : totalNum.longValue();
        long done = doneNum == null ? 0 : doneNum.longValue();
        vo.setTotal(total);
        vo.setDone(done);
        vo.setDoneRate(total == 0 ? 0 : (int) Math.round(done * 100.0 / total));
    }

    /** Map 结果取数（H2 会把列别名大写，MySQL 保留原样，做大小写无关兼容） */
    private static Number num(Map<String, Object> row, String key) {
        Object v = row.get(key);
        if (v == null) {
            for (Map.Entry<String, Object> e : row.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) {
                    v = e.getValue();
                    break;
                }
            }
        }
        return v instanceof Number ? (Number) v : null;
    }

    // ==================== 私有辅助 ====================

    private JiraBoard requireBoard(Long boardId) {
        if (boardId == null) {
            throw new BusinessException("看板ID不能为空");
        }
        JiraBoard board = boardMapper.selectById(boardId);
        if (board == null) {
            throw new BusinessException("看板不存在或已被删除");
        }
        return board;
    }

    private JiraBoardColumn requireColumn(Long columnId) {
        if (columnId == null) {
            throw new BusinessException("列ID不能为空");
        }
        JiraBoardColumn column = columnMapper.selectById(columnId);
        if (column == null) {
            throw new BusinessException("看板列不存在或已被删除");
        }
        return column;
    }

    private JiraStatus requireStatus(Long statusId, Long projectId) {
        JiraStatus status = statusMapper.selectById(statusId);
        if (status == null || !status.getProjectId().equals(projectId)) {
            throw new BusinessException("状态不存在或不属于该项目");
        }
        return status;
    }

    private JiraIssue requireIssue(Long issueId) {
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    private int updateSprintRank(Long issueId, double rank) {
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issueId);
        patch.setSprintRank(rank);
        return issueMapper.updateById(patch);
    }

    private static String normalize(String value, Set<String> allowed, String defaultValue) {
        if (StrUtil.isBlank(value)) {
            return defaultValue;
        }
        String v = value.trim().toUpperCase();
        if (!allowed.contains(v)) {
            throw new BusinessException("取值无效：" + value);
        }
        return v;
    }
}
