package com.aip.platform.jira.workflow;

import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraWatcherService;
import com.aip.platform.jira.service.impl.JiraIssueServiceImpl;
import com.aip.platform.jira.automation.JiraAutomationService;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.automation.JiraTransitionService;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.mapper.JiraAutomationRuleMapper;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraProjectMemberMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraTransitionMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.mapper.JiraWebhookLogMapper;
import com.aip.platform.jira.mapper.JiraWebhookMapper;
import com.aip.platform.security.LoginUser;
import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.system.service.ISysUserService;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 状态流转与自动化任务组（7.x）H2 集成测试基座
 *
 * <p>与 agile/collab 基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper + 审计填充 +
 * SecurityContext 模拟登录。构造完整 {@link JiraIssueServiceImpl} 更新链路
 * （转迁校验 / 变更历史 / 自动化 / webhook），WorkflowEngine 用真实引擎 + start/end 执行器。</p>
 */
public abstract class JiraWorkflowH2Base {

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
    JiraAutomationService automationService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_workflow;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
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
                JiraLabelMapper.class, JiraProjectMapper.class, JiraProjectMemberMapper.class,
                JiraSprintMapper.class, JiraWatcherMapper.class, JiraTransitionMapper.class,
                JiraChangeHistoryMapper.class, JiraAutomationRuleMapper.class,
                com.aip.platform.jira.mapper.JiraVersionMapper.class,
                JiraWebhookMapper.class, JiraWebhookLogMapper.class, JiraFieldMapper.class,
                com.aip.platform.jira.mapper.JiraNotificationMapper.class,
                WfDefinitionMapper.class, WfInstanceMapper.class, WfNodeRunMapper.class,
                com.aip.platform.workflow.mapper.WfDefinitionVersionMapper.class,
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
        // work 模块最小表（任务组 9：JiraWorkBridgeService 只读关联用）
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_transition ("
                + "transition_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                + "from_status_id BIGINT, to_status_id BIGINT, name VARCHAR(100),"
                + "allowed_roles VARCHAR(200), condition_expr VARCHAR(500),"
                + "required_fields VARCHAR(500), workflow_def_id BIGINT, sort INT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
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
        // 工作流引擎三表（转迁触发工作流验证；低代码升级后的列结构）
        st.execute("CREATE TABLE IF NOT EXISTS wf_definition ("
                + "def_id BIGINT AUTO_INCREMENT PRIMARY KEY, def_code VARCHAR(64),"
                + "def_name VARCHAR(128), category VARCHAR(64), icon VARCHAR(128),"
                + "description VARCHAR(500), graph_json MEDIUMTEXT, input_schema TEXT,"
                + "version INT, status TINYINT, published TINYINT, published_version INT,"
                + "store_listed TINYINT, audit_status VARCHAR(16),"
                + "use_count INT, last_used_time DATETIME, audit_reject_reason VARCHAR(500),"
                + "dept_id BIGINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS wf_instance ("
                + "instance_id BIGINT AUTO_INCREMENT PRIMARY KEY, def_id BIGINT,"
                + "def_code VARCHAR(64), def_version INT, biz_no VARCHAR(64), parent_run_id BIGINT,"
                + "input_data TEXT, output_data MEDIUMTEXT, variables MEDIUMTEXT, status VARCHAR(16),"
                + "error_msg VARCHAR(2000), cancel_flag TINYINT, trigger_type VARCHAR(16), cost_ms INT,"
                + "token_total INT, start_time DATETIME, end_time DATETIME,"
                + "user_id BIGINT, username VARCHAR(64), create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS wf_node_run ("
                + "run_id BIGINT AUTO_INCREMENT PRIMARY KEY, instance_id BIGINT,"
                + "node_id VARCHAR(64), node_name VARCHAR(128), node_type VARCHAR(32),"
                + "input_data MEDIUMTEXT, output_data MEDIUMTEXT, branch_taken VARCHAR(64),"
                + "error_policy VARCHAR(16), status VARCHAR(16), error_msg VARCHAR(2000),"
                + "model_id BIGINT, tokens INT, retry_count INT, cost_ms INT,"
                + "iteration INT, seq_no INT, start_time DATETIME, end_time DATETIME)");
        // 版本快照表（低代码升级 3.x：转迁触发走已发布快照）
        st.execute("CREATE TABLE IF NOT EXISTS wf_definition_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, def_id BIGINT, version INT,"
                + "graph_json MEDIUMTEXT, input_schema TEXT, skill_ids_json VARCHAR(512),"
                + "change_log VARCHAR(500), publish_by VARCHAR(64), publish_time DATETIME,"
                + "create_time DATETIME)");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"wf_node_run", "wf_instance", "wf_definition_version",
                    "wf_definition",
                    "jira_webhook_log", "jira_webhook", "jira_automation_rule", "jira_change_history",
                    "jira_version", "jira_transition", "jira_watcher", "jira_issue", "jira_project_member",
                    "jira_field", "jira_notification", "sys_user", "jira_label", "jira_component",
                    "jira_epic", "jira_status", "jira_issue_type", "jira_project", "work_task"}) {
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

    // ==================== 组装完整更新链路 ====================

    /** 完整 IssueService（含转迁校验/历史/自动化/webhook 挂钩），mock 外围协作服务 */
    IJiraIssueService buildIssueService() {
        projectService = Mockito.mock(IJiraProjectService.class);
        fieldService = Mockito.mock(IJiraFieldService.class);
        watcherService = Mockito.mock(IJiraWatcherService.class);
        userService = Mockito.mock(ISysUserService.class);
        notifyService = buildNotifyService();
        Mockito.when(fieldService.resolveIssueValues(Mockito.any())).thenReturn(List.of());
        Mockito.when(projectService.requireProject(Mockito.any())).thenReturn(nrmProject());
        // 经办人存在性校验：selectUserById 返回张伟（id=2）
        com.aip.platform.system.entity.User assignee = new com.aip.platform.system.entity.User();
        assignee.setUserId(2L);
        assignee.setUsername("zhangwei");
        assignee.setNickname("张伟");
        Mockito.when(userService.selectUserById(Mockito.any())).thenReturn(assignee);

        JiraNotifyService notify = notifyService;
        JiraTransitionService transitionService = new JiraTransitionService(
                session.getMapper(JiraTransitionMapper.class),
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraFieldMapper.class),
                session.getMapper(JiraProjectMemberMapper.class),
                session.getMapper(JiraWatcherMapper.class),
                notify,
                projectService,
                fieldService,
                session.getMapper(WfDefinitionMapper.class),
                buildWorkflowEngine(),
                session.getMapper(WfInstanceMapper.class),
                buildSnapshotResolver());
        JiraChangeHistoryService historyService = new JiraChangeHistoryService(
                session.getMapper(JiraChangeHistoryMapper.class),
                session.getMapper(JiraStatusMapper.class),
                session.getMapper(JiraEpicMapper.class),
                session.getMapper(JiraComponentMapper.class),
                session.getMapper(JiraLabelMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                fieldService);
        JiraWebhookService webhookService = new JiraWebhookService(
                session.getMapper(JiraWebhookMapper.class),
                session.getMapper(JiraWebhookLogMapper.class),
                projectService,
                objectMapper,
                Runnable::run);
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
                notify,
                transitionService,
                historyService,
                new JiraAutomationService(
                        session.getMapper(JiraAutomationRuleMapper.class),
                        session.getMapper(JiraIssueMapper.class),
                        session.getMapper(JiraStatusMapper.class),
                        session.getMapper(JiraWatcherMapper.class),
                        notify,
                historyService,
                webhookService,
                projectService,
                null,
                objectMapper),
                webhookService,
                Mockito.mock(com.aip.platform.jira.service.IJiraVersionService.class),
                // work 桥接用真实实现（只读 WorkTaskMapper；测试桩环境下 Mockito 无法内联 mock 具体类）
                new com.aip.platform.jira.work.JiraWorkBridgeService(
                        session.getMapper(JiraIssueMapper.class),
                        session.getMapper(com.aip.platform.work.mapper.WorkTaskMapper.class),
                        projectService,
                        historyService),
                // Issue 间关联（维护入口测试单独覆盖；此链路 mock 放行）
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
        // 延迟把 impl 注回自动化服务（@Lazy 语义手动补齐）
        try {
            java.lang.reflect.Field f = impl.getClass().getDeclaredField("automationService");
            f.setAccessible(true);
            Object raw = f.get(impl);
            java.lang.reflect.Field issueField = raw.getClass().getDeclaredField("issueService");
            issueField.setAccessible(true);
            issueField.set(raw, impl);
            automationService = (JiraAutomationService) raw;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        issueService = impl;
        return impl;
    }

    /** 真实工作流引擎（start → end 两节点可完整跑完，图调度版） */
    WorkflowEngine buildWorkflowEngine() {
        return new WorkflowEngine(objectMapper,
                List.of(new StartExecutor(), new EndExecutor()),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run,
                new com.aip.platform.workflow.engine.GraphSchedulerRegistry(),
                new com.aip.platform.workflow.engine.WorkflowEventBus(),
                0L, 0, 1000L);
    }

    /** 真实快照解析器（转迁触发走已发布快照） */
    com.aip.platform.workflow.snapshot.SnapshotResolver buildSnapshotResolver() {
        return new com.aip.platform.workflow.snapshot.SnapshotResolver(
                session.getMapper(WfDefinitionMapper.class),
                session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionVersionMapper.class),
                Mockito.mock(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                Mockito.mock(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                objectMapper);
    }

    /** 真实通知服务（真实 Mapper；邮件服务桩抛异常 → 仅记日志不影响站内） */
    JiraNotifyService buildNotifyService() {
        return new JiraNotifyService(
                session.getMapper(com.aip.platform.jira.mapper.JiraNotificationMapper.class),
                session.getMapper(JiraWatcherMapper.class),
                new MapConfigService(),
                new RecordingMailService());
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

    // ==================== 种子数据 ====================

    /** 项目 NRM + 状态（11 待办/12 进行中/13 完成）+ 类型 + 三用户 + zhangwei 管理员成员 */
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

    /** 未指派的 Issue NRM-1（待办，MEDIUM），id=101 */
    void seedIssue() {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, assignee_name, reporter_id, priority, backlog_rank, del_flag) VALUES"
                + " (101, 'NRM-1', 1, 31, 11, '登录页 500 报错', NULL, NULL, 1, 'MEDIUM', 1000.0, 0)");
    }

    /** 指派给张伟的 Issue NRM-2（待办，HIGH），id=102 */
    void seedAssignedIssue() {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, assignee_name, reporter_id, priority, backlog_rank, del_flag) VALUES"
                + " (102, 'NRM-2', 1, 31, 11, '标签边界用例', 2, '张伟', 1, 'HIGH', 2000.0, 0)");
    }

    void exec(String sql) {
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute(sql);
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

    /** 查单值（例如查某个字段值） */
    String queryValue(String sql) {
        try (Statement st = dataSource.getConnection().createStatement();
             java.sql.ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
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

    /** 基础数据中的项目（mock requireProject 返回用） */
    JiraProject nrmProject() {
        JiraProject project = new JiraProject();
        project.setProjectId(1L);
        project.setProjectKey("NRM");
        project.setName("需求管理");
        project.setStatus("ENABLED");
        return project;
    }

    /** 补丁：更新 Issue（指定来源） */
    JiraIssue patch(Long issueId, String source) {
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issueId);
        patch.setChangeSource(source);
        return patch;
    }
}
