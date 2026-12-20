package com.aip.platform.wiki;

import com.aip.platform.common.BusinessException;
import com.aip.platform.system.service.ISysUserService;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiPageVersionMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import com.aip.platform.wiki.service.WikiAccessService;
import com.aip.platform.wiki.service.impl.WikiSpaceServiceImpl;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;

import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WikiSpaceService 单测（任务 3.3：键重复被拒、键格式非法被拒、级联删除、
 * 列表对非成员隐藏 PRIVATE 空间、同一 JIRA 项目二次关联被拒）
 */
class WikiSpaceServiceTest extends WikiH2Base {

    private WikiSpaceServiceImpl newService(SqlSession s, ISysUserService userService) {
        WikiSpaceServiceImpl service = new WikiSpaceServiceImpl(
                s.getMapper(WikiSpaceMemberMapper.class),
                s.getMapper(WikiPageMapper.class),
                s.getMapper(WikiPageVersionMapper.class),
                s.getMapper(WikiAttachmentMapper.class),
                s.getMapper(JiraProjectMapper.class),
                new WikiAccessService(s.getMapper(WikiSpaceMapper.class),
                        s.getMapper(WikiSpaceMemberMapper.class)),
                userService);
        // ServiceImpl 的 baseMapper 不在构造器内，测试里手动注入
        org.springframework.test.util.ReflectionTestUtils.setField(service, "baseMapper",
                s.getMapper(WikiSpaceMapper.class));
        return service;
    }

