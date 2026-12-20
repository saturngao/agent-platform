package com.aip.platform.wiki.service;

import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.vo.WikiPageVersionVO;

import java.util.List;

/**
 * Wiki 页面服务
 */
public interface IWikiPageService {

    /** 创建页面（净空内容可为空；首次保存生成版本 1） */
    WikiPage createPage(WikiPage page);

    /**
     * 保存页面（design D5/D11：@Transactional 内校验权限 → 乐观锁 → 净化 →
     * 派生纯文本 → UPDATE 页面 → INSERT 版本快照；冲突抛业务异常）
     */
    WikiPage savePage(WikiPage page);

    /** 页面详情（含 content 与最后编辑人；读权限校验） */
    WikiPage selectDetail(Long pageId);

    /** 空间页面树（全部未删除页面的平铺列表，前端组树） */
    List<WikiPage> selectTree(Long spaceId);

    /** 面包屑（沿 parent_id 回溯到根，含自身；按根→叶顺序返回） */
    List<WikiPage> breadcrumb(Long pageId);

    /** 子级列表（带排序；读权限校验） */
    List<WikiPage> selectChildren(Long spaceId, Long parentId);

    /** 移动页面（防环：目标父链上遇到自身拒绝） */
    int movePage(Long pageId, Long targetParentId);

    /** 同级排序（页面 id 有序列表重编 sort） */
    int sortPages(Long spaceId, Long parentId, List<Long> orderedPageIds);

    /** 搜索（LIKE 匹配 title + content_text，SQL 层叠加可见空间过滤，可限定 spaceId） */
    List<WikiPage> search(String keyword, Long spaceId);

    /** 版本历史列表（版本号降序） */
    List<WikiPageVersionVO> versions(Long pageId);

    /** 查看指定历史版本内容（读权限校验） */
    WikiPageVersionVO version(Long pageId, Long version);

    /** 级联逻辑删除子树（页面 + 全部子孙 + 对应版本记录） */
    int deletePage(Long pageId);

    /** 空间首页（第一个根级页面；无则 null） */
    WikiSpaceHome home(Long spaceId);

    /** 空间首页载体（spaceKey + 首页 pageId） */
    record WikiSpaceHome(String spaceKey, Long homePageId) {
    }
}
