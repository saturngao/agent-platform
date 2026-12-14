package com.aip.platform.jira.service;

import com.aip.platform.common.BusinessException;
import com.aip.platform.config.AuditMetaObjectHandler;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldBinding;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.mapper.JiraFieldBindingMapper;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraFieldOptionMapper;
import com.aip.platform.jira.mapper.JiraFieldValueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.service.impl.JiraFieldServiceImpl;
import com.aip.platform.jira.vo.JiraFieldValueVO;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * 自定义字段服务 H2 集成单元测试（任务 3.4）
 *
 * <p>H2 内存库 + 真实 Mapper；{@code IJiraProjectService}/{@code ISysUserService} 使用 Mockito 桩。
 * 覆盖：字段键唯一、类型不可变、选项按提交顺序、被引用选项删除保护、必填拒绝、
 * 默认值应用、值类型校验、停用字段历史值保留、值清除与复活。</p>
 */
class JiraFieldServiceTest {

    private static final long PROJECT_ID = 2L;
    private static final long ISSUE_ID = 100L;
    private static final long TYPE_BUG = 21L;
    private static final long TYPE_STORY = 22L;

    private static SqlSessionFactory sqlSessionFactory;
    private static DataSource dataSource;

    private JiraFieldServiceImpl service;
    private IJiraProjectService projectService;
    private ISysUserService userService;

