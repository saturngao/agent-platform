package com.aip.platform.workflow;

import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * 测试用 LlmClient 桩（JDK 25 Mockito 无法 inline mock，走子类覆写）
 *
 * <p>固定返回 {@link #response}；记录最近一次收到的消息列表供断言。</p>
 */
public class RecordingLlmTestClient extends LlmClient {

    /** 下次 chat 的返回 */
    public volatile LlmResponse response;

    /** 最近一次 chat 的消息 */
    public volatile List<LlmMessage> lastMessages;

    public RecordingLlmTestClient() {
        super(new ObjectMapper(), null, null);
    }

    @Override
    public LlmResponse chat(LlmModel model, List<LlmMessage> messages,
                             Double temperature, Integer maxTokens, String bizType, String bizId) {
        this.lastMessages = messages;
        return response == null ? LlmResponse.fail("测试桩未设置返回") : response;
    }

    @Override
    public LlmModel getOrLoadModel(Long modelId) {
        LlmModel model = new LlmModel();
        model.setModelId(modelId == null ? 1L : modelId);
        model.setModelName("测试模型");
        model.setSupportJson(1);
        model.setSupportVision(0);
        model.setStatus(0);
        return model;
    }
}
