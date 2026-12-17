package com.aip.platform.workflow;

import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.llm.mapper.LlmModelMapper;
import com.aip.platform.workflow.LowcodeH2Base;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 5.4 模型中心开关验收：supportTool/supportVision 编辑保存后落库更新；
 * 连通性测试链路（chat(model, messages, ...) 6 参旧签名）不受新重载影响
 * （后者由 LlmClientToolsTest.chatWithoutToolCallsKeepsTextOnly 覆盖）。
 */
class LlmModelSupportFlagsTest extends LowcodeH2Base {

    private LlmModelServiceStub service;

    /** 最小服务桩（走 MyBatis-Plus updateById 语义，避免整包依赖） */
    static class LlmModelServiceStub extends ServiceImpl<LlmModelMapper, LlmModel> {
    }

    @BeforeEach
    void initFlags() throws Exception {
        service = new LlmModelServiceStub();
        java.lang.reflect.Field bm = ServiceImpl.class.getDeclaredField("baseMapper");
        bm.setAccessible(true);
        bm.set(service, session.getMapper(LlmModelMapper.class));
    }

    private long insertModel() {
        exec("INSERT INTO llm_model (model_code, model_name, model_type, endpoint, api_key, "
                + "support_tool, support_vision, support_json, status, is_default, dept_id) VALUES "
                + "('stub', '桩模型', 'chat', 'http://127.0.0.1:1', 'k', 0, 0, 0, 0, 0, 1)");
        return count("SELECT MAX(model_id) FROM llm_model");
    }

    @Test
    void supportToolAndVisionSavedOnEdit() {
        long modelId = insertModel();

        // 编辑：开启工具与视觉
        LlmModel edit = new LlmModel();
        edit.setModelId(modelId);
        edit.setSupportTool(1);
        edit.setSupportVision(1);
        service.updateById(edit);

        assertEquals(1, Integer.valueOf(queryValue(
                "SELECT support_tool FROM llm_model WHERE model_id = " + modelId)));
        assertEquals(1, Integer.valueOf(queryValue(
                "SELECT support_vision FROM llm_model WHERE model_id = " + modelId)));

        // 再关闭：置 0 生效
        LlmModel off = new LlmModel();
        off.setModelId(modelId);
        off.setSupportTool(0);
        service.updateById(off);
        assertEquals(0, Integer.valueOf(queryValue(
                "SELECT support_tool FROM llm_model WHERE model_id = " + modelId)));
    }
}