    @BeforeAll
    static void setUp() throws Exception {
        dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:jira_field;MODE=MySQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=VALUE", "sa", "");
        try (Connection conn = dataSource.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS jira_field ("
                    + "field_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "field_key VARCHAR(50), name VARCHAR(100), field_type VARCHAR(20),"
                    + "description VARCHAR(500), enabled TINYINT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_field_option ("
                    + "option_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "field_id BIGINT, project_id BIGINT, value VARCHAR(100),"
                    + "sort INT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_field_binding ("
                    + "binding_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "field_id BIGINT, project_id BIGINT, issue_type_id BIGINT,"
                    + "required TINYINT, default_value VARCHAR(500), del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_field_value ("
                    + "value_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "issue_id BIGINT, field_id BIGINT, val_text VARCHAR(1000),"
                    + "val_num DECIMAL(20,4), val_date DATE, val_user_id BIGINT,"
                    + "val_option_ids VARCHAR(500), del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            st.execute("CREATE TABLE IF NOT EXISTS jira_issue_type ("
                    + "type_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "project_id BIGINT, name VARCHAR(50), icon VARCHAR(50),"
                    + "color VARCHAR(20), enable_subtask TINYINT, sort INT, enabled TINYINT, del_flag TINYINT,"
                    + "create_by VARCHAR(64), create_time DATETIME, update_by VARCHAR(64),"
                    + "update_time DATETIME, remark VARCHAR(500))");
            // 预置 Issue 类型：缺陷 21 / 故事 22（属于项目 2）
            st.execute("MERGE INTO jira_issue_type KEY(type_id) VALUES (21, 2, '缺陷', 'bug', NULL, 1, 3, 1, 0, '', NULL, '', NULL, '')");
            st.execute("MERGE INTO jira_issue_type KEY(type_id) VALUES (22, 2, '故事', 'story', NULL, 1, 2, 1, 0, '', NULL, '', NULL, '')");
        }

        MybatisConfiguration configuration = new MybatisConfiguration();
        GlobalConfig globalConfig = new GlobalConfig();
        globalConfig.setDbConfig(new GlobalConfig.DbConfig());
        globalConfig.setMetaObjectHandler(new AuditMetaObjectHandler());
        GlobalConfigUtils.setGlobalConfig(configuration, globalConfig);
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(JiraFieldMapper.class);
        configuration.addMapper(JiraFieldOptionMapper.class);
        configuration.addMapper(JiraFieldBindingMapper.class);
        configuration.addMapper(JiraFieldValueMapper.class);
        configuration.addMapper(JiraIssueTypeMapper.class);
        sqlSessionFactory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    @BeforeEach
    void initService() throws Exception {
        // 会话在整个测试生命周期内保持打开（Mapper 与会话执行器绑定）
        SqlSession session = sqlSessionFactory.openSession(true);
        JiraFieldMapper fieldMapper = session.getMapper(JiraFieldMapper.class);
        JiraFieldOptionMapper optionMapper = session.getMapper(JiraFieldOptionMapper.class);
        JiraFieldBindingMapper bindingMapper = session.getMapper(JiraFieldBindingMapper.class);
        JiraFieldValueMapper valueMapper = session.getMapper(JiraFieldValueMapper.class);
        JiraIssueTypeMapper typeMapper = session.getMapper(JiraIssueTypeMapper.class);

        // 清空字段相关表（保持类型预置）
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("DELETE FROM jira_field_value");
            st.execute("DELETE FROM jira_field_binding");
            st.execute("DELETE FROM jira_field_option");
            st.execute("DELETE FROM jira_field");
        }

        projectService = Mockito.mock(IJiraProjectService.class);
        userService = Mockito.mock(ISysUserService.class);

        User user = new User();
        user.setUserId(1L);
        user.setUsername("zhangwei");
        user.setNickname("张伟(研发负责人)");
        // 默认任何用户不存在，仅用户 1 存在
        when(userService.selectUserById(anyLong())).thenReturn(null);
        when(userService.selectUserById(1L)).thenReturn(user);

        service = new JiraFieldServiceImpl(optionMapper, bindingMapper, valueMapper,
                typeMapper, projectService, userService);
        // 手工注入 ServiceImpl 的 baseMapper（平时由 Spring 注入）
        Field baseMapperField = ServiceImpl.class.getDeclaredField("baseMapper");
        baseMapperField.setAccessible(true);
        baseMapperField.set(service, fieldMapper);
    }

    /** 创建单选字段「严重级别」：选项 致命/严重/一般，绑定缺陷类型（必填、默认"一般"） */
    private JiraField createSeverityField() {
        JiraField field = new JiraField();
        field.setFieldKey("severity");
        field.setName("严重级别");
        field.setFieldType("SELECT");
        field.setEnabled(1);
        field.setOptions(List.of(
                option("致命"), option("严重"), option("一般")));
        service.insertField(field);
        // 默认值取"一般"的实际选项ID（全量运行时自增ID不重置，不能硬编码）
        Long normalId = service.selectFields(null).stream()
                .filter(f -> f.getFieldId().equals(field.getFieldId())).findFirst().orElseThrow()
                .getOptions().stream().filter(o -> "一般".equals(o.getValue()))
                .findFirst().orElseThrow().getOptionId();
        JiraFieldBinding binding = new JiraFieldBinding();
        binding.setProjectId(PROJECT_ID);
        binding.setIssueTypeId(TYPE_BUG);
        binding.setRequired(1);
        binding.setDefaultValue(String.valueOf(normalId));
        service.saveBindings(field.getFieldId(), PROJECT_ID, List.of(binding));
        return field;
    }

    /** 「一般」选项的动态ID（断言默认值场景用） */
    private Long normalOptionId(JiraField field) {
        return optionIdOf(field, "一般");
    }

    /** 指定选项值的动态ID（全量运行时自增ID不重置，不能硬编码） */
    private Long optionIdOf(JiraField field, String optionValue) {
        return service.selectFields(null).stream()
                .filter(f -> f.getFieldId().equals(field.getFieldId())).findFirst().orElseThrow()
                .getOptions().stream().filter(o -> optionValue.equals(o.getValue()))
                .findFirst().orElseThrow().getOptionId();
    }

    private static JiraFieldOption option(String value) {
        JiraFieldOption option = new JiraFieldOption();
        option.setValue(value);
        return option;
    }

    private static JiraFieldValueVO value(Long fieldId, String raw) {
        JiraFieldValueVO vo = new JiraFieldValueVO();
        vo.setFieldId(fieldId);
        vo.setValue(raw);
        return vo;
    }

    @Test
    void insertFieldSavesOptionsInOrderAndBindings() {
        JiraField field = createSeverityField();
        assertTrue(field.getFieldId() > 0);

        List<JiraField> fields = service.selectFields(null);
        JiraField saved = fields.stream()
                .filter(f -> f.getFieldId().equals(field.getFieldId())).findFirst().orElseThrow();
        assertEquals(3, saved.getOptions().size());
        assertEquals("致命", saved.getOptions().get(0).getValue());
        assertEquals("严重", saved.getOptions().get(1).getValue());
        assertEquals("一般", saved.getOptions().get(2).getValue());
        assertEquals(0, saved.getOptions().get(0).getSort());
        assertEquals(1, saved.getBindings().get(0).getRequired());
    }

    @Test
    void duplicateFieldKeyRejected() {
        createSeverityField();
        JiraField dup = new JiraField();
        dup.setFieldKey("severity");
        dup.setName("重复键");
        dup.setFieldType("TEXT");
        BusinessException ex = assertThrows(BusinessException.class, () -> service.insertField(dup));
        assertEquals("字段键已存在", ex.getMessage());
    }

    @Test
    void fieldKeyAndTypeImmutable() {
        JiraField field = createSeverityField();
        JiraField patch = new JiraField();
        patch.setFieldId(field.getFieldId());
        patch.setFieldType("TEXT");
        BusinessException ex = assertThrows(BusinessException.class, () -> service.updateField(patch));
        assertEquals("字段类型不可修改", ex.getMessage());

        JiraField keyPatch = new JiraField();
        keyPatch.setFieldId(field.getFieldId());
        keyPatch.setFieldKey("other_key");
        assertEquals("字段键不可修改",
                assertThrows(BusinessException.class, () -> service.updateField(keyPatch)).getMessage());
    }

    @Test
    void requiredCustomFieldMissingRejected() {
        JiraField field = createSeverityField();
        // 改绑定为必填且无默认值（默认值会填补缺失，无法触发必填拒绝）
        JiraFieldBinding strict = new JiraFieldBinding();
        strict.setIssueTypeId(TYPE_BUG);
        strict.setRequired(1);
        service.saveBindings(field.getFieldId(), PROJECT_ID, List.of(strict));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of()));
        assertEquals("严重级别不能为空", ex.getMessage());

