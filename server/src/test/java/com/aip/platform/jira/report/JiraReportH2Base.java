package com.aip.platform.jira.report;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.automation.JiraAutomationService;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraSearchService;
import com.aip.platform.jira.service.IJiraWatcherService;
import com.aip.platform.jira.service.impl.JiraIssueServiceImpl;
import com.aip.platform.jira.service.impl.JiraIssueTransferServiceImpl;
import com.aip.platform.jira.service.impl.JiraReportServiceImpl;
import com.aip.platform.jira.service.impl.JiraSearchServiceImpl;
import com.aip.platform.jira.mapper.JiraAutomationRuleMapper;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraNotificationMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.mapper.JiraWebhookLogMapper;
import com.aip.platform.jira.mapper.JiraWebhookMapper;
import com.aip.platform.security.LoginUser;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

/**
 * 报表与导入导出任务组（10.x）H2 集成测试基座
 *
 * <p>与 workflow/agile 基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper + 审计填充 +
 * SecurityContext 模拟登录。构建完整 {@link JiraIssueServiceImpl} 创建链路
 * （编号原子自增 / 默认状态 / 关注与通知 / 自动化与 webhook 触发），
 * 转迁校验链（updateIssue 专用）不在导入路径上，以 null 传入。</p>
 */
public abstract class JiraReportH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;
    static ObjectMapper objectMapper = new ObjectMapper();

    SqlSession session;
    IJiraProjectService projectService;
    IJiraFieldService fieldService;
    IJiraWatcherService watcherService;
    ISysUserService userService;
    JiraNotifyService notifyService;
    IJiraIssueService issueService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_report;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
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
        for (Class<?> mapper : List.of(JiraIssueMapper.class, JiraIssueTypeMapper.class,
                JiraStatusMapper.class, JiraEpicMapper.class, JiraComponentMapper.class,
                JiraLabelMapper.class, JiraProjectMapper.class, JiraSprintMapper.class,
                JiraWatcherMapper.class, JiraChangeHistoryMapper.class, JiraAutomationRuleMapper.class,
                JiraVersionMapper.class, JiraWebhookMapper.class, JiraWebhookLogMapper.class,
                JiraFieldMapper.class, JiraNotificationMapper.class,
                com.aip.platform.work.mapper.WorkTaskMapper.class)) {
            configuration.addMapper((Class<? extends org.apache.ibatis.annotations.Mapper>) (Class<?>) mapper);
        }
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    private static void createTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS jira_project ("
                + "project_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_key VARCHAR(16),"
                + "name VARCHAR(100), type VARCHAR(20), description VARCHAR(1000),"
                + "owner_id BIGINT, owner_name VARCHAR(64), status VARCHAR(20),"
                + "issue_seq BIGINT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS work_task ("
                + "task_id BIGINT AUTO_INCREMENT PRIMARY KEY, task_title VARCHAR(255),"
                + "task_content MEDIUMTEXT, assignee_id BIGINT, assignee_name VARCHAR(64),"
                + "dept_id BIGINT, assigner_id BIGINT, priority VARCHAR(16), status VARCHAR(16),"
                + "progress INT, start_date DATE, due_date DATE, finish_date DATETIME,"
                + "tags VARCHAR(255), parent_id BIGINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME)");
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_label ("
                + "label_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, name VARCHAR(100),"
                + "color VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_sprint ("
                + "sprint_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), goal VARCHAR(1000), start_date DATE, end_date DATE,"
                + "status VARCHAR(20), closed_at DATETIME, summary_md MEDIUMTEXT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_watcher ("
                + "watcher_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT, user_id BIGINT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_automation_rule ("
                + "rule_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), trigger VARCHAR(30), condition_json VARCHAR(2000),"
                + "action_json VARCHAR(2000), enabled TINYINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_webhook ("
                + "webhook_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "url VARCHAR(500), secret VARCHAR(100), events VARCHAR(200),"
                + "enabled TINYINT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_webhook_log ("
                + "log_id BIGINT AUTO_INCREMENT PRIMARY KEY, webhook_id BIGINT,"
                + "event VARCHAR(30), payload VARCHAR(2000), status VARCHAR(10),"
                + "retry_count INT, last_error VARCHAR(500), del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_field ("
                + "field_id BIGINT AUTO_INCREMENT PRIMARY KEY, field_key VARCHAR(50),"
                + "name VARCHAR(100), field_type VARCHAR(20), description VARCHAR(500),"
                + "enabled TINYINT, del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), release_date DATE, description VARCHAR(2000),"
                + "status VARCHAR(20), released_at DATETIME, notes_md MEDIUMTEXT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"jira_webhook_log", "jira_webhook", "jira_automation_rule",
                    "jira_change_history", "jira_version", "jira_watcher", "jira_issue", "jira_project_member",
                    "jira_field", "jira_notification", "sys_user", "jira_label", "jira_component",
                    "jira_epic", "jira_status", "jira_issue_type", "jira_sprint", "jira_project",
                    "work_task"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
        seedBase();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 组装服务链路 ====================

    /** 报表服务（真实 Mapper；项目可见性/可写校验走 mock 放行） */
    JiraReportServiceImpl reportService() {
        return new JiraReportServiceImpl(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraChangeHistoryMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraStatusMapper.class),
                projectService());
    }

    /** JQL 搜索服务（导出 JQL 路径复用） */
    IJiraSearchService searchService() {
        return new JiraSearchServiceImpl(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraFieldMapper.class),
                session.getMapper(JiraLabelMapper.class));
    }

    /** 导入导出服务（依赖完整 Issue 创建链路） */
    JiraIssueTransferServiceImpl transferService() {
        return new JiraIssueTransferServiceImpl(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraIssueTypeMapper.class),
                session.getMapper(JiraLabelMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraVersionMapper.class),
                userService(),
                projectService(),
                searchService(),
                buildIssueService());
    }

    /** 完整 IssueService 创建链路（编号/默认值/关注/通知/自动化触发），mock 外围协作服务 */
    IJiraIssueService buildIssueService() {
        IJiraProjectService projectService = projectService();
        IJiraFieldService fieldService = Mockito.mock(IJiraFieldService.class);
        IJiraWatcherService watcherService = Mockito.mock(IJiraWatcherService.class);
        ISysUserService userService = userService();
        notifyService = buildNotifyService();
        Mockito.when(fieldService.resolveIssueValues(Mockito.any())).thenReturn(List.of());

        JiraChangeHistoryService historyService = new JiraChangeHistoryService(
                session.getMapper(JiraChangeHistoryMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraEpicMapper.class),
                session.getMapper(JiraComponentMapper.class),
                session.getMapper(JiraLabelMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraVersionMapper.class),
                fieldService);
        JiraWebhookService webhookService = new JiraWebhookService(
                session.getMapper(JiraWebhookMapper.class),
                session.getMapper(JiraWebhookLogMapper.class),
                projectService,
                objectMapper,
                Runnable::run);
        JiraAutomationService automationService = new JiraAutomationService(
                session.getMapper(JiraAutomationRuleMapper.class),
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraWatcherMapper.class),
                notifyService,
                historyService,
                webhookService,
                projectService,
                null,
                objectMapper);
        JiraIssueServiceImpl impl = new JiraIssueServiceImpl(
                session.getMapper(JiraProjectMapper.class),
                session.getMapper(JiraIssueTypeMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraEpicMapper.class),
                session.getMapper(JiraComponentMapper.class),
                session.getMapper(JiraLabelMapper.class),
                projectService,
                fieldService,
                userService,
                watcherService,
                notifyService,
                null, // 转迁校验链（updateIssue 专用）：导入路径不触达
                historyService,
                automationService,
                webhookService,
                Mockito.mock(com.aip.platform.jira.service.IJiraVersionService.class),
                new com.aip.platform.jira.work.JiraWorkBridgeService(
                        session.getMapper(JiraIssueMapper.class),
                        session.getMapper(com.aip.platform.work.mapper.WorkTaskMapper.class),
                        projectService,
                        historyService),
                Mockito.mock(com.aip.platform.jira.service.IJiraIssueLinkService.class));
        // ServiceImpl.baseMapper 为 Spring 注入字段，手动构造时反射补齐
        try {
            java.lang.reflect.Field bm = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                    .getDeclaredField("baseMapper");
            bm.setAccessible(true);
            bm.set(impl, session.getMapper(JiraIssueMapper.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        // 延迟把 impl 注回自动化服务（@Lazy 语义手动补齐，与 workflow 基座一致）
        try {
            java.lang.reflect.Field issueField = automationService.getClass().getDeclaredField("issueService");
            issueField.setAccessible(true);
            issueField.set(automationService, impl);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        issueService = impl;
        return impl;
    }

    /** 真实通知服务（邮件服务桩抛异常 → 仅记日志不影响站内） */
    JiraNotifyService buildNotifyService() {
        return new JiraNotifyService(
                session.getMapper(JiraNotificationMapper.class),
                session.getMapper(JiraWatcherMapper.class),
                new MapConfigService(),
                new RecordingMailService());
    }

    /** 项目服务桩：requireProject 返回种子项目，可见性/可写校验放行 */
    IJiraProjectService projectService() {
        if (projectService == null) {
            projectService = Mockito.mock(IJiraProjectService.class);
            JiraProject nrm = new JiraProject();
            nrm.setProjectId(1L);
            nrm.setProjectKey("NRM");
            nrm.setName("需求管理");
            nrm.setStatus("ENABLED");
            Mockito.when(projectService.requireProject(Mockito.any())).thenReturn(nrm);
        }
        return projectService;
    }

    /** 用户服务桩：selectUserList 返回种子 sys_user 行（导入经办人解析用） */
    ISysUserService userService() {
        if (userService == null) {
            userService = Mockito.mock(ISysUserService.class);
            User admin = new User();
            admin.setUserId(1L);
            admin.setUsername("admin");
            admin.setNickname("管理员");
            User zhangwei = new User();
            zhangwei.setUserId(2L);
            zhangwei.setUsername("zhangwei");
            zhangwei.setNickname("张伟");
            User lisi = new User();
            lisi.setUserId(3L);
            lisi.setUsername("lisi");
            lisi.setNickname("李四");
            Mockito.when(userService.selectUserById(Mockito.any())).thenReturn(zhangwei);
            Mockito.when(userService.selectUserList(Mockito.any()))
                    .thenReturn(List.of(admin, zhangwei, lisi));
        }
        return userService;
    }

    // ==================== 种子数据 ====================

    /** 基础数据：项目 NRM + 状态 + 类型 + 三用户 */
    void seedBase() {
        exec("INSERT INTO jira_project (project_id, project_key, name, status, issue_seq, del_flag) VALUES "
                + "(1, 'NRM', '需求管理', 'ENABLED', 0, 0)");
        exec("INSERT INTO jira_status (status_id, project_id, name, category, sort, del_flag) VALUES "
                + "(11, 1, '待办', 'TODO', 1, 0), (12, 1, '进行中', 'DOING', 2, 0), (13, 1, '完成', 'DONE', 3, 0)");
        exec("INSERT INTO jira_issue_type (type_id, project_id, name, enabled, del_flag) VALUES "
                + "(31, 1, '故事', 1, 0), (32, 1, '缺陷', 1, 0)");
        exec("INSERT INTO sys_user (user_id, username, nickname, email, del_flag) VALUES "
                + "(1, 'admin', '管理员', 'admin@test.local', 0),"
                + "(2, 'zhangwei', '张伟', 'zhangwei@test.local', 0),"
                + "(3, 'lisi', '李四', 'lisi@test.local', 0)");
    }

    // ==================== 工具 ====================

    void exec(String sql) {
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute(sql);
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    String queryValue(String sql) {
        try (Statement st = dataSource.getConnection().createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    long count(String sql) {
        try (Statement st = dataSource.getConnection().createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0;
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

    /** 邮件服务桩：模拟未配置 SMTP（发送即抛业务异常），由通知服务捕获记日志 */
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
