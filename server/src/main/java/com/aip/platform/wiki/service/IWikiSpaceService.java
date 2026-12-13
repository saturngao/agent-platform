package com.aip.platform.wiki.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.dto.WikiSpaceCreateDTO;
import com.aip.platform.wiki.dto.WikiSpaceQueryDTO;
import com.aip.platform.wiki.dto.WikiSpaceUpdateDTO;
import com.aip.platform.wiki.entity.WikiSpace;

/**
 * 空间服务
 */
public interface IWikiSpaceService {

    /**
     * 分页查询空间（空间标识 / 名称关键字 + 状态组合过滤）
     */
    PageResult<WikiSpace> selectSpacePage(PageQuery query, WikiSpaceQueryDTO params);

    /**
     * 查询空间详情
     */
    WikiSpace getSpace(Long spaceId);

    /**
     * 创建空间，返回空间ID
     */
    Long createSpace(WikiSpaceCreateDTO dto);

    /**
     * 更新空间（含停用 / 启用）
     */
    void updateSpace(WikiSpaceUpdateDTO dto);

    /**
     * 逻辑删除空空间
     */
    void deleteSpace(Long spaceId);
}