        // 提交空值同样拒绝
        assertEquals("严重级别不能为空", assertThrows(BusinessException.class,
                () -> service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                        List.of(value(field.getFieldId(), "")))).getMessage());
    }

    @Test
    void defaultValueAppliedAndVisibleInDetail() {
        JiraField field = createSeverityField();
        // 不提交该字段 → 默认值"一般"生效
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of());

        List<JiraFieldValueVO> values = service.resolveIssueValues(ISSUE_ID);
        assertEquals(1, values.size());
        assertEquals(String.valueOf(normalOptionId(field)), values.get(0).getValue());
        assertEquals("一般", values.get(0).getDisplay());
        assertEquals("severity", values.get(0).getFieldKey());
    }

    @Test
    void numberTypeValidationThroughService() {
        JiraField regress = new JiraField();
        regress.setFieldKey("regress_count");
        regress.setName("回归次数");
        regress.setFieldType("NUMBER");
        JiraFieldBinding binding = new JiraFieldBinding();
        binding.setProjectId(PROJECT_ID);
        binding.setIssueTypeId(TYPE_BUG);
        binding.setRequired(0);
        regress.setBindings(List.of(binding));
        regress = service.insertField(regress);
        JiraField regressField = regress;

        assertEquals("回归次数必须为数字", assertThrows(BusinessException.class,
                () -> service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                        List.of(value(regressField.getFieldId(), "两次")))).getMessage());

        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                List.of(value(regress.getFieldId(), "3")));
        List<JiraFieldValueVO> values = service.resolveIssueValues(ISSUE_ID);
        assertEquals("3", values.get(0).getValue());
    }

    @Test
    void userFieldRejectsNonexistentUser() {
        JiraField owner = new JiraField();
        owner.setFieldKey("qa_owner");
        owner.setName("验收负责人");
        owner.setFieldType("USER");
        JiraFieldBinding binding = new JiraFieldBinding();
        binding.setProjectId(PROJECT_ID);
        binding.setIssueTypeId(TYPE_BUG);
        binding.setRequired(0);
        owner.setBindings(List.of(binding));
        owner = service.insertField(owner);
        JiraField ownerField = owner;

        // 用户 99 不存在（Mock 桩返回 null）
        assertEquals("验收负责人的用户不存在", assertThrows(BusinessException.class,
                () -> service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                        List.of(value(ownerField.getFieldId(), "99")))).getMessage());

        // 用户 1 存在 → 保存并可解析昵称
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of(value(owner.getFieldId(), "1")));
        JiraFieldValueVO vo = service.resolveIssueValues(ISSUE_ID).get(0);
        assertEquals("1", vo.getValue());
        assertEquals("张伟(研发负责人)", vo.getDisplay());
    }

    @Test
    void deleteReferencedOptionRejectedWithCount() {
        JiraField field = createSeverityField();
        // 默认值场景先落一条值（引用选项 3）
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of());
        JiraFieldOption referenced = service.selectFields(null).stream()
                .filter(f -> f.getFieldId().equals(field.getFieldId())).findFirst().orElseThrow()
                .getOptions().stream().filter(o -> "一般".equals(o.getValue())).findFirst().orElseThrow();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.deleteOption(referenced.getOptionId()));
        assertEquals("选项已被 1 个 Issue 使用，请先解除引用后再删除", ex.getMessage());
    }

    @Test
    void disabledFieldKeepsHistoricalValueButHiddenInForm() {
        JiraField field = createSeverityField();
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of());

        // 停用字段
        JiraField patch = new JiraField();
        patch.setFieldId(field.getFieldId());
        patch.setEnabled(0);
        service.updateField(patch);

        // 详情仍显示历史值
        List<JiraFieldValueVO> values = service.resolveIssueValues(ISSUE_ID);
        assertEquals(1, values.size());
        assertEquals("一般", values.get(0).getDisplay());

        // 表单不再出现（仅故事类型上下文也未绑定，直接用缺陷类型断言）
        List<JiraFieldValueVO> form = service.formFields(PROJECT_ID, TYPE_BUG);
        assertTrue(form.stream().noneMatch(v -> v.getFieldId().equals(field.getFieldId())),
                "停用字段不应出现在表单");
    }

    @Test
    void unboundTypeDoesNotShowFieldInForm() {
        createSeverityField(); // 仅绑定缺陷
        List<JiraFieldValueVO> storyForm = service.formFields(PROJECT_ID, TYPE_STORY);
        assertTrue(storyForm.isEmpty(), "字段仅绑定缺陷类型，故事表单不应出现");
    }

    @Test
    void clearThenResetValueUpsertsSameRow() {
        JiraField field = createSeverityField();
        // 改绑定为非必填（必填字段不允许显式清空）
        JiraFieldBinding optional = new JiraFieldBinding();
        optional.setIssueTypeId(TYPE_BUG);
        optional.setRequired(0);
        service.saveBindings(field.getFieldId(), PROJECT_ID, List.of(optional));

        long fatalId = optionIdOf(field, "致命");
        long seriousId = optionIdOf(field, "严重");
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                List.of(value(field.getFieldId(), String.valueOf(fatalId))));
        assertEquals(1, service.resolveIssueValues(ISSUE_ID).size());

        // 显式清空（提交空值）→ 详情不再显示
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of(value(field.getFieldId(), "")));
        assertTrue(service.resolveIssueValues(ISSUE_ID).isEmpty());

        // 再次设置 → 复活同一行
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG,
                List.of(value(field.getFieldId(), String.valueOf(seriousId))));
        List<JiraFieldValueVO> values = service.resolveIssueValues(ISSUE_ID);
        assertEquals(1, values.size());
        assertEquals("严重", values.get(0).getDisplay());
    }

    @Test
    void deleteFieldCascadesValuesAndBindings() {
        JiraField field = createSeverityField();
        service.saveIssueValues(ISSUE_ID, PROJECT_ID, TYPE_BUG, List.of());
        service.deleteFields(List.of(field.getFieldId()));
        assertTrue(service.resolveIssueValues(ISSUE_ID).isEmpty());
        assertTrue(service.selectFields(null).stream()
                .noneMatch(f -> f.getFieldId().equals(field.getFieldId())));
        assertTrue(service.formFields(PROJECT_ID, TYPE_BUG).isEmpty());
    }

    @Test
    void formFieldsCarryRequiredDefaultAndOptions() {
        JiraField field = createSeverityField();
        List<JiraFieldValueVO> form = service.formFields(PROJECT_ID, TYPE_BUG);
        assertEquals(1, form.size());
        JiraFieldValueVO vo = form.get(0);
        assertEquals("severity", vo.getFieldKey());
        assertEquals(Boolean.TRUE, vo.getRequired());
        assertEquals(String.valueOf(normalOptionId(field)), vo.getDefaultValue());
        assertEquals(3, vo.getOptions().size());
        assertEquals("致命", vo.getOptions().get(0).getValue());
    }

    @Test
    void saveBindingsReplacesWithoutUniqueKeyViolation() {
        JiraField field = createSeverityField();
        // 必填改非必填（复活更新同一行，不撞 uk_binding）
        JiraFieldBinding optional = new JiraFieldBinding();
        optional.setIssueTypeId(TYPE_BUG);
        optional.setRequired(0);
        assertEquals(1, service.saveBindings(field.getFieldId(), PROJECT_ID, List.of(optional)));
        List<JiraFieldValueVO> form = service.formFields(PROJECT_ID, TYPE_BUG);
        assertEquals(Boolean.FALSE, form.get(0).getRequired());

        // 清空绑定 → 行逻辑删除，表单不再出现
        assertEquals(0, service.saveBindings(field.getFieldId(), PROJECT_ID, List.of()));
        assertTrue(service.formFields(PROJECT_ID, TYPE_BUG).isEmpty());

        // 重新绑定 → 复活同一行
        JiraFieldBinding again = new JiraFieldBinding();
        again.setIssueTypeId(TYPE_BUG);
        again.setRequired(1);
        assertEquals(1, service.saveBindings(field.getFieldId(), PROJECT_ID, List.of(again)));
        assertEquals(1, service.formFields(PROJECT_ID, TYPE_BUG).size());
    }

    @Test
    void recreateDeletedFieldResurrectsKeyRow() {
        JiraField field = createSeverityField();
        Long oldId = field.getFieldId();
        service.deleteFields(List.of(oldId));
        assertTrue(service.selectFields(null).stream()
                .noneMatch(f -> f.getFieldId().equals(oldId)));

        // 重建同键字段：复活原行而不是撞 uk_field_key
        JiraField reborn = createSeverityField();
        assertEquals(oldId, reborn.getFieldId());
        List<JiraField> fields = service.selectFields(null);
        assertTrue(fields.stream().anyMatch(f -> f.getFieldId().equals(oldId)
                && "severity".equals(f.getFieldKey())));
        // 选项重新插入（旧选项已逻辑删除，不重复计数）
        assertEquals(3, fields.stream().filter(f -> f.getFieldId().equals(oldId))
                .findFirst().orElseThrow().getOptions().size());
    }
}
