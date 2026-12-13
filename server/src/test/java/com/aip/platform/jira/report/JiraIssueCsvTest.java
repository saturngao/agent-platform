package com.aip.platform.jira.report;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.util.JiraCsv;
import com.aip.platform.knowledge.parser.CsvParser;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CSV 导入导出 H2 集成测试（任务 10.3/10.4/10.5，spec reporting）
 *
 * <p>覆盖：导出与查询一致（BOM/转义/中文）、JQL 导出链路、导入成功（编号/字段解析）、
 * 第 57 行失败整批不落库、1000 行上限、逐行错误报告（行号 + 列名）、模板下载。</p>
 */
class JiraIssueCsvTest extends JiraReportH2Base {

    private static final String HEADER_LINE = "标题,类型,优先级,经办人,预估工时,截止日期,描述";

    // ==================== 导出 ====================

    /** 导出内容与筛选结果一致：BOM + 行数 + 转义 + 中文不乱码（spec 导出筛选结果场景） */
    @Test
    void exportMatchesQueryWithBomAndEscaping() {
        seedExportIssues();
        JiraIssue q = new JiraIssue();
        q.setProjectId(1L);
        byte[] csv = transferService().exportCsv(q, null);

        // UTF-8 with BOM
        assertTrue((csv[0] & 0xFF) == 0xEF && (csv[1] & 0xFF) == 0xBB && (csv[2] & 0xFF) == 0xBF,
                "导出 CSV 缺少 BOM");
        String text = new String(csv, 3, csv.length - 3, StandardCharsets.UTF_8);

        // 列头
        String firstLine = text.substring(0, text.indexOf("\r\n"));
        assertTrue(firstLine.contains("编号"));
        assertTrue(firstLine.contains("标题"));
        assertTrue(firstLine.contains("Sprint"));
        assertTrue(firstLine.contains("创建时间"));

        // 行数与筛选结果一致（3 行数据 + 1 列头），中文正常
        List<String[]> rows = parse(csv);
        assertEquals(4, rows.size());
        assertTrue(text.contains("登录页 500 报错"));
        // 含逗号/引号的字段正确转义（RFC4180）：标题在「编号, 项目」后第 3 列
        String[] special = rows.stream()
                .filter(r -> r.length > 2 && "含逗号,与\"引号\"标题".equals(r[2]))
                .findFirst().orElse(null);
        assertNotNull(special, "含特殊字符的行未被解析还原");
        assertEquals("李四", special[6]);
        // 拼接后的转义形态可再被 RFC4180 解析回原文（往返一致）
        assertTrue(text.contains("\"含逗号,与\"\"引号\"\"标题\""), "含逗号/引号字段未按 RFC4180 转义");
    }

    /** JQL 导出与搜索同一链路：行数一致 */
    @Test
    void exportWithJqlMatchesSearch() {
        seedExportIssues();
        byte[] csv = transferService().exportCsv(new JiraIssue(), "project = NRM");
        List<String[]> rows = parse(csv);
        assertEquals(4, rows.size(), "JQL 导出行数应与搜索结果一致（列头 + 3 条）");
    }

    /** 筛选条件生效：仅导出匹配优先级的行 */
    @Test
    void exportWithFilter() {
        seedExportIssues();
        JiraIssue q = new JiraIssue();
        q.setProjectId(1L);
        q.setPriority("HIGH");
        byte[] csv = transferService().exportCsv(q, null);
        List<String[]> rows = parse(csv);
        assertEquals(2, rows.size());
        assertTrue(rows.get(1)[5].equals("HIGH"));
    }

    // ==================== 模板 ====================

    /** 模板下载：BOM + 列头 + 示例行（spec：提供模板下载） */
    @Test
    void importTemplateContent() {
        byte[] template = transferService().importTemplate();
        assertTrue((template[0] & 0xFF) == 0xEF, "模板缺少 BOM");
        List<String[]> rows = parse(template);
        assertEquals(2, rows.size());
        assertArrayEquals(new String[]{"标题", "类型", "优先级", "经办人", "预估工时", "截止日期", "描述"},
                rows.get(0));
        assertTrue(rows.get(1)[0].contains("示例"));
    }

    // ==================== 导入：成功 ====================

