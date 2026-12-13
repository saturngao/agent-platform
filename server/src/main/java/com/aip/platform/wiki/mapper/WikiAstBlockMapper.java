package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiAstBlock;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * AST 代码块 Mapper
 *
 * <p>查询统一使用注解 SQL（@Select + &lt;script&gt;），不额外维护 xml；
 * 注解 SQL 不会自动追加逻辑删除条件，因此显式限定 del_flag = 0。</p>
 */
public interface WikiAstBlockMapper extends BaseMapper<WikiAstBlock> {

    /**
     * 查询某仓库下的全部有效代码块（失效标记与幂等 upsert 的数据源）
     */
    @Select("SELECT * FROM wiki_ast_block "
            + "WHERE repo_id = #{repoId} AND del_flag = 0 "
            + "ORDER BY block_id ASC")
    List<WikiAstBlock> selectValidByRepoId(@Param("repoId") String repoId);

    /**
     * 查询某页面下的有效代码块（状态可空：为空时返回全部状态）
     */
    @Select("<script>"
            + "SELECT * FROM wiki_ast_block "
            + "<where>"
            + "  del_flag = 0"
            + "  AND page_id = #{pageId}"
            + "  <if test='status != null and status != \"\"'>AND status = #{status}</if>"
            + "</where>"
            + " ORDER BY start_line ASC, end_line ASC, block_id ASC"
            + "</script>")
    List<WikiAstBlock> selectByPageId(@Param("pageId") Long pageId, @Param("status") String status);

    /**
     * 按主键全字段更新代码块（幂等 upsert 的更新分支）。
     *
     * <p>不使用 {@code updateById}：其默认 NOT_NULL 字段策略会跳过本次清单中变为 null 的可选字段，
     * 导致重复导入后残留旧值。注解 SQL 不会自动追加逻辑删除条件，因此显式限定 del_flag = 0。</p>
     */
    @Update("UPDATE wiki_ast_block SET "
            + "block_key = #{blockKey}, page_id = #{pageId}, repo_id = #{repoId}, rel_path = #{relPath}, "
            + "lang = #{lang}, module = #{module}, symbol = #{symbol}, symbol_kind = #{symbolKind}, "
            + "class_signature = #{classSignature}, structural_id = #{structuralId}, "
            + "start_line = #{startLine}, end_line = #{endLine}, content = #{content}, "
            + "content_hash = #{contentHash}, commit_id = #{commitId}, status = #{status} "
            + "WHERE block_id = #{blockId} AND del_flag = 0")
    int updateFieldsById(WikiAstBlock block);

    /**
     * 将指定代码块标记为失效（只改状态，不物理删除）。
     *
     * @return 实际被标记的条数
     */
    @Update("UPDATE wiki_ast_block SET status = 'STALE' "
            + "WHERE block_id = #{blockId} AND del_flag = 0 AND status = 'ACTIVE'")
    int markStaleById(@Param("blockId") Long blockId);
}
