package com.aip.platform.workflow;

import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.security.LoginUser;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.agent.mapper.AgentDefinitionVersionMapper;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.aip.platform.publish.mapper.ApiKeyMapper;
import com.aip.platform.publish.mapper.ApiCallLogMapper;
import com.aip.platform.publish.mapper.AppFavoriteMapper;
import com.aip.platform.llm.mapper.LlmModelMapper;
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
 * 低代码 Agent 平台升级（workflow / agent / tools / publish）H2 集成测试基座
 *
 * <p>与 jira 系列基座同模式：H2 内存库（MODE=MySQL）+ 真实 Mapper +
 * 审计填充 + SecurityContext 模拟登录。建表语句与
 * {@code sql/lowcode-upgrade.sql} + 既有表结构保持一致，
 * 供任务组 2-11 的引擎 / 快照 / 工具 / 智能体 / 发布测试继承。</p>
 */
public abstract class LowcodeH2Base {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    SqlSession session;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:lowcode;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            createWorkflowTables(st);
            createAgentTables(st);
            createToolTables(st);
            createPublishTables(st);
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
        for (Class<?> mapper : List.of(
                WfDefinitionMapper.class, WfDefinitionVersionMapper.class,
                WfInstanceMapper.class, WfNodeRunMapper.class, WfQuestionMapper.class,
                AgentDefinitionMapper.class, AgentDefinitionVersionMapper.class,
                AgentConversationMapper.class, AgentMessageMapper.class,
                ToolDefinitionMapper.class,
                ApiKeyMapper.class, ApiCallLogMapper.class, AppFavoriteMapper.class,
                LlmModelMapper.class, com.aip.platform.llm.mapper.LlmCallLogMapper.class)) {
            configuration.addMapper((Class<? extends org.apache.ibatis.annotations.Mapper>) (Class<?>) mapper);
        }
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    private static void createWorkflowTables(Statement st) throws java.sql.SQLException {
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
        st.execute("CREATE TABLE IF NOT EXISTS wf_definition_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, def_id BIGINT, version INT,"
                + "graph_json MEDIUMTEXT, input_schema TEXT, skill_ids_json VARCHAR(512),"
                + "change_log VARCHAR(500), publish_by VARCHAR(64), publish_time DATETIME,"
                + "create_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS wf_instance ("
                + "instance_id BIGINT AUTO_INCREMENT PRIMARY KEY, def_id BIGINT,"
                + "def_code VARCHAR(64), def_version INT, biz_no VARCHAR(64), parent_run_id BIGINT,"
                + "input_data TEXT, output_data MEDIUMTEXT, variables MEDIUMTEXT,"
                + "status VARCHAR(16), error_msg VARCHAR(2000), cancel_flag TINYINT,"
                + "trigger_type VARCHAR(16), cost_ms INT, token_total INT,"
                + "start_time DATETIME, end_time DATETIME,"
                + "user_id BIGINT, username VARCHAR(64), create_by VARCHAR(64),"
                + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS wf_node_run ("
                + "run_id BIGINT AUTO_INCREMENT PRIMARY KEY, instance_id BIGINT,"
                + "node_id VARCHAR(64), node_name VARCHAR(128), node_type VARCHAR(32),"
                + "input_data MEDIUMTEXT, output_data MEDIUMTEXT, branch_taken VARCHAR(64),"
                + "error_policy VARCHAR(16), status VARCHAR(16), error_msg VARCHAR(2000),"
                + "model_id BIGINT, tokens INT, retry_count INT, cost_ms INT,"
                + "iteration INT, seq_no INT, start_time DATETIME, end_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS wf_question ("
                + "question_id BIGINT AUTO_INCREMENT PRIMARY KEY, instance_id BIGINT,"
                + "node_id VARCHAR(64), question TEXT, answer TEXT,"
                + "status VARCHAR(16), create_time DATETIME, answer_time DATETIME,"
                + "answer_by VARCHAR(64))");
    }

    private static void createAgentTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS agent_definition ("
                + "agent_id BIGINT AUTO_INCREMENT PRIMARY KEY, agent_code VARCHAR(64),"
                + "agent_name VARCHAR(128), avatar VARCHAR(512), category VARCHAR(64),"
                + "mode VARCHAR(16), workflow_id BIGINT, model_id BIGINT,"
                + "system_prompt MEDIUMTEXT, prologue VARCHAR(1000), temperature DOUBLE,"
                + "max_tokens INT, tools_json VARCHAR(1000), knowledge_ids VARCHAR(500),"
                + "variables VARCHAR(2000), status TINYINT, published_version INT,"
                + "store_listed TINYINT, audit_status VARCHAR(16), use_count INT,"
                + "last_used_time DATETIME, audit_reject_reason VARCHAR(500), dept_id BIGINT,"
                + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                + "update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS agent_definition_version ("
                + "version_id BIGINT AUTO_INCREMENT PRIMARY KEY, agent_id BIGINT, version INT,"
                + "config_json MEDIUMTEXT, change_log VARCHAR(500), publish_by VARCHAR(64),"
                + "publish_time DATETIME, create_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS agent_conversation ("
                + "conv_id BIGINT AUTO_INCREMENT PRIMARY KEY, agent_id BIGINT, user_id BIGINT,"
                + "title VARCHAR(200), summary VARCHAR(1000), variables_json TEXT,"
                + "mode VARCHAR(16), message_count INT, status TINYINT,"
                + "create_time DATETIME, update_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS agent_message ("
                + "msg_id BIGINT AUTO_INCREMENT PRIMARY KEY, conv_id BIGINT, role VARCHAR(16),"
                + "content MEDIUMTEXT, tool_calls_json MEDIUMTEXT, tool_results_json MEDIUMTEXT,"
                + "tokens INT, model_name VARCHAR(128), cost_ms INT, status TINYINT,"
                + "error_msg VARCHAR(2000), create_time DATETIME)");
    }

