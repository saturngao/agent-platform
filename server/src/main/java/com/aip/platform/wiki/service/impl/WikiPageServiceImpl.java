package com.aip.platform.wiki.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiPageVersion;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiPageVersionMapper;
import com.aip.platform.wiki.sanitize.WikiHtmlSanitizer;
import com.aip.platform.wiki.service.IWikiPageService;
import com.aip.platform.wiki.service.WikiAccessService;
import com.aip.platform.wiki.vo.WikiPageVersionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wiki 页面业务实现
 *
 * <p>保存走 {@code @Transactional}：权限 → 乐观锁 → 净化 → 派生纯文本 →
 * UPDATE 页面 → INSERT 版本快照（design D5/D11），任一步失败整体回滚。</p>
 */
@Service
@RequiredArgsConstructor
public class WikiPageServiceImpl implements IWikiPageService {

    private final WikiPageMapper pageMapper;
    private final WikiPageVersionMapper versionMapper;
    private final WikiAccessService accessService;
    private final WikiHtmlSanitizer sanitizer;

    private static final int TITLE_MAX = 200;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WikiPage createPage(WikiPage page) {
        if (page == null || page.getSpaceId() == null) {
            throw new BusinessException("所属空间不能为空");
        }
        assertTitle(page.getTitle());
        accessService.requireWrite(page.getSpaceId());

        // 父页面校验：同空间、存在
        Long parentId = page.getParentId() == null ? 0L : page.getParentId();
        if (parentId > 0) {
            WikiPage parent = pageMapper.selectBrief(parentId);
            if (parent == null || !parent.getSpaceId().equals(page.getSpaceId())) {
                throw new BusinessException("父页面不存在或不属于该空间");
            }
        } else {
            parentId = 0L;
        }

        // 内容净化 + 纯文本派生（首次保存可为空内容）
        String clean = sanitizer.sanitize(page.getContent());
        String text = sanitizer.toPlainText(clean);

        WikiPage entity = new WikiPage();
        entity.setSpaceId(page.getSpaceId());
        entity.setParentId(parentId);
        entity.setTitle(page.getTitle().trim());
        entity.setContent(clean);
        entity.setContentText(text);
        entity.setVersion(1L);
        entity.setSort(page.getSort() == null ? 0 : page.getSort());
        pageMapper.insert(entity);

        // 版本 1 快照
        insertVersion(entity, page.getChangeNote());
        return entity;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WikiPage savePage(WikiPage page) {
        if (page == null || page.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        assertTitle(page.getTitle());
        WikiPage db = pageMapper.selectBrief(page.getPageId());
        if (db == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireWrite(db.getSpaceId());

        Long baseVersion = page.getBaseVersion() != null ? page.getBaseVersion() : db.getVersion();
        // 净化 → 派生纯文本（不信任客户端纯文本）
        String clean = sanitizer.sanitize(page.getContent());
        String text = sanitizer.toPlainText(clean);
        String editor = SecurityUtils.getUsername();

        // 乐观锁更新：影响行数为 0 即冲突
        int rows = pageMapper.updateWithVersion(page.getPageId(), page.getTitle().trim(),
                clean, text, editor, baseVersion);
        if (rows == 0) {
            throw new BusinessException("页面已被他人修改，请刷新后重试");
        }

        // 版本快照（new version = base + 1）
        WikiPage saved = pageMapper.selectBrief(page.getPageId());
        saved.setTitle(page.getTitle().trim());
        saved.setContent(clean);
        saved.setContentText(text);
        insertVersion(saved, page.getChangeNote());
        return saved;
    }

    @Override
    public WikiPage selectDetail(Long pageId) {
        if (pageId == null) {
            throw new BusinessException("页面ID不能为空");
        }
        WikiPage page = pageMapper.selectDetail(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireRead(page.getSpaceId());
        return page;
    }

    @Override
    public List<WikiPage> selectTree(Long spaceId) {
        accessService.requireRead(spaceId);
        return pageMapper.selectTree(spaceId);
    }

    @Override
    public List<WikiPage> breadcrumb(Long pageId) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireRead(page.getSpaceId());
        // 沿 parent_id 回溯到根（层级通常 <10，循环查询可接受，design D6）
        Deque<WikiPage> stack = new ArrayDeque<>();
        WikiPage cur = page;
        int guard = 0;
        while (cur != null && guard++ < 64) {
            stack.push(cur);
            cur = cur.getParentId() == null || cur.getParentId() == 0 ? null
                    : pageMapper.selectBrief(cur.getParentId());
        }
        return new ArrayList<>(stack);
    }

    @Override
    public List<WikiPage> selectChildren(Long spaceId, Long parentId) {
        accessService.requireRead(spaceId);
        return pageMapper.selectChildren(spaceId, parentId == null ? 0L : parentId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int movePage(Long pageId, Long targetParentId) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireWrite(page.getSpaceId());

        Long target = targetParentId == null ? 0L : targetParentId;
        if (target.equals(pageId)) {
            throw new BusinessException("不能移动到自身或子页面下");
        }
        if (target > 0) {
            WikiPage parent = pageMapper.selectBrief(target);
            if (parent == null || !parent.getSpaceId().equals(page.getSpaceId())) {
                throw new BusinessException("目标父页面不存在或不属于该空间");
            }
            // 防环：沿目标父节点向上回溯，遇到自身即拒绝
            WikiPage cur = parent;
            int guard = 0;
            while (cur != null && cur.getParentId() != null && cur.getParentId() > 0 && guard++ < 64) {
                if (cur.getParentId().equals(pageId)) {
                    throw new BusinessException("不能移动到自身或子页面下");
                }
                cur = pageMapper.selectBrief(cur.getParentId());
            }
            if (cur != null && cur.getPageId().equals(pageId)) {
                throw new BusinessException("不能移动到自身或子页面下");
            }
        }

        WikiPage update = new WikiPage();
        update.setPageId(pageId);
        update.setParentId(target);
        return pageMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int sortPages(Long spaceId, Long parentId, List<Long> orderedPageIds) {
        accessService.requireWrite(spaceId);
        if (orderedPageIds == null || orderedPageIds.isEmpty()) {
            return 0;
        }
        Set<Long> ids = new LinkedHashSet<>(orderedPageIds);
        // 校验全部属于同空间同父级
        List<WikiPage> children = pageMapper.selectChildren(spaceId, parentId == null ? 0L : parentId);
        Set<Long> childIds = new LinkedHashSet<>();
        children.forEach(c -> childIds.add(c.getPageId()));
        if (!childIds.containsAll(ids)) {
            throw new BusinessException("排序列表包含不属于该层级的页面");
        }
        int n = 0;
        int sort = 1;
        for (Long id : ids) {
            WikiPage update = new WikiPage();
            update.setPageId(id);
            update.setSort(sort++);
            n += pageMapper.updateById(update);
        }
        return n;
    }

    @Override
    public List<WikiPage> search(String keyword, Long spaceId) {
        if (StrUtil.isBlank(keyword)) {
            throw new BusinessException("搜索关键词不能为空");
        }
        String kw = keyword.trim();
        if (kw.length() > 100) {
            kw = kw.substring(0, 100);
        }
        // 读权限统一由 SQL 层可见空间过滤保证（design D7）
        return pageMapper.searchPages(kw, spaceId,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
    }

    @Override
    public List<WikiPageVersionVO> versions(Long pageId) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireRead(page.getSpaceId());
        return versionMapper.selectVersionsByPage(pageId);
    }

    @Override
    public WikiPageVersionVO version(Long pageId, Long ver) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireRead(page.getSpaceId());
        if (ver == null || ver < 1) {
            throw new BusinessException("版本号不合法");
        }
        WikiPageVersionVO vo = versionMapper.selectVersion(pageId, ver);
        if (vo == null) {
            throw new BusinessException("该版本不存在");
        }
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deletePage(Long pageId) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireWrite(page.getSpaceId());

        // 级联逻辑删除子树：BFS 收集全部后代
        List<Long> subtree = new ArrayList<>();
        subtree.add(pageId);
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(pageId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            List<WikiPage> children = pageMapper.selectChildren(page.getSpaceId(), cur);
            for (WikiPage child : children) {
                subtree.add(child.getPageId());
                queue.add(child.getPageId());
            }
        }
        int n = 0;
        for (Long id : subtree) {
            // 版本随页面删除
            versionMapper.deleteByPage(id);
            n += pageMapper.deleteById(id);
        }
        return n;
    }

    @Override
    public WikiSpaceHome home(Long spaceId) {
        WikiSpace space = accessService.requireRead(spaceId);
        WikiPage first = pageMapper.selectFirstRootPage(spaceId);
        return new WikiSpaceHome(space.getSpaceKey(), first == null ? null : first.getPageId());
    }

    // ==================== 私有辅助 ====================

    private void insertVersion(WikiPage page, String changeNote) {
        WikiPageVersion snapshot = new WikiPageVersion();
        snapshot.setPageId(page.getPageId());
        snapshot.setSpaceId(page.getSpaceId());
        snapshot.setVersion(page.getVersion());
        snapshot.setTitle(page.getTitle());
        snapshot.setContent(page.getContent());
        snapshot.setContentText(page.getContentText());
        snapshot.setChangeNote(StrUtil.blankToDefault(changeNote, null));
        versionMapper.insert(snapshot);
    }

    private static void assertTitle(String title) {
        if (StrUtil.isBlank(title)) {
            throw new BusinessException("页面标题不能为空");
        }
        String t = title.trim();
        if (t.length() > TITLE_MAX) {
            throw new BusinessException("页面标题长度不能超过 " + TITLE_MAX + " 字符");
        }
    }
}
