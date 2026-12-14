package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.service.impl.JiraSearchServiceImpl;
import com.aip.platform.security.LoginUser;
import com.aip.platform.system.vo.PageParam;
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
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JQL 搜索 / 快速搜索 H2 集成测试（任务 4.3 / 4.5）
 *
 * <p>H2 内存库 + 真实 Mapper，验证翻译产物 SQL 在 MySQL 方言（H2 MODE=MySQL）下可执行、
 * 组合查询/包含语义/自定义字段 EXISTS/分页/全量、三参数数据权限与快速搜索相关度。</p>
 */
class JiraSearchServiceTest {

    static SqlSessionFactory sqlSessionFactory;
    static DataSource dataSource;

    private JiraSearchServiceImpl service;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_search;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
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
            st.execute("CREATE TABLE IF NOT EXISTS jira_label ("
                    + "label_id BIGINT AUTO_INCREMENT PRIMARY KEY, project_id BIGINT,"
                    + "name VARCHAR(50), color VARCHAR(20), del_flag TINYINT, create_by VARCHAR(64),"
                    + "create_time DATETIME, update_by VARCHAR(64), update_time DATETIME, remark VARCHAR(500))");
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
            st.execute("CREATE TABLE IF NOT EXISTS jira_field ("
                    + "field_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "field_key VARCHAR(50), name VARCHAR(100), field_type VARCHAR(20),"
                    + "description VARCHAR(500), enabled TINYINT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_field_option ("
                    + "option_id BIGINT AUTO_INCREMENT PRIMARY KEY, field_id BIGINT,"
                    + "project_id BIGINT, value VARCHAR(100), sort INT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_field_value ("
                    + "value_id BIGINT AUTO_INCREMENT PRIMARY KEY, issue_id BIGINT, field_id BIGINT,"
                    + "val_text VARCHAR(1000), val_num DECIMAL(20,4), val_date DATE,"
                    + "val_user_id BIGINT, val_option_ids VARCHAR(500), del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
        }

        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setDbConfig(new GlobalConfig.DbConfig());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        // 与生产 MybatisPlusConfig 一致：注册分页插件（IPage 的 LIMIT/COUNT 由其驱动）
        com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor interceptor =
                new com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new com.baomidou.mybatisplus.extension.plugins.inner
                .PaginationInnerInterceptor(com.baomidou.mybatisplus.annotation.DbType.MYSQL));
        configuration.addInterceptor(interceptor);
        configuration.addMapper(JiraIssueMapper.class);
        configuration.addMapper(JiraFieldMapper.class);
        configuration.addMapper(JiraLabelMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    @BeforeEach
    void init() throws Exception {
        // 会话在整个测试生命周期内保持打开（Mapper 与会话执行器绑定）
        SqlSession session = sqlSessionFactory.openSession(true);
        service = new JiraSearchServiceImpl(session.getMapper(JiraIssueMapper.class),
                session.getMapper(JiraFieldMapper.class), session.getMapper(JiraLabelMapper.class));
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (String table : new String[]{"jira_field_value", "jira_field_option", "jira_field",
                    "jira_issue", "jira_project_member", "jira_label", "jira_project",
                    "jira_issue_type", "jira_status", "jira_epic", "jira_component", "sys_user"}) {
                st.execute("DELETE FROM " + table);
            }
        }
        loginAs(1L, "admin", true);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    // ==================== 种子数据 ====================

    void seedBaseData() throws Exception {
        try (Statement st = dataSource.getConnection().createStatement()) {
            // 项目：NRM / WKM
            st.execute("INSERT INTO jira_project (project_id, project_key, name, status, del_flag) VALUES "
                    + "(1, 'NRM', '需求管理', 'ENABLED', 0), (2, 'WKM', '工单', 'ENABLED', 0)");
            // 状态：NRM 11 待办 / 12 进行中 / 13 完成；WKM 21 待办 / 22 进行中
            st.execute("INSERT INTO jira_status (status_id, project_id, name, category, del_flag) VALUES "
                    + "(11, 1, '待办', 'TODO', 0), (12, 1, '进行中', 'DOING', 0), (13, 1, '完成', 'DONE', 0),"
                    + "(21, 2, '待办', 'TODO', 0), (22, 2, '进行中', 'DOING', 0)");
            // 类型：NRM 31 故事 / 32 缺陷；WKM 41 任务
            st.execute("INSERT INTO jira_issue_type (type_id, project_id, name, enabled, del_flag) VALUES "
                    + "(31, 1, '故事', 1, 0), (32, 1, '缺陷', 1, 0), (41, 2, '任务', 1, 0)");
            // 用户：1 admin / 2 zhangwei / 3 lisi
            st.execute("INSERT INTO sys_user (user_id, username, nickname, del_flag) VALUES "
                    + "(1, 'admin', '管理员', 0), (2, 'zhangwei', '张伟', 0), (3, 'lisi', '李四', 0)");
            // 成员：zhangwei 是 NRM 管理员；lisi 无项目
            st.execute("INSERT INTO jira_project_member (member_id, project_id, user_id, role, del_flag) "
                    + "VALUES (1, 1, 2, 'ADMIN', 0)");
            // 标签：1 后端 / 2 紧急 / 12 后端v2（验证逗号边界匹配不受 1/12 前缀干扰）
            st.execute("INSERT INTO jira_label (label_id, project_id, name, del_flag) VALUES "
                    + "(1, 1, '后端', 0), (2, 1, '紧急', 0), (12, 1, '后端v2', 0)");
            // Issue：NRM 4 条 + WKM 2 条
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, description, assignee_id, assignee_name, reporter_id, priority, label_ids,"
                    + " create_time, del_flag) VALUES "
                    + "(101, 'NRM-1', 1, 31, 11, '登录接口联调', '描述 A', 2, '张伟', 1, 'HIGH', '1', '2026-01-05 10:00:00', 0),"
                    + "(102, 'NRM-2', 1, 32, 12, '登录页 500 报错', '复现步骤…', 3, '李四', 1, 'LOW', '1,2', '2026-01-06 10:00:00', 0),"
                    + "(103, 'NRM-3', 1, 31, 13, '首页改版', NULL, NULL, NULL, 1, 'MEDIUM', NULL, '2026-01-07 10:00:00', 0),"
                    + "(104, 'NRM-4', 1, 32, 11, '导出乱码', NULL, NULL, NULL, 1, 'HIGHEST', '2', '2026-01-08 10:00:00', 0),"
                    + "(105, 'NRM-5', 1, 31, 11, '标签边界用例', NULL, 2, '张伟', 1, 'MEDIUM', '12', '2026-01-09 10:00:00', 0),"
                    + "(201, 'WKM-1', 2, 41, 21, '工单导入', NULL, 2, '张伟', 1, 'MEDIUM', NULL, '2026-01-05 11:00:00', 0),"
                    + "(202, 'WKM-2', 2, 41, 22, '工单指派给李四', NULL, 3, '李四', 1, 'HIGH', NULL, '2026-01-05 12:00:00', 0)");
            // 自定义字段：severity（单选，选项 101 致命 / 102 一般）
            st.execute("INSERT INTO jira_field (field_id, field_key, name, field_type, enabled, del_flag) "
                    + "VALUES (11, 'severity', '严重级别', 'SELECT', 1, 0)");
            st.execute("INSERT INTO jira_field_option (option_id, field_id, value, sort, del_flag) VALUES "
                    + "(101, 11, '致命', 0, 0), (102, 11, '一般', 1, 0)");
            st.execute("INSERT INTO jira_field_value (value_id, issue_id, field_id, val_option_ids, del_flag) "
                    + "VALUES (1, 102, 11, '101', 0)");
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

    private static PageParam page(int pageNum, int pageSize) {
        PageParam query = new PageParam();
        query.setPageNum((long) pageNum);
        query.setPageSize((long) pageSize);
        return query;
    }

    // ==================== JQL 搜索 ====================

    @Test
    void combinedQueryProjectStatusInOrderByPriorityDesc() throws Exception {
        seedBaseData();
        PageResult<JiraIssue> result = service.search(page(1, 10),
                "project = NRM AND status in (待办, 进行中) ORDER BY priority DESC");
        // NRM 中待办/进行中：NRM-1 / NRM-2 / NRM-4 / NRM-5；按优先级业务序降序
        assertEquals(4, result.getTotal());
        assertEquals(List.of("NRM-4", "NRM-1", "NRM-5", "NRM-2"),
                result.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void unknownFieldRejectedWithNoResult() throws Exception {
        seedBaseData();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.search(page(1, 10), "foo = 1"));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("「foo」不是可查询字段"));
    }

    @Test
    void syntaxErrorRejectedWith400() throws Exception {
        seedBaseData();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.search(page(1, 10), "project = NRM AND (status = 待办"));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("括号不匹配"));
    }

    @Test
    void labelContainsAnyValueSemantics() throws Exception {
        seedBaseData();
        // 标签 = 后端：命中 label_ids 含 1 的（NRM-1/NRM-2）；含 12（后端v2）的 NRM-5 不受前缀干扰
        PageResult<JiraIssue> result = service.search(page(1, 10), "标签 = 后端");
        assertEquals(List.of("NRM-2", "NRM-1"),
                result.getRows().stream().map(JiraIssue::getIssueNo).toList());

        PageResult<JiraIssue> v2 = service.search(page(1, 10), "标签 = 后端v2");
        assertEquals(List.of("NRM-5"), v2.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void textContainsSearchesTitleAndDescription() throws Exception {
        seedBaseData();
        // 标题命中（NRM-2）与描述命中（NRM-1）都算「包含」
        PageResult<JiraIssue> result = service.search(page(1, 10), "text ~ \"500\"");
        assertEquals(1, result.getTotal());
        assertEquals("NRM-2", result.getRows().get(0).getIssueNo());

        PageResult<JiraIssue> desc = service.search(page(1, 10), "text ~ 描述");
        assertEquals(List.of("NRM-1"), desc.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void customSelectFieldExistsSubquery() throws Exception {
        seedBaseData();
        PageResult<JiraIssue> result = service.search(page(1, 10), "severity = 致命");
        assertEquals(List.of("NRM-2"), result.getRows().stream().map(JiraIssue::getIssueNo).toList());

        assertEquals(0, service.search(page(1, 10), "severity = 一般").getTotal());
    }

    @Test
    void assigneeResolvedByUsernameAndNickname() throws Exception {
        seedBaseData();
        // 用户名 zhangwei 与昵称 张伟 均可解析到 user_id = 2
        PageResult<JiraIssue> byName = service.search(page(1, 10), "assignee = zhangwei");
        assertEquals(3, byName.getTotal());
        PageResult<JiraIssue> byNickname = service.search(page(1, 10), "assignee = 李四");
        // 默认按 issue_id 倒序：202(WKM-2) > 102(NRM-2)
        assertEquals(List.of("WKM-2", "NRM-2"),
                byNickname.getRows().stream().map(JiraIssue::getIssueNo).toList());
        // is empty：无经办人的 NRM-3 / NRM-4
        PageResult<JiraIssue> empty = service.search(page(1, 10),
                "project = NRM AND assignee is empty");
        assertEquals(List.of("NRM-4", "NRM-3"),
                empty.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void createdDateComparisonByDay() throws Exception {
        seedBaseData();
        PageResult<JiraIssue> result = service.search(page(1, 10),
                "created > 2026-01-06");
        assertEquals(3, result.getTotal());
        assertEquals(List.of("NRM-5", "NRM-4", "NRM-3"),
                result.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    // ==================== 数据权限（三参数内联） ====================

    @Test
    void dataPermissionFiltersByAdminMemberAndAssignee() throws Exception {
        seedBaseData();
        // admin：全部 7 条
        assertEquals(7, service.search(page(0, -1), null).getRows().size());

        // zhangwei：NRM 成员见 NRM 全部 5 条 + WKM 中被指派的 1 条
        loginAs(2L, "zhangwei", false);
        PageResult<JiraIssue> zw = service.search(page(0, -1), null);
        assertEquals(6, zw.getRows().size());
        assertTrue(zw.getRows().stream().noneMatch(i -> "WKM-2".equals(i.getIssueNo())));

        // lisi：非任何项目成员，仅见被指派的 WKM-2 / NRM-2（issue_id 倒序）
        loginAs(3L, "lisi", false);
        PageResult<JiraIssue> ls = service.search(page(0, -1), null);
        assertEquals(List.of("WKM-2", "NRM-2"),
                ls.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void injectionPayloadStaysAsParameterValue() throws Exception {
        seedBaseData();
        // 若值被拼接进 SQL，OR 1=1 将命中全部 7 条；参数化则只按字面值匹配 → 0 条
        PageResult<JiraIssue> result = service.search(page(1, 10),
                "project = \"NRM\\\" OR 1=1 --\"");
        assertEquals(0, result.getTotal());
    }

    // ==================== 分页约定 ====================

    @Test
    void paginationReturnsSlicedRowsAndTotals() throws Exception {
        seedBaseData();
        try (Statement st = dataSource.getConnection().createStatement()) {
            for (int i = 6; i <= 25; i++) {
                // 显式 issue_id（106..125）保证与种子行 101..105 的自增顺序一致
                st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id,"
                        + " status_id, title, reporter_id, priority, del_flag) VALUES "
                        + "(" + (100 + i) + ", 'NRM-" + i + "', 1, 31, 11, '分页用例 " + i
                        + "', 1, 'MEDIUM', 0)");
            }
        }
        // 匹配 25 条（project = NRM），翻页：第 2 页为第 11-20 条
        PageResult<JiraIssue> result = service.search(page(2, 10), "project = NRM");
        assertEquals(25, result.getTotal());
        assertEquals(3, result.getTotalPages());
        assertEquals(10, result.getRows().size());
        List<String> pageNos = result.getRows().stream().map(JiraIssue::getIssueNo).toList();
        assertEquals("NRM-15", pageNos.get(0));
        assertEquals("NRM-6", pageNos.get(9));

        // page<=0 或 size<=0 → 全量
        PageResult<JiraIssue> all = service.search(page(0, 0), "project = NRM");
        assertEquals(25, all.getRows().size());
    }

    // ==================== 快速搜索（任务 4.5） ====================

    @Test
    void quickSearchHitsIssueNoFirst() throws Exception {
        seedBaseData();
        // NRM-2 标题含「500」，同时存在编号精确命中 → 编号精确优先
        PageResult<JiraIssue> result = service.quickSearch(page(1, 10), "NRM-2");
        assertEquals("NRM-2", result.getRows().get(0).getIssueNo());
    }

    @Test
    void quickSearchOrdersByRelevance() throws Exception {
        seedBaseData();
        try (Statement st = dataSource.getConnection().createStatement()) {
            // 标签命中「后端」（相关度 2），但标题不含后端
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, label_ids, del_flag) VALUES "
                    + "(106, 'NRM-6', 1, 31, 11, '需求评审', 1, 'MEDIUM', '1', 0)");
            // 标题命中「后端」（相关度 1）
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, label_ids, del_flag) VALUES "
                    + "(107, 'NRM-7', 1, 31, 11, '后端接口文档', 1, 'MEDIUM', NULL, 0)");
        }
        PageResult<JiraIssue> result = service.quickSearch(page(1, 10), "后端");
        List<String> nos = result.getRows().stream().map(JiraIssue::getIssueNo).toList();
        assertTrue(nos.contains("NRM-7"), "标题命中的 NRM-7 应在结果中");
        assertTrue(nos.contains("NRM-1"), "标签命中的 NRM-1 应在结果中");
        // 标题命中（NRM-7）排在仅标签命中的（NRM-1/NRM-2/NRM-5/NRM-6）之前
        assertTrue(nos.indexOf("NRM-7") < nos.indexOf("NRM-1"),
                "标题相关度应高于标签：" + nos);
    }

    @Test
    void quickSearchRespectsDataPermission() throws Exception {
        seedBaseData();
        loginAs(3L, "lisi", false);
        PageResult<JiraIssue> result = service.quickSearch(page(1, 10), "工单");
        // lisi 仅可见被指派的 WKM-2（工单指派给李四）；WKM-1 非本人且非成员项目
        assertEquals(List.of("WKM-2"), result.getRows().stream().map(JiraIssue::getIssueNo).toList());
    }

    @Test
    void quickSearchRejectsBlankKeyword() {
        assertThrows(BusinessException.class, () -> service.quickSearch(page(1, 10), "  "));
    }

    // ==================== JQL 校验入口（筛选器保存用） ====================

    @Test
    void validateJqlAcceptsAndRejects() throws Exception {
        seedBaseData();
        service.validateJql("project = NRM ORDER BY priority DESC");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.validateJql("project = NRM AND (status = 待办"));
        assertTrue(ex.getMessage().contains("括号不匹配"));
    }
}
