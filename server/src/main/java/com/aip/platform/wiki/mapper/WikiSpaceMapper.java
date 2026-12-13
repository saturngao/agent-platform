package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.dto.WikiSpaceQueryDTO;
import com.aip.platform.wiki.entity.WikiSpace;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 空间 Mapper
 *
 * <p>查询统一使用注解 SQL（@Select + &lt;script&gt;），不额外维护 xml；
 * 注解 SQL 不会自动追加逻辑删除条件，因此显式限定 del_flag = 0。</p>
 */
public interface WikiSpaceMapper extends BaseMapper<WikiSpace> {

    /**
     * 分页查询空间列表（空间标识 / 名称关键字 + 状态组合过滤）
     */
    @Select("<script>"
            + "SELECT * FROM wiki_space "
            + "<where>"
            + "  del_flag = 0"
            + "  <if test='q.spaceCode != null and q.spaceCode != \"\"'>"
            + "    AND space_code LIKE concat('%', #{q.spaceCode}, '%')"
            + "  </if>"
            + "  <if test='q.spaceName != null and q.spaceName != \"\"'>"
            + "    AND space_name LIKE concat('%', #{q.spaceName}, '%')"
            + "  </if>"
            + "  <if test='q.status != null'>AND status = #{q.status}</if>"
            + "</where>"
            + " ORDER BY space_id DESC"
            + "</script>")
    IPage<WikiSpace> selectSpacePage(IPage<WikiSpace> page, @Param("q") WikiSpaceQueryDTO q);
}