    private static void createToolTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS tool_definition ("
                + "tool_id BIGINT AUTO_INCREMENT PRIMARY KEY, tool_code VARCHAR(64),"
                + "tool_name VARCHAR(128), tool_type VARCHAR(32), description VARCHAR(500),"
                + "icon VARCHAR(128), input_schema TEXT, output_desc VARCHAR(500),"
                + "ref_id BIGINT, config_json MEDIUMTEXT, dept_id BIGINT, status TINYINT,"
                + "del_flag TINYINT NOT NULL DEFAULT 0, create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
    }

    private static void createPublishTables(Statement st) throws java.sql.SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS api_key ("
                + "key_id BIGINT AUTO_INCREMENT PRIMARY KEY, key_hash VARCHAR(64),"
                + "key_prefix VARCHAR(12), biz_type VARCHAR(16), biz_id BIGINT,"
                + "name VARCHAR(128), expire_time DATETIME, rate_limit_pm INT,"
                + "status TINYINT, last_used_time DATETIME, create_by VARCHAR(64),"
                + "create_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS api_call_log ("
                + "log_id BIGINT AUTO_INCREMENT PRIMARY KEY, key_id BIGINT,"
                + "biz_type VARCHAR(16), biz_id BIGINT, request_summary TEXT,"
                + "status_code INT, cost_ms INT, error_msg VARCHAR(1000), create_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS app_favorite ("
                + "fav_id BIGINT AUTO_INCREMENT PRIMARY KEY, biz_type VARCHAR(16),"
                + "biz_id BIGINT, user_id BIGINT, create_time DATETIME)");
        st.execute("CREATE TABLE IF NOT EXISTS llm_model ("
                + "model_id BIGINT AUTO_INCREMENT PRIMARY KEY, provider_id BIGINT,"
                + "model_code VARCHAR(64), model_name VARCHAR(128), model_type VARCHAR(32),"
                + "endpoint VARCHAR(512), api_key VARCHAR(512), model_name_id VARCHAR(128),"
                + "system_prompt MEDIUMTEXT, temperature DOUBLE, top_p DOUBLE,"
                + "max_tokens INT, timeout_ms INT, rate_limit INT, context_window INT,"
                + "support_stream TINYINT, support_json TINYINT, support_tool TINYINT,"
                + "support_vision TINYINT, is_default TINYINT, status TINYINT,"
                + "last_test_at VARCHAR(64), last_test_msg VARCHAR(500), dept_id BIGINT,"
                + "create_by VARCHAR(64), create_time DATETIME,"
                + "update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
        st.execute("CREATE TABLE IF NOT EXISTS llm_call_log ("
                + "call_id BIGINT AUTO_INCREMENT PRIMARY KEY, biz_type VARCHAR(32) DEFAULT 'unknown',"
                + "biz_id VARCHAR(64), model_id BIGINT, model_name VARCHAR(128),"
                + "request_body MEDIUMTEXT, response_body MEDIUMTEXT,"
                + "prompt_tokens INT DEFAULT 0, completion_tokens INT DEFAULT 0, total_tokens INT DEFAULT 0,"
                + "cost_ms INT DEFAULT 0, status TINYINT DEFAULT 0, error_msg VARCHAR(2000),"
                + "user_id BIGINT, call_time DATETIME)");
    }

    @BeforeEach
    void init() throws Exception {
        session = sqlSessionFactory.openSession(true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"wf_question", "wf_node_run", "wf_instance",
                    "wf_definition_version", "wf_definition",
                    "agent_message", "agent_conversation", "agent_definition_version",
                    "agent_definition", "tool_definition",
                    "api_call_log", "api_key", "app_favorite", "llm_model", "llm_call_log"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 便捷工具 ====================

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
}
