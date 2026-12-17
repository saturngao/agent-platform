package com.aip.platform.llm.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 提供给模型的工具定义（function calling，5.2）
 *
 * <p>OpenAI 协议形态：{@code {"type":"function","function":{"name","description","parameters"}}}。
 * {@code name} 必须已按 function calling 约束清洗（{@code ^[a-zA-Z0-9_-]{1,64}$}，
 * 清洗方在 ToolRegistry/ToolHandle 侧完成）。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolSpec implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 工具名（清洗后，符合命名约束） */
    private String name;

    /** 用途说明（决定模型何时调用） */
    private String description;

    /** 入参 JSON Schema（字符串形式） */
    private String parametersJson;

    public static ToolSpec of(String name, String description, String parametersJson) {
        return ToolSpec.builder().name(name).description(description)
                .parametersJson(parametersJson).build();
    }
}
