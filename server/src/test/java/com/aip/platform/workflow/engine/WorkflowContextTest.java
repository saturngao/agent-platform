package com.aip.platform.workflow.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WorkflowContextTest {

    private WorkflowContext context() {
        return new WorkflowContext(null, null, new ObjectMapper());
    }

    @Test
    void rendersSimpleVariablesAndKeepsMissingPlaceholder() {
        WorkflowContext ctx = context();
        ctx.putVariable("name", "Alice");

        assertEquals("Hello Alice", ctx.render("Hello {{name}}"));
        assertEquals("Hi {{missing}}", ctx.render("Hi {{missing}}"));
        assertNull(ctx.render(null));
        assertEquals("", ctx.render(""));
    }

    @Test
    void resolvesNestedMapAndListIndexPaths() {
        WorkflowContext ctx = context();
        ctx.putVariable("user", Map.of("profile", Map.of("city", "Shanghai")));
        ctx.putVariable("items", List.of("alpha", "beta"));

        assertEquals("Shanghai", ctx.render("{{user.profile.city}}"));
        assertEquals("beta", ctx.render("{{items.1}}"));
    }

    @Test
    void serializesComplexVariablesAsJson() {
        WorkflowContext ctx = context();
        ctx.putVariable("user", Map.of("name", "Alice"));

        assertEquals("{\"name\":\"Alice\"}", ctx.render("{{user}}"));
    }
}
