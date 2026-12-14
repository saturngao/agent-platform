package com.aip.platform.config;

import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraProjectMapper;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 审计字段自动填充验证（任务 1.2）
 *
 * <p>使用 H2 内存库 + 真实的 {@link AuditMetaObjectHandler} 与 {@link JiraProjectMapper}，
 * 验证 {@code FieldFill} 注解 + strict 填充确实写入 createBy/createTime/updateBy/updateTime。
 * 若本用例失败，则按 design D13 回退为 Service 层调用 SecurityUtils.fillCreate/fillUpdate。</p>
 */
class AuditFillTest {

    private static SqlSessionFactory sqlSessionFactory;
    private static DataSource dataSource;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_audit;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS jira_project ("
                    + "project_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "project_key VARCHAR(16),"
                    + "name VARCHAR(100),"
                    + "type VARCHAR(20),"
                    + "description VARCHAR(1000),"
                    + "owner_id BIGINT,"
                    + "owner_name VARCHAR(64),"
                    + "status VARCHAR(20),"
                    + "issue_seq BIGINT,"
                    + "del_flag TINYINT,"
                    + "create_by VARCHAR(64),"
                    + "create_time DATETIME,"
                    + "update_by VARCHAR(64),"
                    + "update_time DATETIME,"
                    + "remark VARCHAR(500))");
        }

        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setDbConfig(new GlobalConfig.DbConfig());
        globalConfig.setMetaObjectHandler(new AuditMetaObjectHandler());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(JiraProjectMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    @AfterAll
    static void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void loginAs(String username) {
        LoginUser loginUser = new LoginUser(1L, username, "x");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(loginUser, null));
    }

    @Test
    void insertShouldFillAuditFieldsWithLoginUser() {
        loginAs("tester");

        JiraProject project = new JiraProject();
        project.setProjectKey("NRM");
        project.setName("新零售中台");
        project.setType("SOFTWARE");
        project.setStatus("ENABLED");
        project.setIssueSeq(0L);
        project.setDelFlag(0);

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            JiraProjectMapper mapper = session.getMapper(JiraProjectMapper.class);
            int rows = mapper.insert(project);
            assertEquals(1, rows);
            assertNotNull(project.getProjectId());

            JiraProject db = mapper.selectById(project.getProjectId());
            assertEquals("tester", db.getCreateBy(), "create_by 应被自动填充为当前登录用户");
            assertEquals("tester", db.getUpdateBy(), "update_by 应被自动填充为当前登录用户");
            assertNotNull(db.getCreateTime(), "create_time 应被自动填充");
            assertNotNull(db.getUpdateTime(), "update_time 应被自动填充");
        }
    }

    @Test
    void updateShouldFillUpdateFields() {
        loginAs("creator");

        JiraProject project = new JiraProject();
        project.setProjectKey("UPD");
        project.setName("更新验证");
        project.setStatus("ENABLED");
        project.setIssueSeq(0L);
        project.setDelFlag(0);

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            JiraProjectMapper mapper = session.getMapper(JiraProjectMapper.class);
            mapper.insert(project);

            // 换一个登录人执行更新
            loginAs("editor");
            JiraProject update = new JiraProject();
            update.setProjectId(project.getProjectId());
            update.setName("更新验证-改名");
            assertEquals(1, mapper.updateById(update));

            JiraProject db = mapper.selectById(project.getProjectId());
            assertEquals("creator", db.getCreateBy(), "更新不得篡改 create_by");
            assertEquals("editor", db.getUpdateBy(), "update_by 应更新为当前操作人");
            assertEquals("更新验证-改名", db.getName());
        }
    }

    @Test
    void noLoginShouldLeaveOperatorEmptyButTimeFilled() {
        // 未登录（如系统内部任务）时操作人为空、时间仍填充
        JiraProject project = new JiraProject();
        project.setProjectKey("SYS");
        project.setName("系统内部");
        project.setStatus("ENABLED");
        project.setIssueSeq(0L);
        project.setDelFlag(0);

        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            JiraProjectMapper mapper = session.getMapper(JiraProjectMapper.class);
            mapper.insert(project);

            JiraProject db = mapper.selectById(project.getProjectId());
            assertNull(db.getCreateBy());
            assertNotNull(db.getCreateTime());
        }
    }
}