    /** 全部合法：走完整创建链路，编号连续、字段解析正确（类型/优先级/经办人/工时/日期/描述） */
    @Test
    void importSuccessCreatesIssuesWithNumbers() {
        String csv = HEADER_LINE + "\r\n"
                + "登录页 500,缺陷,HIGH,zhangwei,8,2030-12-31,复现: 打开登录页\r\n"
                + "昵称解析与缺省日期,故事,medium,张伟,2.5,,无截止日期\r\n"
                + "缺省值,,,,,," ;
        Map<String, Object> result = transferService().importCsv(1L, file(csv));
        assertEquals(3, ((Number) result.get("imported")).intValue());

        @SuppressWarnings("unchecked")
        List<String> issueNos = (List<String>) result.get("issueNos");
        assertEquals(List.of("NRM-1", "NRM-2", "NRM-3"), issueNos);
        assertEquals(3L, count("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"));

        // 行 1：字段逐项核对（注意 RFC4180 解析已还原「中文标题含,逗号」整列）
        String[] row1 = {"NRM-1", "登录页 500", "缺陷", "HIGH", "8", "2030-12-31", "复现: 打开登录页"};
        assertEquals(row1[1], queryValue("SELECT title FROM jira_issue WHERE issue_no = 'NRM-1'"));
        assertEquals("32", queryValue("SELECT issue_type_id FROM jira_issue WHERE issue_no = 'NRM-1'"));
        assertEquals("HIGH", queryValue("SELECT priority FROM jira_issue WHERE issue_no = 'NRM-1'"));
        assertEquals("2", queryValue("SELECT assignee_id FROM jira_issue WHERE issue_no = 'NRM-1'"));
        assertEquals("8.0", queryValue("SELECT estimate_hours FROM jira_issue WHERE issue_no = 'NRM-1'"));
        assertEquals("2030-12-31", queryValue("SELECT due_date FROM jira_issue WHERE issue_no = 'NRM-1'"));

        // 行 2：昵称「张伟」解析为同一用户；空截止日期
        assertEquals("2", queryValue("SELECT assignee_id FROM jira_issue WHERE issue_no = 'NRM-2'"));
        assertEquals(null, queryValue("SELECT due_date FROM jira_issue WHERE issue_no = 'NRM-2'"));

        // 行 3：全缺省 → 默认优先级 + 第一个启用类型 + 未指派
        assertEquals("MEDIUM", queryValue("SELECT priority FROM jira_issue WHERE issue_no = 'NRM-3'"));
        assertEquals("31", queryValue("SELECT issue_type_id FROM jira_issue WHERE issue_no = 'NRM-3'"));
        assertEquals(null, queryValue("SELECT assignee_id FROM jira_issue WHERE issue_no = 'NRM-3'"));
        // 默认状态 = 项目第一个待办状态
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_no = 'NRM-3'"));
    }

    /** 引号包裹的含逗号字段按 RFC4180 解析为单列 */
    @Test
    void importQuotedCellWithComma() {
        String csv = HEADER_LINE + "\r\n"
                + "\"标题,含逗号\",缺陷,HIGH,zhangwei,8,,desc";
        transferService().importCsv(1L, file(csv));
        assertEquals("标题,含逗号", queryValue("SELECT title FROM jira_issue WHERE issue_no = 'NRM-1'"));
    }

