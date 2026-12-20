package com.aip.platform.wiki;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiPageVersionMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import com.aip.platform.wiki.sanitize.WikiHtmlSanitizer;
import com.aip.platform.wiki.service.WikiAccessService;
import com.aip.platform.wiki.service.impl.WikiPageServiceImpl;
import com.aip.platform.wiki.vo.WikiPageVersionVO;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;

import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WikiPageService 单测（任务 4.2/4.3/4.4：乐观锁保存、树操作、搜索）
 */
class WikiPageServiceTest extends WikiH2Base {

    private WikiPageServiceImpl newService(SqlSession s) {
        return new WikiPageServiceImpl(
                s.getMapper(WikiPageMapper.class),
                s.getMapper(WikiPageVersionMapper.class),
                new WikiAccessService(s.getMapper(WikiSpaceMapper.class),
                        s.getMapper(WikiSpaceMemberMapper.class)),
                new WikiHtmlSanitizer(WikiHtmlSanitizer.buildPolicy()));
    }

    private long count(String table, String where) throws Exception {
        try (Statement st = dataSource.getConnection().createStatement();
             var rs = st.executeQuery("SELECT COUNT(1) FROM " + table + " WHERE " + where)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    // ==================== 保存与版本（任务 4.2） ====================

    @Test
    void createPageGeneratesVersion1() throws Exception {
        seedSpaces();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        WikiPage page = new WikiPage();
        page.setSpaceId(1L);
        page.setParentId(0L);
        page.setTitle("项目概述");
        page.setContent("<p>你好 <strong>世界</strong></p>");
        page.setChangeNote("初始版本");
        WikiPage created = service.createPage(page);

        assertEquals(1L, created.getVersion(), "首次保存应生成版本 1");
        assertEquals("你好 世界", created.getContentText(), "纯文本应由服务端派生");
        assertTrue(created.getContent().startsWith("<p>"), "内容应为净化后 HTML");

        // 版本快照存在
        List<WikiPageVersionVO> versions = service.versions(created.getPageId());
        assertEquals(1, versions.size());
        assertEquals(1L, versions.get(0).getVersion());
        assertEquals("初始版本", versions.get(0).getChangeNote());
    }

    @Test
    void editIncrementsVersionAndSnapshot() throws Exception {
        seedSpaces();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        WikiPage page = new WikiPage();
        page.setSpaceId(1L);
        page.setTitle("概述");
        page.setContent("<p>v1</p>");
        WikiPage created = service.createPage(page);

        // 以 baseVersion=1 编辑
        WikiPage edit = new WikiPage();
        edit.setPageId(created.getPageId());
        edit.setBaseVersion(1L);
        edit.setTitle("概述-改");
        edit.setContent("<p>v2 内容</p>");
        edit.setChangeNote("补充内容");
        WikiPage saved = service.savePage(edit);

        assertEquals(2L, saved.getVersion(), "编辑应递增版本");
        assertEquals(2, service.versions(created.getPageId()).size(), "应有两条版本快照");

        // 版本 1 内容不变
        WikiPageVersionVO v1 = service.version(created.getPageId(), 1L);
        assertEquals("<p>v1</p>", v1.getContent(), "历史版本内容不随编辑变化");
        assertEquals("概述", v1.getTitle());
    }

    @Test
    void versionConflictRejectedWithoutOverwrite() throws Exception {
        seedSpaces();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        WikiPage page = new WikiPage();
        page.setSpaceId(1L);
        page.setTitle("并发页");
        page.setContent("<p>原始</p>");
        WikiPage created = service.createPage(page);

        // 用户 A 先保存（版本 1 → 2）
        WikiPage saveA = new WikiPage();
        saveA.setPageId(created.getPageId());
        saveA.setBaseVersion(1L);
        saveA.setTitle("并发页");
        saveA.setContent("<p>A 的修改</p>");
        service.savePage(saveA);

        // 用户 B 仍以版本 1 提交 → 冲突
        WikiPage saveB = new WikiPage();
        saveB.setPageId(created.getPageId());
        saveB.setBaseVersion(1L);
        saveB.setTitle("并发页");
        saveB.setContent("<p>B 的修改</p>");
        BusinessException ex = assertThrows(BusinessException.class, () -> service.savePage(saveB));
        assertTrue(ex.getMessage().contains("页面已被他人修改"), ex.getMessage());

        // A 的内容未被覆盖，版本仍是 2，快照只有 2 条
        WikiPage current = service.selectDetail(created.getPageId());
        assertEquals(2L, current.getVersion());
        assertTrue(current.getContent().contains("A 的修改"), "先保存者内容不被覆盖");
        assertEquals(2, service.versions(created.getPageId()).size(), "冲突不产生快照");
    }

    @Test
    void guestSaveRejected() throws Exception {
        seedSpaces();
        loginAs(3L, "lisi", false); // lisi 是 SEC 的 GUEST
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        WikiPage page = new WikiPage();
        page.setSpaceId(2L);
        page.setTitle("访客页面");
        page.setContent("<p>x</p>");
        assertThrows(BusinessException.class, () -> service.createPage(page), "GUEST 写应被拒绝");
    }

    // ==================== 树操作（任务 4.3） ====================

    @Test
    void fourLevelBreadcrumb() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, version, del_flag) VALUES "
                    + "(201, 1, 0, 'A', 1, 0),"
                    + "(202, 1, 201, 'B', 1, 0),"
                    + "(203, 1, 202, 'C', 1, 0),"
                    + "(204, 1, 203, 'D', 1, 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        List<WikiPage> crumbs = service.breadcrumb(204L);
        List<String> titles = crumbs.stream().map(WikiPage::getTitle).collect(Collectors.toList());
        assertEquals(List.of("A", "B", "C", "D"), titles, "四层嵌套面包屑应为 A / B / C / D");
    }

