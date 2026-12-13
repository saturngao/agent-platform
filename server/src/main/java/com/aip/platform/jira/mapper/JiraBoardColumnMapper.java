package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraBoardColumn;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 看板列数据访问
 */
public interface JiraBoardColumnMapper extends BaseMapper<JiraBoardColumn> {

    /**
     * 看板的列（按 sort 升序，联查状态名/类别）
     */
    @Select("SELECT c.*, s.name AS status_name, s.category AS status_category "
            + "FROM jira_board_column c "
            + "LEFT JOIN jira_status s ON c.status_id = s.status_id "
            + "WHERE c.board_id = #{boardId} AND c.del_flag = 0 "
            + "ORDER BY c.sort ASC, c.column_id ASC")
    List<JiraBoardColumn> selectColumnsByBoardId(@Param("boardId") Long boardId);

    /**
     * 看板列数（新增列排序值 = 现有列数 + 1）
     */
    @Select("SELECT COUNT(1) FROM jira_board_column "
            + "WHERE board_id = #{boardId} AND del_flag = 0")
    int countByBoardId(@Param("boardId") Long boardId);

    /**
     * 看板中映射同一状态的列数（列与状态一一映射约束）
     */
    @Select("<script>SELECT COUNT(1) FROM jira_board_column "
            + "WHERE board_id = #{boardId} AND status_id = #{statusId} AND del_flag = 0"
            + "<if test=\"excludeColumnId != null\"> AND column_id &lt;&gt; #{excludeColumnId}</if>"
            + "</script>")
    int countStatusMapping(@Param("boardId") Long boardId,
                           @Param("statusId") Long statusId,
                           @Param("excludeColumnId") Long excludeColumnId);
}
