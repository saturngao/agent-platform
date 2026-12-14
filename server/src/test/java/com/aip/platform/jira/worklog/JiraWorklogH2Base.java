package com.aip.platform.jira.worklog;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraWorklogMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraWorklogService;
import com.aip.platform.jira.service.impl.JiraWorklogServiceImpl;
import com.aip.platform.jira.work.JiraWorkBridgeService;
import com.aip.platform.security.LoginUser;
import com.aip.platform.system.service.ISysConfigService;
import com.aip.platform.work.entity.WorkLog;
import com.aip.platform.work.mapper.WorkTaskMapper;
import com.aip.platform.work.service.IWorkLogService;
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
import java.time.LocalDate;
import java.util.List;

/**
 * 工时与 work 桥接任务组（9.x）H2 集成测试基座
 *
 * <p>与 release/agile 基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper + 审计填充 +
 * SecurityContext 模拟登录；{@code IJiraProjectService} 用 Mockito 桩；
 * {@code ISysConfigService} 用内存桩（jira.worklog.sync 开关）；
 * {@code IWorkLogService} 用记录型桩（work 模块零侵入——测试中以接口桩代替真实实现，
 * 桩模拟 MyBatis-Plus 自增主键回填，供 synced_work_log_id 回写断言）。</p>
 */
