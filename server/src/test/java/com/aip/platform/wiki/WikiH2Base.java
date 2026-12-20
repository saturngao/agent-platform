package com.aip.platform.wiki;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.security.LoginUser;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/**
 * Wiki 模块 H2 集成测试基座（与 JiraCollabH2Base 同模式）
 *
 * <p>H2 内存库（MODE=MySQL）+ 真实 Mapper + AuditMetaObjectHandler 审计填充
 * + SecurityContext 模拟登录。</p>
 */
public abstract class WikiH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    SqlSession session;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:wiki_test;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            createTables(st);
        }

        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setDbConfig(new GlobalConfig.DbConfig());
        globalConfig.setMetaObjectHandler(new AuditMetaObjectHandler());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor interceptor =
                new com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new com.baomidou.mybatisplus.extension.plugins.inner
                .PaginationInnerInterceptor(com.baomidou.mybatisplus.annotation.DbType.MYSQL));
        configuration.addInterceptor(interceptor);
        configuration.addMapper(com.aip.platform.wiki.mapper.WikiSpaceMapper.class);
        configuration.addMapper(com.aip.platform.wiki.mapper.WikiSpaceMemberMapper.class);
        configuration.addMapper(com.aip.platform.wiki.mapper.WikiPageMapper.class);
        configuration.addMapper(com.aip.platform.wiki.mapper.WikiPageVersionMapper.class);
        configuration.addMapper(com.aip.platform.wiki.mapper.WikiAttachmentMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraProjectMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    private static void createTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS wiki_space ("
                + "space_id BIGINT AUTO_INCREMENT PRIMARY KEY, space_key VARCHAR(16),"
                + "name VARCHAR(100), description VARCHAR(1000), icon VARCHAR(50),"
                + "visibility VARCHAR(20), jira_project_id BIGINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS wiki_space_member ("
                + "member_id BIGINT AUTO_INCREMENT PRIMARY KEY, space_id BIGINT, user_id BIGINT,"
                + "role VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS wiki_page ("
                + "page_id BIGINT AUTO_INCREMENT PRIMARY KEY, space_id BIGINT, parent_id BIGINT,"
                + "title VARCHAR(200), content MEDIUMTEXT, content_text MEDIUMTEXT, version BIGINT,"
                + "sort INT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS wiki_page_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, page_id BIGINT, space_id BIGINT,"
                + "version BIGINT, title VARCHAR(200), content MEDIUMTEXT, content_text MEDIUMTEXT,"
                + "change_note VARCHAR(500), del_flag TINYINT, create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS wiki_attachment ("
                + "attachment_id BIGINT AUTO_INCREMENT PRIMARY KEY, space_id BIGINT, page_id BIGINT,"
                + "usage_type VARCHAR(10), file_name VARCHAR(255), store_path VARCHAR(500),"
                + "file_size BIGINT, content_type VARCHAR(100), del_flag TINYINT, create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_project ("
                + "project_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_key VARCHAR(16),"
                + "name VARCHAR(100), type VARCHAR(20), description VARCHAR(1000),"
                + "owner_id BIGINT, owner_name VARCHAR(64), status VARCHAR(20),"
                + "issue_seq BIGINT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS sys_user ("
                + "user_id BIGINT AUTO_INCREMENT PRIMARY KEY, dept_id BIGINT, username VARCHAR(64),"
                + "nickname VARCHAR(64), user_type VARCHAR(16), email VARCHAR(128),"
                + "phonenumber VARCHAR(32), sex TINYINT, avatar VARCHAR(512), password VARCHAR(128),"
                + "status TINYINT, del_flag TINYINT, login_ip VARCHAR(64), login_date DATETIME,"
                + "remark VARCHAR(500), create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME)");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"wiki_attachment", "wiki_page_version", "wiki_page",
                    "wiki_space_member", "wiki_space", "jira_project", "sys_user"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    void loginAs(Long userId, String username, boolean superAdmin) {
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(userId);
        loginUser.setUsername(username);
        loginUser.setSuperAdmin(superAdmin);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
    }

    /** 种子：两空间（DEV=PUBLIC / SEC=PRIVATE）+ 三用户 + 成员关系 */
    void seedSpaces() throws Exception {
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO sys_user (user_id, username, nickname, email, del_flag) VALUES "
                    + "(1, 'admin', '管理员', 'admin@test.local', 0),"
                    + "(2, 'zhangwei', '张伟', 'zhangwei@test.local', 0),"
                    + "(3, 'lisi', '李四', 'lisi@test.local', 0)");
            st.execute("INSERT INTO wiki_space (space_id, space_key, name, visibility, del_flag) VALUES "
                    + "(1, 'DEV', '研发知识库', 'PUBLIC', 0),"
                    + "(2, 'SEC', '安全知识库', 'PRIVATE', 0)");
            // zhangwei 是 DEV 的 MEMBER、SEC 的 ADMIN；lisi 是 SEC 的 GUEST
            st.execute("INSERT INTO wiki_space_member (member_id, space_id, user_id, role, del_flag) VALUES "
                    + "(1, 1, 2, 'MEMBER', 0),"
                    + "(2, 2, 2, 'ADMIN', 0),"
                    + "(3, 2, 3, 'GUEST', 0)");
        }
    }
}
