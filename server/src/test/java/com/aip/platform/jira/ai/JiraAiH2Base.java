package com.aip.platform.jira.ai;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraCommentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.mapper.JiraWorklogMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmCallLog;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.llm.service.ILlmModelService;
import com.aip.platform.security.LoginUser;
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
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 辅助任务组（11.x）H2 集成测试基座
 *
 * <p>与 report/collab 基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper + 审计填充 +
 * SecurityContext 模拟登录。LlmClient 用 {@link RecordingLlmClient} 桩替代：
 * 覆写传输层入口 {@code chat(LlmModel, List, ...)}（保留真实 getOrLoadModel 降级链路），
 * 记录每次调用的提示词/业务类型/单号，并按真实 recordLog 字段语义写入 llm_call_log 桩列表。</p>
 */
public abstract class JiraAiH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;
    static ObjectMapper objectMapper = new ObjectMapper();

    SqlSession session;
    RecordingLlmClient llmClient;
    ILlmModelService modelService;
    IJiraProjectService projectService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_ai;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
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
                JiraStatusMapper.class, JiraProjectMapper.class, JiraSprintMapper.class,
                JiraVersionMapper.class, JiraCommentMapper.class, JiraChangeHistoryMapper.class,
                JiraWorklogMapper.class)) {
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
        st.execute("CREATE TABLE IF NOT EXISTS jira_comment ("
                + "comment_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "content MEDIUMTEXT, mentions VARCHAR(200), edited_flag TINYINT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_change_history ("
                + "history_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "field_name VARCHAR(50), old_value VARCHAR(2000), new_value VARCHAR(2000),"
                + "operator VARCHAR(64), source VARCHAR(20), del_flag TINYINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS jira_worklog ("
                + "worklog_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT,"
                + "work_date DATE, hours_spent DECIMAL(6,1), remaining_after DECIMAL(6,1),"
                + "note VARCHAR(1000), synced_work_log_id BIGINT, sync_flag TINYINT,"
                + "del_flag TINYINT, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"jira_worklog", "jira_change_history", "jira_comment",
                    "jira_version", "jira_sprint", "jira_issue", "jira_project_member",
                    "sys_user", "jira_component", "jira_epic", "jira_status", "jira_issue_type",
                    "jira_project"}) {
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

    // ==================== 组装服务 ====================

    /** 被测服务：LlmClient 为记录桩（每次测试重建，避免桩串扰） */
    JiraAiService aiService() {
        modelService = Mockito.mock(ILlmModelService.class);
        Mockito.when(modelService.selectDefaultModel()).thenReturn(stubModel());
        llmClient = new RecordingLlmClient(modelService);
        return new JiraAiService(
                llmClient,
                objectMapper,
                session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraIssueTypeMapper.class),
                session.getMapper(JiraCommentMapper.class),
                session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraVersionMapper.class),
                session.getMapper(JiraChangeHistoryMapper.class),
                session.getMapper(JiraWorklogMapper.class),
                projectService());
    }

    /** 默认聊天模型桩（启用的 chat 模型） */
    private static LlmModel stubModel() {
        LlmModel model = new LlmModel();
        model.setModelId(9L);
        model.setModelName("桩模型");
        model.setStatus(0);
        return model;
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
                + "(2, 'zhangwei', '张伟', 'zhangwei@test.local', 0)");
    }

    /** 插入一条 Issue（编号 NRM-{issueId}） */
    void seedIssue(long issueId, long statusId, long typeId, String title, String description) {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title, "
                        + "description, reporter_id, priority, del_flag) VALUES "
                        + "(" + issueId + ", 'NRM-" + issueId + "', 1, " + typeId + ", " + statusId + ", '"
                        + title.replace("'", "''") + "', "
                        + (description == null ? "NULL" : "'" + description.replace("'", "''") + "'")
                        + ", 1, 'MEDIUM', 0)");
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

    /**
     * LlmClient 记录桩：覆写传输层入口 {@code chat(LlmModel, List, ...)}
     * （真实 7 参入口先走 getOrLoadModel/buildMessages 再进入这里，故无可用模型的
     * 降级异常与真实链路一致）；按真实 recordLog 字段语义写 llm_call_log 桩列表。
     */
    static class RecordingLlmClient extends LlmClient {

        /** 一次模型调用（提示词 + 参数 + 业务类型/单号） */
        static final class Call {
            final LlmModel model;
            final List<LlmMessage> messages;
            final Double temperature;
            final Integer maxTokens;
            final String bizType;
            final String bizId;

            Call(LlmModel model, List<LlmMessage> messages, Double temperature,
                 Integer maxTokens, String bizType, String bizId) {
                this.model = model;
                this.messages = messages;
                this.temperature = temperature;
                this.maxTokens = maxTokens;
                this.bizType = bizType;
                this.bizId = bizId;
            }

            /** 用户提示词（最后一条消息；content 兼容多模态数组形态，非字符串时取 toString） */
            String userPrompt() {
                Object content = messages.get(messages.size() - 1).getContent();
                return content == null ? null : String.valueOf(content);
            }
        }

        final List<Call> calls = new ArrayList<>();
        final List<LlmCallLog> logs = new ArrayList<>();

        /** 下次调用的返回（null 时返回 fail） */
        LlmResponse nextResponse;
        /** 下次调用抛出的异常（模拟传输层故障） */
        RuntimeException nextException;

        RecordingLlmClient(ILlmModelService modelService) {
            super(new ObjectMapper(), modelService, null);
        }

        @Override
        public LlmResponse chat(LlmModel model, List<LlmMessage> messages,
                                Double temperature, Integer maxTokens, String bizType, String bizId) {
            calls.add(new Call(model, messages, temperature, maxTokens, bizType, bizId));
            if (nextException != null) {
                recordLog(model, bizType, bizId, null, 1, nextException.getMessage());
                throw nextException;
            }
            LlmResponse response = nextResponse != null
                    ? nextResponse : LlmResponse.fail("模型未返回任何结果（测试桩）");
            recordLog(model, bizType, bizId, response.getContent(),
                    response.isSuccess() ? 0 : 1, response.getErrorMsg());
            return response;
        }

        int callCount() {
            return calls.size();
        }

        String lastUserPrompt() {
            return calls.get(calls.size() - 1).userPrompt();
        }

        /** 模拟真实 recordLog 的 llm_call_log 写入（bizType/bizId/model/状态） */
        private void recordLog(LlmModel model, String bizType, String bizId,
                               String responseBody, int status, String errorMsg) {
            LlmCallLog entry = new LlmCallLog();
            entry.setBizType(bizType);
            entry.setBizId(bizId);
            if (model != null) {
                entry.setModelId(model.getModelId());
                entry.setModelName(model.getModelName());
            }
            entry.setResponseBody(responseBody);
            entry.setStatus(status);
            entry.setErrorMsg(errorMsg);
            entry.setCostMs(0);
            logs.add(entry);
        }
    }
}