public abstract class JiraWorklogH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    SqlSession session;
    IJiraProjectService projectService;
    IJiraWorklogService worklogService;
    JiraWorkBridgeService workBridge;
    JiraChangeHistoryService historyService;
    MapConfigService configService;
    RecordingWorkLogService workLogService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_worklog;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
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
        configuration.addMapper(JiraWorklogMapper.class);
        configuration.addMapper(JiraIssueMapper.class);
        configuration.addMapper(JiraChangeHistoryMapper.class);
        configuration.addMapper(WorkTaskMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    private static void createTables(Statement st) throws java.sql.SQLException {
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_sprint ("
                + "sprint_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, name VARCHAR(100),"
                + "goal VARCHAR(500), start_date DATE, end_date DATE, status VARCHAR(20),"
                + "closed_at DATETIME, summary_md MEDIUMTEXT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_worklog ("
                + "worklog_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "work_date DATE, hours_spent DECIMAL(6,1), remaining_after DECIMAL(6,1),"
                + "note VARCHAR(1000), synced_work_log_id BIGINT, sync_flag TINYINT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_change_history ("
                + "history_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "field_name VARCHAR(50), old_value VARCHAR(2000), new_value VARCHAR(2000),"
                + "operator VARCHAR(64), source VARCHAR(20), del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        // work 模块最小表（桥接只读，测试以 work_task 为主）
        st.execute("CREATE TABLE IF NOT EXISTS work_task ("
                + "task_id BIGINT AUTO_INCREMENT PRIMARY KEY, task_title VARCHAR(255),"
                + "task_content MEDIUMTEXT, assignee_id BIGINT, assignee_name VARCHAR(64),"
                + "dept_id BIGINT, assigner_id BIGINT, priority VARCHAR(16), status VARCHAR(16),"
                + "progress INT, start_date DATE, due_date DATE, finish_date DATETIME,"
                + "tags VARCHAR(255), parent_id BIGINT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME)");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"jira_change_history", "jira_worklog", "jira_issue",
                    "jira_sprint", "jira_project_member", "sys_user", "jira_status",
                    "jira_issue_type", "jira_project", "work_task"}) {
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
        configService = new MapConfigService();
        workLogService = new RecordingWorkLogService();
        worklogService = new JiraWorklogServiceImpl(
                session.getMapper(JiraWorklogMapper.class),
                session.getMapper(JiraIssueMapper.class),
                projectService, configService, workLogService);
        historyService = new JiraChangeHistoryService(
                session.getMapper(JiraChangeHistoryMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraComponentMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraLabelMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                Mockito.mock(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                Mockito.mock(com.aip.platform.jira.service.IJiraFieldService.class));
        workBridge = new JiraWorkBridgeService(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(WorkTaskMapper.class),
                projectService, historyService);
        seedBase();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 种子数据 ====================

    /** 基础数据：项目 NRM + 状态 + 类型 + 三用户 */
    void seedBase() {
        exec("INSERT INTO jira_project (project_id, project_key, name, status, del_flag) VALUES "
                + "(1, 'NRM', '需求管理', 'ENABLED', 0)");
        exec("INSERT INTO jira_status (status_id, project_id, name, category, sort, del_flag) VALUES "
                + "(11, 1, '待办', 'TODO', 1, 0), (12, 1, '进行中', 'DOING', 2, 0), (13, 1, '完成', 'DONE', 3, 0)");
        exec("INSERT INTO jira_issue_type (type_id, project_id, name, enabled, del_flag) VALUES "
                + "(31, 1, '故事', 1, 0), (32, 1, '缺陷', 1, 0)");
        exec("INSERT INTO sys_user (user_id, username, nickname, email, del_flag) VALUES "
                + "(1, 'admin', '管理员', 'admin@test.local', 0),"
                + "(2, 'zhangwei', '张伟', 'zhangwei@test.local', 0),"
                + "(3, 'lisi', '李四', 'lisi@test.local', 0)");
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, status, del_flag) VALUES "
                + "(51, 1, 'Sprint 1', 'ACTIVE', 0)");
    }

    /** Issue：NRM-2（lisi 经办，剩余 remaining） */
    void seedIssue(long issueId, String issueNo, Long assigneeId, String assigneeName,
                   String estimate, String remaining, Long sprintId) {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                + " title, assignee_id, assignee_name, reporter_id, priority, estimate_hours,"
                + " remaining_hours, sprint_id, del_flag) VALUES (" + issueId + ", '" + issueNo
                + "', 1, 32, 11, '" + issueNo + " 标题', " + (assigneeId == null ? "NULL" : assigneeId)
                + ", " + (assigneeName == null ? "NULL" : "'" + assigneeName + "'")
                + ", 1, 'MEDIUM', " + estimate + ", " + remaining
                + ", " + (sprintId == null ? "NULL" : sprintId) + ", 0)");
    }

    /** work_task 桩数据 */
    void seedWorkTask(long taskId, String title, String status, String assigneeName) {
        exec("INSERT INTO work_task (task_id, task_title, status, assignee_name, progress, del_flag) "
                + "VALUES (" + taskId + ", '" + title + "', '" + status + "', '"
                + assigneeName + "', 40, 0)");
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
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        } catch (java.sql.SQLException e) {
            throw new RuntimeException(e);
        }
    }

    long count(String sql) {
        try (Statement st = dataSource.getConnection().createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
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

    /** 内存版系统参数服务（jira.worklog.sync 开关存取） */
    static class MapConfigService implements ISysConfigService {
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

    /**
     * 记录型 work 日志桩：记录 insertLog 调用并模拟自增主键回填
     * （真实 IWorkLogService#insertLog 经 MyBatis-Plus 会回填 log_id 供桥接回写）
     */
    static class RecordingWorkLogService implements IWorkLogService {
        final List<WorkLog> inserted = new java.util.concurrent.CopyOnWriteArrayList<>();
        long nextId = 1000L;

        @Override
        public int insertLog(WorkLog log) {
            log.setLogId(nextId++);
            inserted.add(log);
            return 1;
        }

        @Override
        public com.aip.platform.common.PageResult<WorkLog> selectPage(
                com.aip.platform.common.PageQuery query, WorkLog log) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public WorkLog selectById(Long logId) {
            return inserted.stream().filter(l -> l.getLogId().equals(logId)).findFirst().orElse(null);
        }

        @Override
        public int updateLog(WorkLog log) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public int deleteLogs(List<Long> logIds) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public com.aip.platform.common.PageResult<WorkLog> selectMyPage(
                com.aip.platform.common.PageQuery query, WorkLog log) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public List<WorkLog> selectByRange(String begin, String end, Long userId) {
            throw new UnsupportedOperationException("测试桩不支持");
        }

        @Override
        public List<java.util.Map<String, Object>> selectDateTrend(int days) {
            throw new UnsupportedOperationException("测试桩不支持");
        }
    }

    LocalDate today() {
        return LocalDate.now();
    }
}