    /** 用户服务桩：只支持存在性查询 */
    private ISysUserService stubUserService() {
        return new ISysUserService() {
            @Override
            public com.aip.platform.system.entity.User selectUserById(Long userId) {
                if (userId == null || userId < 1 || userId > 3) {
                    return null;
                }
                com.aip.platform.system.entity.User u = new com.aip.platform.system.entity.User();
                u.setUserId(userId);
                u.setUsername("user" + userId);
                u.setNickname("用户" + userId);
                return u;
            }

            @Override
            public com.aip.platform.common.PageResult<com.aip.platform.system.entity.User> selectUserPage(
                    com.aip.platform.common.PageQuery query, com.aip.platform.system.entity.User user) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<com.aip.platform.system.entity.User> selectUserList(
                    com.aip.platform.system.entity.User user) {
                throw new UnsupportedOperationException();
            }

            @Override
            public com.aip.platform.system.entity.User selectUserByUsername(String username) {
                throw new UnsupportedOperationException();
            }

            @Override
            public com.aip.platform.security.LoginUser buildLoginUser(
                    com.aip.platform.system.entity.User user) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<Long> selectRoleIdsByUserId(Long userId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<Long> selectPostIdsByUserId(Long userId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int insertUser(com.aip.platform.system.entity.User user) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int updateUser(com.aip.platform.system.entity.User user) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int deleteUsers(List<Long> userIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int resetPassword(Long userId, String password) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int updatePassword(Long userId, String oldPassword, String newPassword) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int updateStatus(Long userId, Integer status) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int updateLoginInfo(Long userId, String loginIp) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean checkUsernameUnique(com.aip.platform.system.entity.User user) {
                return true;
            }
        };
    }

    private long count(String table, String where) throws Exception {
        try (Statement st = dataSource.getConnection().createStatement();
             var rs = st.executeQuery("SELECT COUNT(1) FROM " + table + " WHERE " + where)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void duplicateKeyRejectedCaseInsensitive() throws Exception {
        seedSpaces(); // 已有 DEV
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceServiceImpl service = newService(s, stubUserService());

        WikiSpace space = new WikiSpace();
        space.setSpaceKey("dev"); // 小写重键
        space.setName("开发知识库副本");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.insertSpace(space));
        assertTrue(ex.getMessage().contains("空间键已存在"), ex.getMessage());
        assertEquals(2, count("wiki_space", "del_flag = 0"));
    }

    @Test
    void invalidKeyFormatRejected() throws Exception {
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceServiceImpl service = newService(s, stubUserService());

        WikiSpace space = new WikiSpace();
        space.setSpaceKey("my space!");
        space.setName("非法键空间");
        BusinessException ex = assertThrows(BusinessException.class, () -> service.insertSpace(space));
        assertTrue(ex.getMessage().contains("字母与数字"), ex.getMessage());

        space.setSpaceKey("A");
        assertThrows(BusinessException.class, () -> service.insertSpace(space));
        space.setSpaceKey("TOOLONGSPACEKEY123");
        assertThrows(BusinessException.class, () -> service.insertSpace(space));
    }

    @Test
    void deleteSpaceCascadesToPagesVersionsAttachments() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, content,"
                    + " content_text, version, del_flag) VALUES "
                    + "(101, 1, 0, '页面A', '<p>A</p>', 'A', 1, 0),"
                    + "(102, 1, 101, '页面B', '<p>B</p>', 'B', 1, 0)");
            st.execute("INSERT INTO wiki_page_version (page_id, space_id, version, title, content,"
                    + " content_text, del_flag) VALUES "
                    + "(101, 1, 1, '页面A', '<p>A</p>', 'A', 0),"
                    + "(102, 1, 1, '页面B', '<p>B</p>', 'B', 0)");
            st.execute("INSERT INTO wiki_attachment (space_id, page_id, usage_type, file_name,"
                    + " store_path, file_size, del_flag) VALUES "
                    + "(1, 101, 'FILE', 'a.pdf', 'wiki/1/101/x.pdf', 100, 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceServiceImpl service = newService(s, stubUserService());
        service.deleteSpaces(List.of(1L));

        assertEquals(0, count("wiki_page", "space_id = 1 AND del_flag = 0"), "页面应级联逻辑删除");
        assertEquals(0, count("wiki_page_version", "space_id = 1 AND del_flag = 0"), "版本应级联逻辑删除");
        assertEquals(0, count("wiki_attachment", "space_id = 1 AND del_flag = 0"), "附件应级联逻辑删除");
        assertEquals(0, count("wiki_space_member", "space_id = 1 AND del_flag = 0"), "成员应级联逻辑删除");
        assertEquals(0, count("wiki_space", "space_id = 1 AND del_flag = 0"), "空间应逻辑删除");
    }

    @Test
    void listHidesPrivateSpaceFromNonMember() throws Exception {
        seedSpaces();
        loginAs(3L, "lisi", false); // lisi 仅是 SEC 的 GUEST，不是 DEV 成员；但无 ADMIN 身份
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceServiceImpl service = newService(s, stubUserService());

        List<WikiSpace> visible = service.selectList(new WikiSpace());
        // lisi 可见：DEV(PUBLIC) + SEC(自己是 GUEST)；构造一个 lisi 不是成员的 PRIVATE 空间
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_space (space_id, space_key, name, visibility, del_flag) "
                    + "VALUES (3, 'HR', '人事知识库', 'PRIVATE', 0)");
        }
        List<WikiSpace> visible2 = service.selectList(new WikiSpace());
        assertTrue(visible2.stream().noneMatch(sp -> "HR".equals(sp.getSpaceKey())),
                "非成员不应看到 PRIVATE 空间 HR");
        assertTrue(visible2.stream().anyMatch(sp -> "DEV".equals(sp.getSpaceKey())),
                "PUBLIC 空间应对全员可见");
        assertTrue(visible2.stream().anyMatch(sp -> "SEC".equals(sp.getSpaceKey())),
                "成员自己的 PRIVATE 空间应可见");
    }

    @Test
    void jiraProjectSecondAssociationRejected() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_project (project_id, project_key, name, status, del_flag) "
                    + "VALUES (10, 'NRM', '需求管理', 'ENABLED', 0)");
        }
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiSpaceServiceImpl service = newService(s, stubUserService());

        // 空间 1 关联 NRM(10)
        WikiSpace update = new WikiSpace();
        update.setSpaceId(1L);
        update.setJiraProjectId(10L);
        service.updateSpace(update);

        // 空间 2 再关联 NRM 应被拒
        WikiSpace update2 = new WikiSpace();
        update2.setSpaceId(2L);
        update2.setJiraProjectId(10L);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.updateSpace(update2));
        assertTrue(ex.getMessage().contains("已被其他空间关联"), ex.getMessage());

        // findByJiraProject 可查到
        WikiSpace found = service.findByJiraProject(10L);
        assertNotNull(found);
        assertEquals(1L, found.getSpaceId());
        // 未关联项目返回 null
        assertNull(service.findByJiraProject(999L));
    }
}
