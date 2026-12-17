package com.aip.platform.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 任务 1.6 验证（可本地执行部分）：application.yml 解析无语法错误，
 * 低代码升级新增的配置键全部存在且取值正确。
 *
 * <p>完整验证（启动日志打印新配置且无绑定错误）需在可连数据库的环境执行，
 * 由部署阶段补充。</p>
 */
class ApplicationYamlLoadTest {

    @Test
    void lowcodeConfigSectionsPresent() throws Exception {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application.yml",
                new ClassPathResource("application.yml"));
        assertFalse(sources.isEmpty());

        EnvironmentEnvironmentProbe probe = new EnvironmentEnvironmentProbe();
        for (PropertySource<?> source : sources) {
            if (source.getSource() instanceof java.util.Map) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> map = (java.util.Map<String, Object>) source.getSource();
                map.forEach(probe::put);
            }
        }

        // platform.workflow.executor.*
        assertEquals("8", probe.get("platform.workflow.executor.core-pool-size"));
        assertEquals("32", probe.get("platform.workflow.executor.max-pool-size"));
        assertEquals("200", probe.get("platform.workflow.executor.queue-capacity"));
        // platform.skill.python.sandbox.*（默认收紧）
        assertEquals("true", probe.get("platform.skill.python.sandbox.enabled"));
        assertEquals("", probe.get("platform.skill.python.sandbox.net-allowlist"));
        assertEquals("512", probe.get("platform.skill.python.sandbox.mem-limit-mb"));
        assertEquals("30", probe.get("platform.skill.python.sandbox.cpu-limit-sec"));
        assertEquals("4", probe.get("platform.skill.python.sandbox.global-concurrency"));
        assertEquals("2", probe.get("platform.skill.python.sandbox.per-user-concurrency"));
        assertEquals("60", probe.get("platform.skill.python.sandbox.queue-wait-sec"));
        // platform.publish.audit-enabled
        assertEquals("false", probe.get("platform.publish.audit-enabled"));
        // platform.agent.max-tool-rounds
        assertEquals("5", probe.get("platform.agent.max-tool-rounds"));
    }

    /** 简单键值容器（扁平化后的属性表） */
    static class EnvironmentEnvironmentProbe {
        private final java.util.Map<String, String> values = new java.util.HashMap<>();

        void put(String key, Object value) {
            if (value != null) {
                values.put(key, String.valueOf(value));
            }
        }

        String get(String key) {
            return values.get(key);
        }

        void assertAllPresent() {
            assertNotNull(values);
        }
    }
}
