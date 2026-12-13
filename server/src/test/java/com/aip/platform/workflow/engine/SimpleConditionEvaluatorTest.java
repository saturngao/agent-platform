package com.aip.platform.workflow.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SimpleConditionEvaluatorTest {

    private WorkflowContext context() {
        return new WorkflowContext(null, null, new ObjectMapper());
    }

    @Test
    void returnsFalseForNullOrEmptyExpressionOrContext() {
        WorkflowContext ctx = context();

        assertFalse(SimpleConditionEvaluator.matches(null, ctx));
        assertFalse(SimpleConditionEvaluator.matches("   ", ctx));
        assertFalse(SimpleConditionEvaluator.matches("true", null));
    }

    @Test
    void evaluatesNullAndLiteralComparisons() {
        WorkflowContext ctx = context();

        assertTrue(SimpleConditionEvaluator.matches("{{missing}} == null", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{missing}} != null", ctx));

        ctx.putVariable("status", "active");
        assertTrue(SimpleConditionEvaluator.matches("{{status}} == 'active'", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{status}} != \"done\"", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{status}} == done", ctx));
    }

    @Test
    void evaluatesNumericComparisons() {
        WorkflowContext ctx = context();
        ctx.putVariable("score", 5);

        assertTrue(SimpleConditionEvaluator.matches("{{score}} > 3", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{score}} >= 5", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{score}} <= 5", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{score}} == 5", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{score}} != 6", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{score}} < 5", ctx));
    }

    @Test
    void evaluatesLogicalCombinations() {
        WorkflowContext ctx = context();
        ctx.putVariable("score", 5);
        ctx.putVariable("status", "active");

        assertTrue(SimpleConditionEvaluator.matches("{{score}} > 3 && {{status}} == 'active'", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{score}} > 10 || {{status}} == 'active'", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{score}} > 10 && {{status}} == 'active'", ctx));
        assertTrue(SimpleConditionEvaluator.matches("true || {{score}} > 10", ctx));
    }

    @Test
    void evaluatesSingleVariableTruthiness() {
        WorkflowContext ctx = context();

        ctx.putVariable("enabled", true);
        ctx.putVariable("disabled", false);
        ctx.putVariable("zero", 0);
        ctx.putVariable("empty", List.of());
        ctx.putVariable("items", List.of("x"));

        assertTrue(SimpleConditionEvaluator.matches("{{enabled}}", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{disabled}}", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{zero}}", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{empty}}", ctx));
        assertTrue(SimpleConditionEvaluator.matches("{{items}}", ctx));
        assertFalse(SimpleConditionEvaluator.matches("{{missing}}", ctx));
    }

    @Test
    void fallsBackToFalseWhenEvaluationThrows() {
        WorkflowContext broken = mock(WorkflowContext.class);
        when(broken.getVariable("boom")).thenThrow(new IllegalStateException("boom"));

        assertFalse(SimpleConditionEvaluator.matches("{{boom}} == null", broken));
    }
}
