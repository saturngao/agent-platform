package com.aip.platform.knowledge.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class VectorUtilTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void cosineHandlesInvalidAndZeroVectors() {
        assertEquals(0d, VectorUtil.cosine(null, new float[]{1f}), 0d);
        assertEquals(0d, VectorUtil.cosine(new float[0], new float[]{1f}), 0d);
        assertEquals(0d, VectorUtil.cosine(new float[]{1f, 2f}, new float[]{1f}), 0d);
        assertEquals(0d, VectorUtil.cosine(new float[]{0f, 0f}, new float[]{1f, 2f}), 0d);
    }

    @Test
    void cosineComputesOrthogonalAndIdenticalVectors() {
        assertEquals(0d, VectorUtil.cosine(new float[]{1f, 0f}, new float[]{0f, 1f}), 1e-9);
        assertEquals(1d, VectorUtil.cosine(new float[]{1f, 2f, 3f}, new float[]{1f, 2f, 3f}), 1e-9);
    }

    @Test
    void serializesAndDeserializesVectors() {
        assertNull(VectorUtil.toJson(null));
        assertNull(VectorUtil.toJson(new float[0]));

        String json = VectorUtil.toJson(new float[]{0.5f, 1f, 2f});

        assertEquals("[0.5,1.0,2.0]", json);
        assertArrayEquals(new float[]{0.5f, 1f, 2f}, VectorUtil.fromJson(json, mapper), 0f);
    }

    @Test
    void returnsNullForBlankEmptyOrMalformedJson() {
        assertNull(VectorUtil.fromJson(null, mapper));
        assertNull(VectorUtil.fromJson("  ", mapper));
        assertNull(VectorUtil.fromJson("[]", mapper));
        assertNull(VectorUtil.fromJson("not-json", mapper));
    }
}