    /** 模板示例行自动跳过 */
    @Test
    void importSkipsTemplateExampleRow() {
        byte[] template = transferService().importTemplate();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> transferService().importCsv(1L, new MockMultipartFile(
                        "file", "t.csv", "text/csv", template)));
        assertTrue(ex.getMessage().contains("没有数据行"), "示例行应被跳过，模板原样导入应提示无数据行");
    }

    // ==================== 导入：失败整批回滚 ====================

    /** spec 整批失败回滚场景：100 行中第 57 行经办人不存在 → 不创建任何 Issue，返回第 57 行错误 */
    @Test
    void importFailsWholeBatchOnRow57() {
        StringBuilder csv = new StringBuilder(HEADER_LINE).append("\r\n");
        for (int i = 1; i <= 100; i++) {
            String assignee = i == 57 ? "不存在的用户" : "zhangwei";
            csv.append("第").append(i).append("条,缺陷,MEDIUM,").append(assignee).append(",2,,desc\r\n");
        }
        BusinessException ex = assertThrows(BusinessException.class,
                () -> transferService().importCsv(1L, file(csv.toString())));
        assertTrue(ex.getMessage().contains("第57行"), "错误报告必须带行号：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("[经办人]"), "错误报告必须带列名：" + ex.getMessage());
        // 整批回滚：任何 Issue 都不落库
        assertEquals(0L, count("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"));
        assertEquals("0", queryValue("SELECT issue_seq FROM jira_project WHERE project_id = 1"));
    }

    /** 逐行校验错误：必填/枚举/长度/格式各列（错误带行号与列名） */
    @Test
    void importValidatesEachColumn() {
        // 第 1 行优先级非法
        BusinessException ex = assertThrows(BusinessException.class, () -> transferService().importCsv(1L, file(
                HEADER_LINE + "\r\n标题,缺陷,URGENT,zhangwei,8,,x")));
        assertTrue(ex.getMessage().contains("[优先级]"));

        // 第 2 行类型不存在（第 1 行合法也不落库）
        ex = assertThrows(BexType(), () -> transferService().importCsv(1L, file(
                HEADER_LINE + "\r\n合法,缺陷,MEDIUM,zhangwei,8,,x\r\n第二,不存在类型,MEDIUM,,8,,x")));
        assertTrue(ex.getMessage().contains("第2行"));
        assertTrue(ex.getMessage().contains("[类型]"));
        assertEquals(0L, count("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"));

        // 标题必填
        ex = assertThrows(BexType(), () -> transferService().importCsv(1L, file(
                HEADER_LINE + "\r\n,缺陷,MEDIUM,zhangwei,8,,x")));
        assertTrue(ex.getMessage().contains("[标题]"));

        // 预估工时非法
        ex = assertThrows(BexType(), () -> transferService().importCsv(1L, file(
                HEADER_LINE + "\r\n标题,缺陷,MEDIUM,zhangwei,abc,,x")));
        assertTrue(ex.getMessage().contains("[预估工时]"));

        // 日期格式非法
        ex = assertThrows(BexType(), () -> transferService().importCsv(1L, file(
                HEADER_LINE + "\r\n标题,缺陷,MEDIUM,zhangwei,8,2030/12/31,x")));
        assertTrue(ex.getMessage().contains("[截止日期]"));
    }

    /** 1000 行上限：1001 行被拒（spec：导入上限单次 1000 行） */
    @Test
    void importRejectsMoreThan1000Rows() {
        StringBuilder csv = new StringBuilder(HEADER_LINE).append("\r\n");
        for (int i = 1; i <= 1001; i++) {
            csv.append("批量").append(i).append(",缺陷,MEDIUM,zhangwei,1,,x\r\n");
        }
        BusinessException ex = assertThrows(BexType(),
                () -> transferService().importCsv(1L, file(csv.toString())));
        assertTrue(ex.getMessage().contains("1000"));
        assertEquals(0L, count("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"));
    }

    /** 恰好 1000 行：可导入（边界） */
    @Test
    void importAcceptsExactly1000Rows() {
        StringBuilder csv = new StringBuilder(HEADER_LINE).append("\r\n");
        for (int i = 1; i <= 1000; i++) {
            csv.append("批量").append(i).append(",缺陷,MEDIUM,zhangwei,1,,x\r\n");
        }
        Map<String, Object> result = transferService().importCsv(1L, file(csv.toString()));
        assertEquals(1000, ((Number) result.get("imported")).intValue());
        assertEquals(1000L, count("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"));
        // 编号连续：NRM-1 .. NRM-1000（按标题定位，避开跨测试残留的自增 ID）
        assertEquals("NRM-1000", queryValue(
                "SELECT issue_no FROM jira_issue WHERE title = '批量1000'"));
        assertEquals("NRM-1", queryValue(
                "SELECT issue_no FROM jira_issue WHERE title = '批量1'"));
    }

    /** 模板列头校验：非模板文件被拒 */
    @Test
    void importRejectsNonTemplateFile() {
        BusinessException ex = assertThrows(BexType(),
                () -> transferService().importCsv(1L, file("a,b,c\r\n1,2,3\r\n")));
        assertTrue(ex.getMessage().contains("模板"));
    }

    // ==================== 种子与工具 ====================

    private void seedExportIssues() {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " description, assignee_id, assignee_name, reporter_id, priority, estimate_hours, remaining_hours,"
                + " create_time, del_flag) VALUES "
                + "(101, 'NRM-1', 1, 32, 11, '登录页 500 报错', '复现步骤', 2, '张伟', 1, 'HIGH', 8.0, 8.0,"
                + " '2026-12-10 09:00:00', 0),"
                + "(102, 'NRM-2', 1, 31, 12, '含逗号,与\"引号\"标题', '第一行\n第二行', 3, '李四', 1, 'MEDIUM', 2.5, 2.5,"
                + " '2026-12-11 09:00:00', 0),"
                + "(103, 'NRM-3', 1, 31, 13, '已完成项', NULL, NULL, NULL, NULL, 'LOW', NULL, NULL,"
                + " '2026-12-12 09:00:00', 0)");
    }

    private static MockMultipartFile file(String csv) {
        return new MockMultipartFile("file", "import.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String[]> parse(byte[] csv) {
        try {
            return CsvParser.parseRows(new ByteArrayInputStream(JiraCsv.stripBom(csv)), ',');
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Class<BusinessException> BexType() {
        return BusinessException.class;
    }
}
