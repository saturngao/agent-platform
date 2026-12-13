package com.aip.platform.jira.report;

import com.aip.platform.jira.util.JiraCsv;
import com.aip.platform.knowledge.parser.CsvParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSV 编码/转义单元测试（任务 10.5，spec reporting）
 *
 * <p>覆盖：RFC4180 转义（逗号/引号/换行）、UTF-8 with BOM、CRLF 行分隔、
 * 写出 → 解析往返一致。</p>
 */
class JiraCsvTest {

    @Test
    void escapePlainCellUnchanged() {
        assertEquals("普通文本", JiraCsv.escape("普通文本"));
        assertEquals("", JiraCsv.escape(null));
        assertEquals("", JiraCsv.escape(""));
        assertEquals("NRM-12 登录报错", JiraCsv.escape("NRM-12 登录报错"));
    }

    @Test
    void escapeCommaQuoteAndNewline() {
        assertEquals("\"a,b\"", JiraCsv.escape("a,b"));
        assertEquals("\"他说\"\"你好\"\"\"", JiraCsv.escape("他说\"你好\""));
        assertEquals("\"line1\nline2\"", JiraCsv.escape("line1\nline2"));
        assertEquals("\"标题, 含逗号与\"\"引号\"\"\"", JiraCsv.escape("标题, 含逗号与\"引号\""));
        assertEquals("\"带\r\n换行\"", JiraCsv.escape("带\r\n换行"));
    }

    @Test
    void toCsvBytesWithBomAndCrLf() {
        byte[] bytes = JiraCsv.toCsvBytes(List.of(
                new String[]{"编号", "标题"},
                new String[]{"NRM-1", "普通"}));
        // UTF-8 BOM：EF BB BF（Excel 中文不乱码）
        assertTrue((bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF,
                "缺少 UTF-8 BOM");
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertEquals("编号,标题\r\nNRM-1,普通\r\n", text);
    }

    @Test
    void roundTripWithSpecialCharacters() throws Exception {
        List<String[]> rows = List.of(
                new String[]{"编号", "标题", "描述"},
                new String[]{"NRM-1", "含逗号,的标题", "普通描述"},
                new String[]{"NRM-2", "含\"引号\"的标题", "含,逗号\"\"和\n换行"},
                new String[]{"NRM-3", "多行\n描述\r\n第二行", "结尾"});
        byte[] bytes = JiraCsv.toCsvBytes(rows);
        // 去 BOM 后按 RFC4180 解析，单元格内容应完全还原
        List<String[]> parsed = CsvParser.parseRows(
                new ByteArrayInputStream(JiraCsv.stripBom(bytes)), ',');
        assertEquals(rows.size(), parsed.size());
        for (int i = 0; i < rows.size(); i++) {
            assertArrayEquals(rows.get(i), parsed.get(i), "第" + (i + 1) + "行往返不一致");
        }
    }

    @Test
    void stripBomToleratesBoth() {
        byte[] noBom = "a,b".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(noBom, JiraCsv.stripBom(noBom));
        byte[] withBom = new byte[noBom.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(noBom, 0, withBom, 3, noBom.length);
        assertArrayEquals(noBom, JiraCsv.stripBom(withBom));
    }

    @Test
    void parseQuotedCellWithEmbeddedSeparator() throws Exception {
        List<String[]> parsed = CsvParser.parseRows(new ByteArrayInputStream(
                "\"x,y\",plain".getBytes(StandardCharsets.UTF_8)), ',');
        assertEquals(1, parsed.size());
        assertEquals(Arrays.asList("x,y", "plain"), Arrays.asList(parsed.get(0)));
    }
}
