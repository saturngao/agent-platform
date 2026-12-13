package com.aip.platform.wiki.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.dto.WikiPageCreateDTO;
import com.aip.platform.wiki.dto.WikiPageMoveDTO;
import com.aip.platform.wiki.dto.WikiPageOrderDTO;
import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.dto.WikiPageUpdateDTO;
import com.aip.platform.wiki.entity.WikiPage;

import java.util.List;

/**
 * 页面服务
 */
public interface IWikiPageService {

    /**
     * 分页查询页面（空间 + 文档类型 + 来源类型 + 标题关键字组合过滤）
     */
    PageResult<WikiPage> selectPage(PageQuery query, WikiPageQueryDTO params);

    /**
     * 查询空间内的扁平页面列表（前端据此构建页面树）
     */
    List<WikiPage> listTree(Long spaceId);

    /**
     * 查询页面详情
     */
    WikiPage getPage(Long pageId);

    /**
     * 创建页面，返回页面ID
     */
    Long createPage(WikiPageCreateDTO dto);

    /**
     * 更新页面（标题 / 文档类型 / 正文 / 父页面 / 排序值）
     */
    void updatePage(WikiPageUpdateDTO dto);

    /**
     * 移动页面到新的父页面
     */
    void movePage(WikiPageMoveDTO dto);

    /**
     * 按提交顺序重排同一父页面下的页面
     */
    void orderPages(WikiPageOrderDTO dto);

    /**
     * 逻辑删除页面（仍含有效子页面时拒绝）
     */
    void deletePage(Long pageId);
}
