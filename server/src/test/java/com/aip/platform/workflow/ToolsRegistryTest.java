package com.aip.platform.workflow;

import com.aip.platform.common.BusinessException;
import com.aip.platform.knowledge.service.IKnowledgeSearchService;
import com.aip.platform.skill.entity.SkillScript;
import com.aip.platform.skill.script.ScriptResult;
import com.aip.platform.skill.service.ISkillScriptService;
import com.aip.platform.tools.core.BuiltinToolProvider;
import com.aip.platform.tools.core.HttpPluginToolProvider;
import com.aip.platform.tools.core.SkillScriptToolProvider;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.tools.core.WorkflowToolProvider;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.aip.platform.tools.service.impl.ToolDefinitionServiceImpl;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.QuestionExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.aip.platform.security.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务组 6 验收（tools registry spec 核心场景）：
 * 6.2 内置工具（种子幂等 / 调用 / 停用 / 未知编码）
 * 6.3 工作流工具（已发布注册执行 / 未发布拒绝 / 下线失效 / WAITING 拒绝）
 * 6.4 脚本工具（样例推导 Schema / 名称清洗 / 执行 / 删除失效）
 * 6.5 HTTP 插件（GET+query+extractPath / {var} 缺失 / 非 2xx / POST body+认证）
 * 6.6 OpenAPI 导入（3 operation / 重复跳过 / 空 paths）/ 编码唯一 / 来源校验 / 试运行 / 部门隔离
 */
class ToolsRegistryTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private ToolDefinitionMapper toolMapper;
    private SnapshotResolver snapshotResolver;
    private WorkflowEngine engine;
    private ToolRegistry registry;
    private ToolDefinitionServiceImpl toolService;
    private BuiltinToolProvider builtinProvider;

    private final IKnowledgeSearchService knowledgeSearch = mock(IKnowledgeSearchService.class);
    private final ISkillScriptService scriptService = mock(ISkillScriptService.class);

    @BeforeEach
    void initTools() {
        toolMapper = session.getMapper(ToolDefinitionMapper.class);
        snapshotResolver = new SnapshotResolver(
                session.getMapper(WfDefinitionMapper.class),
                session.getMapper(WfDefinitionVersionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                mapper);
        engine = buildEngine();
        final WorkflowEngine[] holder = new WorkflowEngine[]{engine};
        ObjectProvider<WorkflowEngine> engineProvider = new ObjectProvider<>() {
            @Override
            public WorkflowEngine getObject() {
                return holder[0];
            }

            @Override
            public WorkflowEngine getObject(Object... args) {
                return holder[0];
            }

            @Override
            public WorkflowEngine getIfAvailable() {
                return holder[0];
            }

            @Override
            public WorkflowEngine getIfUnique() {
                return holder[0];
            }
        };
        builtinProvider = new BuiltinToolProvider(knowledgeSearch, toolMapper, mapper);
        registry = new ToolRegistry(toolMapper, List.of(
                builtinProvider,
                new WorkflowToolProvider(snapshotResolver, engineProvider, mapper),
                new SkillScriptToolProvider(scriptService, mapper),
                new HttpPluginToolProvider(mapper)), mapper);
        toolService = new ToolDefinitionServiceImpl(registry, snapshotResolver, mapper);
        injectBaseMapper(toolService, ToolDefinitionMapper.class);
    }

    /** Start/End/Question 三执行器引擎（直连执行，跑完即返回） */
    private WorkflowEngine buildEngine() {
        List<NodeExecutor> executors = List.of(
                new StartExecutor(), new EndExecutor(),
                new QuestionExecutor(session.getMapper(WfQuestionMapper.class)));
        return new WorkflowEngine(mapper, executors,
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);
    }

    /** ServiceImpl.baseMapper 为 Spring 注入字段，手动构造时反射补齐 */
    private void injectBaseMapper(Object service, Class<?> mapperClass) {
        try {
            java.lang.reflect.Field bm = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                    .getDeclaredField("baseMapper");
            bm.setAccessible(true);
            bm.set(service, session.getMapper(mapperClass));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ============================ 画布与工具行构造 ============================

    private GraphNode node(String id, String type, String name, Map<String, Object> data) {
        GraphNode n = new GraphNode();
        n.setId(id);
        n.setType(type);
        n.setName(name);
        n.setData(data);
        return n;
    }

    private GraphEdge edge(String id, String source, String target) {
        GraphEdge e = new GraphEdge();
        e.setId(id);
        e.setSource(source);
        e.setTarget(target);
        return e;
    }

    private WfDefinition insertDef(String defCode, GraphDef graph) throws Exception {
        WfDefinition def = new WfDefinition();
        def.setDefCode(defCode);
        def.setDefName(defCode);
        def.setGraphJson(mapper.writeValueAsString(graph));
        def.setVersion(0);
        def.setStatus(WfDefinition.STATUS_DRAFT);
        def.setPublished(0);
        def.setDeptId(1L);
        session.getMapper(WfDefinitionMapper.class).insert(def);
        return def;
    }

    private void publish(WfDefinition target, String inputSchema) {
        exec("INSERT INTO wf_definition_version (def_id, version, graph_json, input_schema, publish_by, "
                + "publish_time, create_time) VALUES ("
                + target.getDefId() + ", 1, '" + target.getGraphJson().replace("'", "''")
                + "', " + (inputSchema == null ? "NULL" : "'" + inputSchema.replace("'", "''") + "'")
                + ", 'admin', NOW(), NOW())");
        exec("UPDATE wf_definition SET published_version = 1, published = 1 WHERE def_id = "
                + target.getDefId());
        target.setPublishedVersion(1);
    }

    private long insertToolRow(String code, String name, String type, Long refId,
                               String configJson, Long deptId, int status) {
        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode(code);
        tool.setToolName(name);
        tool.setToolType(type);
        tool.setRefId(refId);
        tool.setConfigJson(configJson);
        tool.setDeptId(deptId);
        tool.setStatus(status);
        toolMapper.insert(tool);
        return tool.getToolId();
    }

    private void loginAsDept(Long userId, String username, Long deptId) {
        LoginUser user = new LoginUser();
        user.setUserId(userId);
        user.setUsername(username);
        user.setSuperAdmin(false);
        user.setDeptId(deptId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    /** 起本地 HTTP 桩：记录请求（method/URI/body/Authorization/X-Token），按预设状态与响应体回包 */
    private HttpServer startStubServer(AtomicReference<String> recorded, int status,
                                       String responseBody) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recorded.set(exchange.getRequestMethod() + " " + exchange.getRequestURI()
                    + " body=" + body
                    + " auth=" + exchange.getRequestHeaders().getFirst("Authorization")
                    + " xToken=" + exchange.getRequestHeaders().getFirst("X-Token"));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return server;
    }

    private String httpConfig(Map<String, Object> config) {
        return mapper.valueToTree(config).toString();
    }

    // ============================ 6.2 内置工具 ============================

    @Test
    void builtinSeedIsIdempotentAndCallable() {
        builtinProvider.ensureSeeded();
        builtinProvider.ensureSeeded();
        assertEquals(1, count("SELECT COUNT(1) FROM tool_definition WHERE tool_code='knowledge_search'"));
        Long toolId = Long.valueOf(queryValue("SELECT tool_id FROM tool_definition "
                + "WHERE tool_code='knowledge_search'"));

        when(knowledgeSearch.buildContext(isNull(), eq("周报"), isNull(), anyInt()))
                .thenReturn("片段A；片段B");
        ToolHandle handle = registry.resolve(toolId);
        assertEquals("knowledge_search", handle.name());
        assertTrue(handle.jsonSchema().contains("\"query\""));
        assertEquals("{\"query\":\"周报\",\"context\":\"片段A；片段B\"}",
                handle.execute("{\"query\":\"周报\"}"));

        // baseIds 可选：逗号分隔 → List
        when(knowledgeSearch.buildContext(eq(List.of(1L, 2L)), eq("参数"), isNull(), anyInt()))
                .thenReturn("片段");
        handle.execute("{\"query\":\"参数\",\"baseIds\":\"1,2\"}");
        verify(knowledgeSearch).buildContext(eq(List.of(1L, 2L)), eq("参数"), isNull(), anyInt());

        // query 必填
        BusinessException ex = assertThrows(BusinessException.class, () -> handle.execute("{}"));
        assertTrue(ex.getMessage().contains("query 必填"), ex.getMessage());
    }

    @Test
    void builtinDisabledAndUnknownCodeRejected() {
        long disabled = insertToolRow("knowledge_search", "知识库检索",
                ToolDefinition.TYPE_BUILTIN, null, null, null, ToolDefinition.STATUS_DISABLED);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> registry.resolve(disabled));
        assertTrue(ex.getMessage().contains("已停用"), ex.getMessage());

        long unknown = insertToolRow("unknown_builtin", "未知工具",
                ToolDefinition.TYPE_BUILTIN, null, null, null, ToolDefinition.STATUS_ENABLED);
        ex = assertThrows(BusinessException.class, () -> registry.resolve(unknown));
        assertTrue(ex.getMessage().contains("未知的内置工具"), ex.getMessage());
    }

    // ============================ 6.3 工作流工具 ============================

    @Test
    void workflowToolRunsPublishedSnapshot() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", Map.of()),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{\"echo\":\"{{q}}\"}"))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition def = insertDef("WF_TOOL_SRC", graph);
        publish(def, "{\"type\":\"object\",\"required\":[\"q\"],\"properties\":{\"q\":{\"type\":\"string\"}}}");

        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode("wf_report");
        tool.setToolName("报表工作流工具");
        tool.setToolType(ToolDefinition.TYPE_WORKFLOW);
        tool.setRefId(def.getDefId());
        toolService.insertTool(tool);

        ToolHandle handle = registry.resolve(tool.getToolId());
        assertEquals("wf_report", handle.name());
        assertEquals("workflow:" + def.getDefId(), handle.originalRef());
        assertTrue(handle.jsonSchema().contains("\"required\""), handle.jsonSchema());
        assertEquals("{\"echo\":\"hello\"}", handle.execute("{\"q\":\"hello\"}"));
        assertEquals("AGENT_TOOL", queryValue("SELECT trigger_type FROM wf_instance "
                + "ORDER BY instance_id DESC LIMIT 1"));
    }

    @Test
    void workflowToolRequiresPublishedSource() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", Map.of()),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition draft = insertDef("WF_TOOL_DRAFT", graph);

        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode("wf_draft");
        tool.setToolName("草稿工具");
        tool.setToolType(ToolDefinition.TYPE_WORKFLOW);
        tool.setRefId(draft.getDefId());
        BusinessException ex = assertThrows(BusinessException.class, () -> toolService.insertTool(tool));
        assertTrue(ex.getMessage().contains("未发布"), ex.getMessage());

        tool.setRefId(null);
        ex = assertThrows(BusinessException.class, () -> toolService.insertTool(tool));
        assertTrue(ex.getMessage().contains("必须选择来源工作流"), ex.getMessage());
    }

    @Test
    void workflowToolOfflineRejected() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", Map.of()),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition def = insertDef("WF_TOOL_OFFLINE", graph);
        publish(def, null);
        long toolId = insertToolRow("wf_offline", "将下线", ToolDefinition.TYPE_WORKFLOW,
                def.getDefId(), null, null, ToolDefinition.STATUS_ENABLED);

        assertNotNull(registry.resolve(toolId));
        // 来源下线 → 解析即拒绝（下线即时生效；清一级缓存避免读回陈旧实体）
        exec("UPDATE wf_definition SET status = " + WfDefinition.STATUS_DISABLED
                + " WHERE def_id = " + def.getDefId());
        session.clearCache();
        BusinessException ex = assertThrows(BusinessException.class, () -> registry.resolve(toolId));
        assertTrue(ex.getMessage().contains("已下线"), ex.getMessage());
    }

    @Test
    void workflowToolWaitingRejected() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", Map.of()),
                node("ask_1", "question", "人工介入", Map.of("question", "需要确认")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "ok"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "ask_1"), edge("e2", "ask_1", "end_1")));
        WfDefinition def = insertDef("WF_TOOL_WAIT", graph);
        publish(def, null);
        long toolId = insertToolRow("wf_wait", "含人工介入", ToolDefinition.TYPE_WORKFLOW,
                def.getDefId(), null, null, ToolDefinition.STATUS_ENABLED);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> registry.resolve(toolId).execute("{}"));
        assertTrue(ex.getMessage().contains("人工介入"), ex.getMessage());
    }

    // ============================ 6.4 脚本工具 ============================

    private SkillScript script(String code, String paramDesc) {
        SkillScript script = new SkillScript();
        script.setScriptId(9L);
        script.setScriptCode(code);
        script.setScriptName("成本脚本");
        script.setParamDesc(paramDesc);
        return script;
    }

    @Test
    void skillScriptSchemaInferredAndNameSanitized() {
        SkillScript script = script("cost.report",
                "{\"count\":5,\"name\":\"xx\",\"flag\":true,\"tags\":[1],\"meta\":{\"k\":\"v\"}}");
        when(scriptService.selectDetail(9L)).thenReturn(script);
        long toolId = insertToolRow("cost_tool", "成本工具", ToolDefinition.TYPE_SKILL_SCRIPT,
                9L, null, null, ToolDefinition.STATUS_ENABLED);

        ToolHandle handle = registry.resolve(toolId);
        // 名称清洗：cost.report → cost_report（function calling 安全字符）
        assertEquals("cost_report", handle.name());
        assertEquals("script:9", handle.originalRef());
        String schema = handle.jsonSchema();
        assertTrue(schema.contains("\"integer\""), schema);
        assertTrue(schema.contains("\"string\""), schema);
        assertTrue(schema.contains("\"boolean\""), schema);
        assertTrue(schema.contains("\"array\""), schema);
        assertTrue(schema.contains("\"object\""), schema);
        assertTrue(schema.contains("样例值"), schema);
    }

    @Test
    void skillScriptExecuteWrapsOutput() throws Exception {
        when(scriptService.selectDetail(9L)).thenReturn(script("cost.report", "{}"));
        long toolId = insertToolRow("cost_tool", "成本工具", ToolDefinition.TYPE_SKILL_SCRIPT,
                9L, null, null, ToolDefinition.STATUS_ENABLED);

        // stdout 合法 JSON → {exitCode, output:{...}}（Map.of 无序，按字段断言）
        when(scriptService.run(eq(9L), eq("{\"name\":\"xx\"}"),
                eq(ISkillScriptService.BIZ_AGENT), eq(String.valueOf(toolId))))
                .thenReturn(ScriptResult.builder().success(true).exitCode(0)
                        .stdout("{\"sum\":42}").build());
        String jsonOut = registry.resolve(toolId).execute("{\"name\":\"xx\"}");
        assertEquals(0, mapper.readTree(jsonOut).path("exitCode").asInt());
        assertEquals("{\"sum\":42}", mapper.readTree(jsonOut).path("output").toString());
        verify(scriptService).run(eq(9L), eq("{\"name\":\"xx\"}"),
                eq(ISkillScriptService.BIZ_AGENT), eq(String.valueOf(toolId)));

        // stdout 纯文本 → {exitCode, output:"文本"}
        when(scriptService.run(eq(9L), eq("{}"),
                eq(ISkillScriptService.BIZ_AGENT), eq(String.valueOf(toolId))))
                .thenReturn(ScriptResult.builder().success(true).exitCode(0).stdout("hello").build());
        String textOut = registry.resolve(toolId).execute("{}");
        assertEquals(0, mapper.readTree(textOut).path("exitCode").asInt());
        assertEquals("hello", mapper.readTree(textOut).path("output").asText());
    }

    @Test
    void skillScriptDeletedFails() {
        long toolId = insertToolRow("cost_tool", "成本工具", ToolDefinition.TYPE_SKILL_SCRIPT,
                9L, null, null, ToolDefinition.STATUS_ENABLED);

        // 来源脚本已删除 → resolve 即失效
        when(scriptService.selectDetail(9L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> registry.resolve(toolId));
        assertTrue(ex.getMessage().contains("来源脚本已被删除"), ex.getMessage());

        // resolve 时存在、执行时被删除 → 执行报不可用
        when(scriptService.selectDetail(9L)).thenReturn(script("cost.report", "{}"),
                (SkillScript) null);
        ex = assertThrows(BusinessException.class,
                () -> registry.resolve(toolId).execute("{}"));
        assertTrue(ex.getMessage().contains("已被删除"), ex.getMessage());
    }

    // ============================ 6.5 HTTP 插件 ============================

    @Test
    void httpGetWithPathQueryAndExtract() throws Exception {
        AtomicReference<String> recorded = new AtomicReference<>();
        HttpServer server = startStubServer(recorded, 200, "{\"data\":{\"temp\":25}}");
        try {
            Map<String, Object> config = new LinkedHashMap<>();
            config.put("method", "GET");
            config.put("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/weather/{city}");
            config.put("params", List.of(
                    Map.of("name", "city", "in", "path", "required", true, "type", "string"),
                    Map.of("name", "q", "in", "query", "required", false, "type", "string")));
            config.put("extractPath", "data.temp");
            long toolId = insertToolRow("weather", "天气查询", ToolDefinition.TYPE_CUSTOM_HTTP,
                    null, httpConfig(config), null, ToolDefinition.STATUS_ENABLED);

            assertEquals("25", registry.resolve(toolId)
                    .execute("{\"city\":\"beijing\",\"q\":\"hi\"}"));
            assertTrue(recorded.get().startsWith("GET /weather/beijing?q=hi"), recorded.get());

            // 路径参数缺失 → 拒绝
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> registry.resolve(toolId).execute("{}"));
            assertTrue(ex.getMessage().contains("缺少路径参数"), ex.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpNon2xxRejected() throws Exception {
        AtomicReference<String> recorded = new AtomicReference<>();
        HttpServer server = startStubServer(recorded, 500, "{\"error\":\"boom\"}");
        try {
            Map<String, Object> config = new LinkedHashMap<>();
            config.put("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/fail");
            long toolId = insertToolRow("failing", "失败接口", ToolDefinition.TYPE_CUSTOM_HTTP,
                    null, httpConfig(config), null, ToolDefinition.STATUS_ENABLED);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> registry.resolve(toolId).execute("{}"));
            assertTrue(ex.getMessage().contains("HTTP 500"), ex.getMessage());
            assertTrue(ex.getMessage().contains("boom"), ex.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpPostBodyAndAuth() throws Exception {
        AtomicReference<String> recorded = new AtomicReference<>();
        HttpServer server = startStubServer(recorded, 200, "{\"ok\":true}");
        try {
            Map<String, Object> config = new LinkedHashMap<>();
            config.put("method", "POST");
            config.put("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/report");
            config.put("headers", Map.of("X-Token", "abc"));
            config.put("auth", Map.of("type", "bearer", "token", "t123"));
            config.put("params", List.of(Map.of("name", "title", "in", "body",
                    "required", true, "type", "string")));
            long toolId = insertToolRow("report", "上报", ToolDefinition.TYPE_CUSTOM_HTTP,
                    null, httpConfig(config), null, ToolDefinition.STATUS_ENABLED);

            assertEquals("{\"ok\":true}", registry.resolve(toolId)
                    .execute("{\"title\":\"周报\"}"));
            String seen = recorded.get();
            assertTrue(seen.startsWith("POST /report"), seen);
            assertTrue(seen.contains("body={\"title\":\"周报\"}"), seen);
            assertTrue(seen.contains("auth=Bearer t123"), seen);
            assertTrue(seen.contains("xToken=abc"), seen);
        } finally {
            server.stop(0);
        }
    }

    // ============================ 6.6 导入 / 校验 / 试运行 / 部门 ============================

    private static final String OPEN_API_DOC = """
            openapi: 3.0.0
            info:
              title: Weather API
              version: 1.0.0
            servers:
              - url: http://127.0.0.1:18000
            paths:
              /current:
                get:
                  operationId: get_weather
                  summary: 查询天气
                  parameters:
                    - name: city
                      in: query
                      required: true
                      description: 城市名
                      schema:
                        type: string
                  responses:
                    '200':
                      description: ok
              /forecast:
                post:
                  operationId: post_forecast
                  summary: 预报
                  parameters:
                    - name: days
                      in: query
                      required: false
                      schema:
                        type: integer
                  responses:
                    '200':
                      description: ok
              /history:
                delete:
                  operationId: delete_history
                  summary: 清理历史
                  responses:
                    '200':
                      description: ok
            """;

    @Test
    void openApiImportCreatesToolsAndSkipsDuplicates() {
        Map<String, Object> result = toolService.importOpenApi(OPEN_API_DOC);
        assertEquals(3, result.get("count"));
        assertEquals(3, ((List<?>) result.get("imported")).size());
        assertEquals(3, count("SELECT COUNT(1) FROM tool_definition WHERE tool_type='CUSTOM_HTTP'"));
        String config = queryValue("SELECT config_json FROM tool_definition WHERE tool_code='get_weather'");
        assertTrue(config.contains("\"method\":\"GET\""), config);
        assertTrue(config.contains("/current"), config);
        assertTrue(config.contains("\"city\""), config);

        // 重复导入 → 全部跳过
        Map<String, Object> again = toolService.importOpenApi(OPEN_API_DOC);
        assertEquals(0, again.get("count"));
        assertEquals(3, ((List<?>) again.get("skipped")).size());
        assertEquals(3, count("SELECT COUNT(1) FROM tool_definition WHERE tool_type='CUSTOM_HTTP'"));

        // 空 paths 文档 → 拒绝
        BusinessException ex = assertThrows(BusinessException.class,
                () -> toolService.importOpenApi("openapi: 3.0.0\ninfo:\n  title: t\n  version: '1'\npaths: {}\n"));
        assertTrue(ex.getMessage().contains("不含任何路径"), ex.getMessage());

        // 空内容 → 拒绝
        ex = assertThrows(BusinessException.class, () -> toolService.importOpenApi("  "));
        assertTrue(ex.getMessage().contains("不能为空"), ex.getMessage());
    }

    @Test
    void crudValidations() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", Map.of()),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition def = insertDef("WF_CRUD", graph);
        publish(def, null);

        // 编码必填
        ToolDefinition blank = new ToolDefinition();
        blank.setToolName("x");
        blank.setToolType(ToolDefinition.TYPE_CUSTOM_HTTP);
        BusinessException ex = assertThrows(BusinessException.class, () -> toolService.insertTool(blank));
        assertTrue(ex.getMessage().contains("编码不能为空"), ex.getMessage());

        // 正常注册 + 编码唯一
        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode("wf_crud");
        tool.setToolName("CRUD 工具");
        tool.setToolType(ToolDefinition.TYPE_WORKFLOW);
        tool.setRefId(def.getDefId());
        assertEquals(1, toolService.insertTool(tool));
        ToolDefinition dup = new ToolDefinition();
        dup.setToolCode("wf_crud");
        dup.setToolName("重复编码");
        dup.setToolType(ToolDefinition.TYPE_CUSTOM_HTTP);
        ex = assertThrows(BusinessException.class, () -> toolService.insertTool(dup));
        assertTrue(ex.getMessage().contains("已存在"), ex.getMessage());

        // SKILL_SCRIPT 必须带 refId
        ToolDefinition noRef = new ToolDefinition();
        noRef.setToolCode("script_no_ref");
        noRef.setToolName("脚本工具");
        noRef.setToolType(ToolDefinition.TYPE_SKILL_SCRIPT);
        ex = assertThrows(BusinessException.class, () -> toolService.insertTool(noRef));
        assertTrue(ex.getMessage().contains("必须选择来源脚本"), ex.getMessage());

        // 更新不存在的工具 / 空删除
        noRef.setToolId(999L);
        ex = assertThrows(BusinessException.class, () -> toolService.updateTool(noRef));
        assertTrue(ex.getMessage().contains("工具不存在"), ex.getMessage());
        ex = assertThrows(BusinessException.class, () -> toolService.deleteTools(List.of()));
        assertTrue(ex.getMessage().contains("请选择要删除的工具"), ex.getMessage());

        // 停用后 resolve 拒绝
        assertEquals(1, toolService.changeStatus(tool.getToolId(), ToolDefinition.STATUS_DISABLED));
        ex = assertThrows(BusinessException.class, () -> registry.resolve(tool.getToolId()));
        assertTrue(ex.getMessage().contains("已停用"), ex.getMessage());
    }

    @Test
    void testRunReportsResult() throws Exception {
        AtomicReference<String> recorded = new AtomicReference<>();
        HttpServer server = startStubServer(recorded, 200, "{\"answer\":42}");
        try {
            Map<String, Object> config = new LinkedHashMap<>();
            config.put("url", "http://127.0.0.1:" + server.getAddress().getPort() + "/answer");
            long toolId = insertToolRow("asker", "追问", ToolDefinition.TYPE_CUSTOM_HTTP,
                    null, httpConfig(config), null, ToolDefinition.STATUS_ENABLED);

            Map<String, Object> result = toolService.testRun(toolId, "{}");
            assertEquals(Boolean.TRUE, result.get("success"));
            assertTrue(String.valueOf(result.get("result")).contains("\"answer\""),
                    String.valueOf(result.get("result")));
            assertEquals("asker", result.get("toolName"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void deptScopeEnforced() {
        long toolId = insertToolRow("dept_tool", "部门工具", ToolDefinition.TYPE_CUSTOM_HTTP,
                null, httpConfig(Map.of("url", "http://127.0.0.1:9/x")), 1L,
                ToolDefinition.STATUS_ENABLED);

        // 基座默认超管 → 可用
        assertNotNull(registry.resolve(toolId));

        // 普通用户部门 1 → 可用
        loginAsDept(2L, "user1", 1L);
        assertNotNull(registry.resolve(toolId));

        // 普通用户部门 2 → 跨部门拒绝
        loginAsDept(3L, "user2", 2L);
        BusinessException ex = assertThrows(BusinessException.class, () -> registry.resolve(toolId));
        assertTrue(ex.getMessage().contains("无权使用工具"), ex.getMessage());

        // 全局工具（deptId null）对任何部门可用
        long globalId = insertToolRow("global_tool", "全局工具", ToolDefinition.TYPE_CUSTOM_HTTP,
                null, httpConfig(Map.of("url", "http://127.0.0.1:9/x")), null,
                ToolDefinition.STATUS_ENABLED);
        assertNotNull(registry.resolve(globalId));
    }
}