    @Test
    void moveToOwnDescendantRejected() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, version, del_flag) VALUES "
                    + "(201, 1, 0, 'A', 1, 0),"
                    + "(202, 1, 201, 'B', 1, 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        // 把 A 移到其子节点 B 下 → 拒绝
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.movePage(201L, 202L));
        assertTrue(ex.getMessage().contains("不能移动到自身或子页面"), ex.getMessage());

        // 移到自身 → 拒绝
        assertThrows(BusinessException.class, () -> service.movePage(201L, 201L));

        // 树结构不变
        List<WikiPage> tree = service.selectTree(1L);
        assertEquals(2, tree.size());
    }

    @Test
    void deleteSubtreeOfSevenNodes() throws Exception {
        seedSpaces();
        // 7 节点：根 + 2 子 + 每子 2 孙
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, version, del_flag) VALUES "
                    + "(301, 1, 0, 'root', 1, 0),"
                    + "(302, 1, 301, 'c1', 1, 0),"
                    + "(303, 1, 301, 'c2', 1, 0),"
                    + "(304, 1, 302, 'g1', 1, 0),"
                    + "(305, 1, 302, 'g2', 1, 0),"
                    + "(306, 1, 303, 'g3', 1, 0),"
                    + "(307, 1, 303, 'g4', 1, 0)");
            st.execute("INSERT INTO wiki_page_version (page_id, space_id, version, title, del_flag) VALUES "
                    + "(301, 1, 1, 'root', 0), (302, 1, 1, 'c1', 0), (303, 1, 1, 'c2', 0),"
                    + "(304, 1, 1, 'g1', 0), (305, 1, 1, 'g2', 0), (306, 1, 1, 'g3', 0), (307, 1, 1, 'g4', 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        service.deletePage(301L);

        assertEquals(0, count("wiki_page", "space_id = 1 AND del_flag = 0"), "7 节点子树应全部不可见");
        assertEquals(0, count("wiki_page_version", "space_id = 1 AND del_flag = 0"), "版本应级联删除");
        assertEquals(0, service.selectTree(1L).size());
    }

    // ==================== 搜索（任务 4.4） ====================

    @Test
    void searchHitsPlainTextOnly() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, content_text, version, del_flag) VALUES "
                    + "(401, 1, 0, '部署流程', '部署流程第一步：检查环境', 1, 0),"
                    + "(402, 1, 0, '表格页', '数据 值', 1, 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        List<WikiPage> hits = service.search("部署流程", 1L);
        assertEquals(1, hits.size(), "应命中含纯文本的页面");
        assertEquals(401L, hits.get(0).getPageId());

        // 搜 "table" 不命中仅含表格的页面（content_text 不含标签名）
        List<WikiPage> none = service.search("table", 1L);
        assertTrue(none.isEmpty(), "标签名不应被匹配：" + none.size());
    }

    @Test
    void searchFilteredByVisibility() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, content_text, version, del_flag) VALUES "
                    + "(501, 1, 0, '公开页', '机密关键词', 1, 0),"
                    + "(502, 2, 0, '私有页', '机密关键词', 1, 0)");
        }
        // lisi（非 SEC 管理员但无 ADMIN 身份）改为非成员用户：清掉成员关系用 user 1
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("DELETE FROM wiki_space_member WHERE user_id = 1");
        }
        loginAs(1L, "admin", false); // admin 降级为非超管且非 SEC 成员
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiPageServiceImpl service = newService(s);

        List<WikiPage> hits = service.search("机密关键词", null);
        assertTrue(hits.stream().noneMatch(p -> p.getSpaceId() == 2L),
                "非成员搜索结果不应含 PRIVATE 空间页面");
        assertTrue(hits.stream().anyMatch(p -> p.getPageId() == 501L), "PUBLIC 空间页面应可见");
    }

    // ==================== 首页与详情 ====================

    @Test
    void homeReturnsFirstRootPage() throws Exception {
        seedSpaces();
        // 空库时首页为 null（独立 session，避开一级缓存）
        assertNull(newService(sqlSessionFactory.openSession(true)).home(1L).homePageId(),
                "无页面时首页为 null");

        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, version, sort, del_flag) VALUES "
                    + "(601, 1, 0, '第一页', 1, 2, 0),"
                    + "(602, 1, 0, '更靠前的页', 1, 1, 0)");
        }
        // 新 session 查询（raw SQL 插入不经过 mapper session，一级缓存不含它）
        var service = newService(sqlSessionFactory.openSession(true));
        assertEquals(602L, service.home(1L).homePageId(), "首页应为排序最前的根级页面");
        assertEquals("DEV", service.home(1L).spaceKey());
    }
}
