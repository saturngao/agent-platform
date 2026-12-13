package com.aip.platform.jira.service;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraBoardColumnMapper;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraFieldBindingMapper;
import com.aip.platform.jira.mapper.JiraIssueLinkMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraTransitionMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.service.impl.JiraComponentServiceImpl;
import com.aip.platform.jira.service.impl.JiraEpicServiceImpl;
import com.aip.platform.jira.service.impl.JiraIssueLinkServiceImpl;
import com.aip.platform.jira.service.impl.JiraIssueTypeServiceImpl;
import com.aip.platform.jira.service.impl.JiraLabelServiceImpl;
import com.aip.platform.jira.service.impl.JiraStatusServiceImpl;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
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
import com.aip.platform.security.LoginUser;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

/**
 * 维护入口补齐（验收缺口 G1-G6）H2 集成测试基座
 *
 * <p>与其他任务组基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper + 审计填充 +
 * SecurityContext 模拟登录。覆盖 Epic/标签/组件/类型/状态 CRUD 与 Issue 关联，
 * 项目可见性/可写校验走 mock 放行（数据权限由 Issue 查询链路真实执行）。</p>
 */
public abstract class JiraMaintenanceH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    SqlSession session;
    IJiraProjectService projectService;
    ISysUserService userService;
    IJiraEpicService epicService;
    IJiraLabelService labelService;
    IJiraComponentService componentService;
    IJiraIssueTypeService typeService;
    IJiraStatusService statusService;
    IJiraIssueLinkService linkService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_maint;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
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
        for (Class<?> mapper : List.of(JiraProjectMapper.class, JiraIssueTypeMapper.class,
                JiraStatusMapper.class, JiraEpicMapper.class, JiraComponentMapper.class,
                JiraLabelMapper.class, JiraIssueMapper.class, JiraIssueLinkMapper.class,
                JiraFieldBindingMapper.class, JiraTransitionMapper.class, JiraBoardColumnMapper.class,
                JiraChangeHistoryMapper.class, JiraSprintMapper.class, JiraVersionMapper.class)) {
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_project_member ("
                + "member_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, user_id BIGINT,"
                + "role VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_label ("
                + "label_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT, name VARCHAR(100),"
                + "color VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_issue_link ("
                + "link_id BIGINT AUTO_INCREMENT PRIMARY KEY, from_issue_id BIGINT,"
                + "to_issue_id BIGINT, link_type VARCHAR(20), del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500),"
                + "CONSTRAINT uk_link_test UNIQUE (from_issue_id, to_issue_id, link_type))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_field_binding ("
                + "binding_id BIGINT AUTO_INCREMENT PRIMARY KEY, field_id BIGINT,"
                + "project_id BIGINT, issue_type_id BIGINT, required TINYINT,"
                + "default_value VARCHAR(500), del_flag TINYINT, create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_transition ("
                + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "from_status_id BIGINT, to_status_id BIGINT, name VARCHAR(100),"
                + "allowed_roles VARCHAR(200), condition_expr VARCHAR(500), required_fields VARCHAR(500),"
                + "workflow_def_id BIGINT, sort INT, del_flag TINYINT, create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_board_column ("
                + "column_id BIGINT AUTO_INCREMENT PRIMARY KEY, board_id BIGINT,"
                + "status_id BIGINT, name VARCHAR(50), wip_limit INT, sort INT, del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_change_history ("
                + "history_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "field_name VARCHAR(50), old_value VARCHAR(2000), new_value VARCHAR(2000),"
                + "operator VARCHAR(64), source VARCHAR(20), del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_sprint ("
                + "sprint_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), goal VARCHAR(1000), start_date DATE, end_date DATE,"
                + "status VARCHAR(20), closed_at DATETIME, summary_md MEDIUMTEXT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "name VARCHAR(100), release_date DATE, description VARCHAR(2000),"
                + "status VARCHAR(20), released_at DATETIME, notes_md MEDIUMTEXT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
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
            for (String table : new String[]{"jira_board_column", "jira_transition", "jira_field_binding",
                    "jira_issue_link", "jira_issue", "jira_label", "jira_component", "jira_epic",
                    "jira_status", "jira_issue_type", "jira_project_member", "jira_project",
                    "jira_change_history", "jira_sprint", "jira_version", "sys_user"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
        seedBase();
        buildServices();
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 组装服务链路 ====================

    void buildServices() {
        projectService = Mockito.mock(IJiraProjectService.class);
        Mockito.when(projectService.requireProject(Mockito.any())).thenAnswer(inv -> {
            Long projectId = (Long) inv.getArgument(0);
            JiraProject p = new JiraProject();
            p.setProjectId(projectId);
            p.setProjectKey(projectId == 1L ? "NRM" : "P" + projectId);
            p.setName("项目" + projectId);
            p.setStatus("ENABLED");
            return p;
        });
        // 可见性/可写校验放行（数据权限由 Issue 查询链路真实执行）

        userService = Mockito.mock(ISysUserService.class);
        User zhangwei = new User();
        zhangwei.setUserId(2L);
        zhangwei.setUsername("zhangwei");
        zhangwei.setNickname("张伟");
        Mockito.when(userService.selectUserById(2L)).thenReturn(zhangwei);

        JiraChangeHistoryService historyService = new JiraChangeHistoryService(
                session.getMapper(JiraChangeHistoryMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraEpicMapper.class),
                session.getMapper(JiraComponentMapper.class),
                session.getMapper(JiraLabelMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraVersionMapper.class),
                Mockito.mock(IJiraFieldService.class));

        epicService = wire(new JiraEpicServiceImpl(
                session.getMapper(JiraIssueMapper.class), projectService), JiraEpicMapper.class);
        labelService = wire(new JiraLabelServiceImpl(
                session.getMapper(JiraIssueMapper.class), projectService), JiraLabelMapper.class);
        componentService = wire(new JiraComponentServiceImpl(
                session.getMapper(JiraIssueMapper.class), projectService, userService), JiraComponentMapper.class);
        typeService = wire(new JiraIssueTypeServiceImpl(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraFieldBindingMapper.class), projectService), JiraIssueTypeMapper.class);
        statusService = wire(new JiraStatusServiceImpl(
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraTransitionMapper.class),
                session.getMapper(JiraBoardColumnMapper.class), projectService), JiraStatusMapper.class);
        linkService = wire(new JiraIssueLinkServiceImpl(
                session.getMapper(JiraIssueMapper.class), projectService, historyService), JiraIssueLinkMapper.class);
    }

    /** ServiceImpl.baseMapper 为 Spring 注入字段，手动构造时反射补齐 */
    <T extends com.baomidou.mybatisplus.extension.service.impl.ServiceImpl<?, ?>> T wire(T impl, Class<?> mapperClass) {
        try {
            java.lang.reflect.Field bm = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                    .getDeclaredField("baseMapper");
            bm.setAccessible(true);
            bm.set(impl, session.getMapper(mapperClass));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return impl;
    }

    // ==================== 种子数据 ====================

    /** 基础数据：两个项目 + 状态 + 类型 + 三张 Issue */
    void seedBase() {
        exec("INSERT INTO jira_project (project_id, project_key, name, status, issue_seq, del_flag) VALUES "
                + "(1, 'NRM', '需求管理', 'ENABLED', 3, 0), (2, 'RPT', '报表中心', 'ENABLED', 1, 0)");
        exec("INSERT INTO jira_status (status_id, project_id, name, category, sort, del_flag) VALUES "
                + "(11, 1, '待办', 'TODO', 1, 0), (12, 1, '进行中', 'DOING', 2, 0), (13, 1, '完成', 'DONE', 3, 0)");
        exec("INSERT INTO jira_issue_type (type_id, project_id, name, enabled, enable_subtask, sort, del_flag) VALUES "
                + "(31, 1, '故事', 1, 1, 1, 0), (32, 1, '缺陷', 1, 1, 2, 0)");
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title, "
                + "parent_id, del_flag, label_ids) VALUES "
                + "(101, 'NRM-1', 1, 31, 11, '登录页 500', 0, 0, '1,2'),"
                + "(102, 'NRM-2', 1, 31, 12, '首页白屏', 0, 0, NULL),"
                + "(201, 'RPT-1', 2, 31, 11, '报表导出慢', 0, 0, NULL)");
        exec("INSERT INTO jira_label (label_id, project_id, name, del_flag) VALUES "
                + "(1, 1, '后端', 0), (2, 1, '前端', 0)");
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
}
