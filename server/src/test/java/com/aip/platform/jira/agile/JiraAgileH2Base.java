package com.aip.platform.jira.agile;

import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.security.LoginUser;
import com.aip.platform.config.AuditMetaObjectHandler;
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
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/**
 * 敏捷规划任务组（6.x）H2 集成测试基座
 *
 * <p>与 collab 基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper +
 * 审计填充 + SecurityContext 模拟登录；{@code IJiraProjectService} 用 Mockito 桩
 * （项目实体来自种子数据，可见性/可写校验放行，由登录用户与成员关系控制语义）。</p>
 */
public abstract class JiraAgileH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    SqlSession session;
    IJiraProjectService projectService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_agile;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            createIssueSideTables(st);
            st.execute("CREATE TABLE IF NOT EXISTS jira_sprint ("
                    + "sprint_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                    + "name VARCHAR(100), goal VARCHAR(1000), start_date DATE, end_date DATE,"
                    + "status VARCHAR(20), closed_at DATETIME, summary_md MEDIUMTEXT,"
                    + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                    + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_board ("
                    + "board_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                    + "name VARCHAR(100), type VARCHAR(10), swimlane VARCHAR(20),"
                    + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                    + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_board_column ("
                    + "column_id BIGINT AUTO_INCREMENT PRIMARY KEY, board_id BIGINT,"
                    + "status_id BIGINT, name VARCHAR(50), wip_limit INT, sort INT,"
                    + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                    + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_watcher ("
                    + "watcher_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                    + "user_id BIGINT, del_flag TINYINT, create_by VARCHAR(64),"
                    + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME,"
                    + "remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_notification ("
                    + "notification_id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT,"
                    + "event_type VARCHAR(30), title VARCHAR(200), content VARCHAR(2000),"
                    + "issue_no VARCHAR(32), batch_ids TEXT, read_flag TINYINT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_change_history ("
                    + "history_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                    + "field_name VARCHAR(50), old_value VARCHAR(2000), new_value VARCHAR(2000),"
                    + "operator VARCHAR(64), source VARCHAR(20), del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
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
        configuration.addMapper(com.aip.platform.jira.mapper.JiraIssueMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraBoardMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraBoardColumnMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraProjectMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraWatcherMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraNotificationMapper.class);
        // Sprint 成员变更留痕链路（JiraChangeHistoryService 构造依赖；本基座查询路径不触及其余表）
        configuration.addMapper(com.aip.platform.jira.mapper.JiraChangeHistoryMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraComponentMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraLabelMapper.class);
        configuration.addMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    /** Issue 联查依赖的表（与 collab 基座一致） */
    private static void createIssueSideTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS jira_project ("
                + "project_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_key VARCHAR(16),"
                + "name VARCHAR(100), type VARCHAR(20), description VARCHAR(1000),"
                + "owner_id BIGINT, owner_name VARCHAR(64), status VARCHAR(20),"
                + "issue_seq BIGINT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_issue_type ("
                + "type_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(50), icon VARCHAR(50), color VARCHAR(20), enable_subtask TINYINT,"
                + "enabled TINYINT, sort INT, del_flag TINYINT, create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_status ("
                + "status_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(50), category VARCHAR(10), sort INT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_epic ("
                + "epic_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, name VARCHAR(200),"
                + "color VARCHAR(20), status VARCHAR(20), done TINYINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_component ("
                + "component_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), description VARCHAR(500), default_assignee_id BIGINT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS sys_user ("
                + "user_id BIGINT AUTO_INCREMENT PRIMARY KEY, dept_id BIGINT, username VARCHAR(64),"
                + "nickname VARCHAR(64), user_type VARCHAR(16), email VARCHAR(128),"
                + "phonenumber VARCHAR(32), sex TINYINT, avatar VARCHAR(512), password VARCHAR(128),"
                + "status TINYINT, del_flag TINYINT, login_ip VARCHAR(64), login_date DATETIME,"
                + "remark VARCHAR(500), create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS jira_project_member ("
                + "member_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, user_id BIGINT,"
                + "role VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_issue ("
                + "issue_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_no VARCHAR(32),"
                + "project_id BIGINT, issue_type_id BIGINT, status_id BIGINT, title VARCHAR(200),"
                + "description MEDIUMTEXT, epic_id BIGINT, parent_id BIGINT, assignee_id BIGINT,"
                + "assignee_name VARCHAR(64), reporter_id BIGINT, priority VARCHAR(20),"
                + "label_ids VARCHAR(500), component_id BIGINT, sprint_id BIGINT,"
                + "fix_version_ids VARCHAR(200), affected_version_ids VARCHAR(200),"
                + "estimate_hours DECIMAL(6,1), remaining_hours DECIMAL(6,1),"
                + "start_date DATE, due_date DATE, finish_time DATETIME, backlog_rank DOUBLE,"
                + "sprint_rank DOUBLE, work_task_id BIGINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"jira_change_history", "jira_notification", "jira_watcher", "jira_board_column",
                    "jira_board", "jira_sprint", "jira_issue", "jira_project_member", "sys_user",
                    "jira_component", "jira_epic", "jira_status", "jira_issue_type", "jira_project"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
        projectService = Mockito.mock(IJiraProjectService.class);
        JiraProject nrm = new JiraProject();
        nrm.setProjectId(1L);
        nrm.setProjectKey("NRM");
        nrm.setName("需求管理");
        nrm.setStatus("ENABLED");
        Mockito.when(projectService.requireProject(Mockito.any())).thenReturn(nrm);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 种子数据 ====================

    /** 基础数据：项目 NRM + 状态 + 类型 + 三用户 + zhangwei 为管理员成员 */
    void seedBase() {
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_project (project_id, project_key, name, status, del_flag) VALUES "
                    + "(1, 'NRM', '需求管理', 'ENABLED', 0)");
            st.execute("INSERT INTO jira_status (status_id, project_id, name, category, sort, del_flag) VALUES "
                    + "(11, 1, '待办', 'TODO', 1, 0), (12, 1, '进行中', 'DOING', 2, 0), (13, 1, '完成', 'DONE', 3, 0)");
            st.execute("INSERT INTO jira_issue_type (type_id, project_id, name, enabled, del_flag) VALUES "
                    + "(31, 1, '故事', 1, 0), (32, 1, '缺陷', 1, 0)");
            st.execute("INSERT INTO sys_user (user_id, username, nickname, email, del_flag) VALUES "
                    + "(1, 'admin', '管理员', 'admin@test.local', 0),"
                    + "(2, 'zhangwei', '张伟', 'zhangwei@test.local', 0),"
                    + "(3, 'lisi', '李四', 'lisi@test.local', 0)");
            st.execute("INSERT INTO jira_project_member (member_id, project_id, user_id, role, del_flag) "
                    + "VALUES (1, 1, 2, 'ADMIN', 0)");
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** 基础数据 + Backlog 三张卡（NRM-2/5/7，按 backlog_rank 顺序 2 → 5 → 7） */
    void seedBacklog() {
        seedBase();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, assignee_id, assignee_name, reporter_id, priority, backlog_rank, del_flag) VALUES "
                    + "(102, 'NRM-2', 1, 31, 11, '登录页 500 报错', 3, '李四', 1, 'LOW', 1000.0, 0),"
                    + "(105, 'NRM-5', 1, 31, 11, '标签边界用例', 2, '张伟', 1, 'MEDIUM', 2000.0, 0),"
                    + "(107, 'NRM-7', 1, 32, 11, '导出乱码', NULL, NULL, 1, 'HIGHEST', 3000.0, 0)");
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    void loginAs(Long userId, String username, boolean superAdmin) {
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(userId);
        loginUser.setUsername(username);
        loginUser.setSuperAdmin(superAdmin);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
    }

    // ==================== 测试桩 ====================

    /** 内存版系统参数服务（邮件偏好存取） */
    static class MapConfigService implements com.aip.platform.system.service.ISysConfigService {
        final java.util.Map<String, String> store = new java.util.HashMap<>();

        @Override
        public String selectConfigValueByKey(String key) {
            return store.get(key);
        }

        @Override
        public int setConfigValue(String key, String value) {
            store.put(key, value);
            return 1;
        }

        @Override
        public int insertConfig(com.aip.platform.system.entity.Config config) {
            store.put(config.getConfigKey(), config.getConfigValue());
            return 1;
        }

        @Override
        public boolean checkConfigKeyUnique(com.aip.platform.system.entity.Config config) {
            return !store.containsKey(config.getConfigKey());
        }

        @Override
        public com.aip.platform.common.PageResult<com.aip.platform.system.entity.Config> selectConfigPage(
                com.aip.platform.common.PageQuery query, com.aip.platform.system.entity.Config config) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public List<com.aip.platform.system.entity.Config> selectConfigList(
                com.aip.platform.system.entity.Config config) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public com.aip.platform.system.entity.Config selectConfigById(Long configId) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public int updateConfig(com.aip.platform.system.entity.Config config) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public int deleteConfigs(List<Long> configIds) {
            throw new UnsupportedOperationException("测试桩不支持");
        }
    }

    /** 计次邮件服务：模拟未配置 SMTP（发送即抛业务异常），由通知服务捕获记日志 */
    static class RecordingMailService extends com.aip.platform.work.mail.MailService {
        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();

        RecordingMailService() {
            super(null, null);
        }

        @Override
        public void sendHtml(String[] to, String[] cc, String subject, String htmlContent) {
            calls.incrementAndGet();
            throw new com.aip.platform.common.BusinessException("邮件服务未配置（测试桩）");
        }
    }
}
