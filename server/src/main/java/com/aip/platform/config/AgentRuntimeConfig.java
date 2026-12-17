package com.aip.platform.config;

import com.aip.platform.agent.runtime.AgentRuntime;
import com.aip.platform.agent.runtime.NativeToolCallStrategy;
import com.aip.platform.agent.runtime.PromptToolCallStrategy;
import com.aip.platform.llm.client.LlmClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 智能体运行时 Bean 装配（orchestration / tool-calling spec）
 *
 * <p>{@link AgentRuntime} 构造器带 int 轮数参数、两个策略类为纯类型，
 * 无法被组件扫描自动装配，统一在此注册，供 {@code ChatModeRunner}
 * （@Component）构造注入。</p>
 */
@Configuration
public class AgentRuntimeConfig {

    /** 智能体自主循环（工具调用轮数上限来自 platform.agent.max-tool-rounds） */
    @Bean
    public AgentRuntime agentRuntime(LlmClient llmClient, ObjectMapper objectMapper,
                                      @Value("${platform.agent.max-tool-rounds:5}") int maxToolRounds) {
        return new AgentRuntime(llmClient, objectMapper, maxToolRounds);
    }

    /** 原生 function calling 策略（模型 support_tool=1） */
    @Bean
    public NativeToolCallStrategy nativeToolCallStrategy(LlmClient llmClient) {
        return new NativeToolCallStrategy(llmClient);
    }

    /** 提示词降级策略（模型未标记 support_tool） */
    @Bean
    public PromptToolCallStrategy promptToolCallStrategy(LlmClient llmClient, ObjectMapper objectMapper) {
        return new PromptToolCallStrategy(llmClient, objectMapper);
    }
}
