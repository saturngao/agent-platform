package com.aip.platform.jira.util;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * JIRA CSV 读写工具（spec reporting：Issue 导入导出）
 *
 * <p>写出：UTF-8 with BOM（Excel 打开中文不乱码）+ RFC4180 转义
 * （含逗号/引号/换行的字段用双引号包裹，双引号转义为两个双引号），行分隔符 CRLF。</p>
 */
public final class JiraCsv {

    /** UTF-8 BOM：EF BB BF */
    public static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** RFC4180：单次导入数据行上限（spec：导入上限单次 1000 行） */
    public static final int IMPORT_MAX_ROWS = 1000;

    private JiraCsv() {
    }

    /**
     * 单元格转义：包含逗号、双引号、换行（CR/LF）时用双引号包裹，内部双引号翻倍
     */
    public static String escape(String cell) {
        if (cell == null || cell.isEmpty()) {
            return "";
        }
        boolean needQuote = cell.indexOf(',') >= 0 || cell.indexOf('"') >= 0
                || cell.indexOf('\n') >= 0 || cell.indexOf('\r') >= 0;
        if (!needQuote) {
            return cell;
        }
        return '"' + cell.replace("\"", "\"\"") + '"';
    }

    /**
     * 行集合 → CSV 字节（BOM + CRLF），编码 UTF-8
     */
    public static byte[] toCsvBytes(List<String[]> rows) {
        StringBuilder sb = new StringBuilder();
        for (String[] row : rows) {
            if (row == null) {
                continue;
            }
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(escape(row[i]));
            }
            sb.append("\r\n");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(UTF8_BOM);
        out.writeBytes(sb.toString().getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    /**
     * 去掉 UTF-8 BOM 头（导入容错：带/不带 BOM 的文件均可解析）
     */
    public static byte[] stripBom(byte[] bytes) {
        if (bytes != null && bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            byte[] rest = new byte[bytes.length - 3];
            System.arraycopy(bytes, 3, rest, 0, rest.length);
            return rest;
        }
        return bytes;
    }
}
