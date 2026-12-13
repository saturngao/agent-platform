package com.aip.platform.jira.automation;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;
import cn.hutool.core.util.StrUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 转迁规则条件表达式：受限 DSL（白名单字段 + 有限运算符），纯 Java 解析与求值，不进 SQL。
 *
 * <p>语法（大小写不敏感）：</p>
 * <pre>
 * expr := cond ( AND cond )*                // 仅支持 and 连接
 * cond := field '=' value
 *       | field '!=' value
 *       | field IS [NOT] EMPTY
 * field := priority | assignee | reporter | status | issue_type | title | epic | component
 * value := '非空字符串' | 非空标识符（字母/数字/下划线/点/连字符）
 * </pre>
 *
 * <p>防注入：词法层面只接受白名单 token；数字字面量（如 {@code 1=1}）、
 * 关键字 {@code OR}、空字符串 {@code ''}、注释/分号/括号等一律拒绝并返回
 * "条件表达式不合法"。用户输入永不进入 SQL 文本。</p>
 */
public final class JiraConditionExpr {

    private JiraConditionExpr() {
    }

    /** 条件字段白名单（对应 Issue 展示值） */
    public static final Set<String> FIELDS = Set.of(
            "priority", "assignee", "reporter", "status", "issue_type", "title", "epic", "component");

    /** 运算符 */
    private static final String OP_EQ = "=";
    private static final String OP_NE = "!=";

    // ==================== AST ====================

    /** 表达式节点 */
    public sealed interface Node permits Comparison, EmptyCheck, Conjunction {
    }

    /** 单条比较：field op value */
    public record Comparison(String field, String operator, String value) implements Node {
    }

    /** 为空 / 非空检查 */
    public record EmptyCheck(String field, boolean negated) implements Node {
    }

    /** and 连接 */
    public record Conjunction(List<Node> parts) implements Node {
    }

    // ==================== 对外入口 ====================

    /**
     * 解析并校验条件表达式；不合法抛业务异常（"条件表达式不合法：..."）
     */
    public static Node parse(String expr) {
        if (StrUtil.isBlank(expr)) {
            throw new BusinessException("条件表达式不合法：不能为空");
        }
        List<Token> tokens = tokenize(expr.trim());
        Parser parser = new Parser(tokens);
        Node node = parser.parseExpr();
        if (!parser.eof()) {
            throw new BusinessException("条件表达式不合法：存在多余内容「" + parser.rest() + "」");
        }
        return node;
    }

    /**
     * 对 Issue 展示值求值（空白/缺失按空处理）
     */
    public static boolean evaluate(Node node, JiraIssue issue) {
        return evaluate(node, issueValues(issue));
    }

    /**
     * 对字段值映射求值；= / != 比较忽略大小写，实际值为空时 = 与 != 均为假（空判定请用 IS [NOT] EMPTY）
     */
    public static boolean evaluate(Node node, Map<String, String> values) {
        if (node instanceof Conjunction c) {
            for (Node part : c.parts()) {
                if (!evaluate(part, values)) {
                    return false;
                }
            }
            return true;
        }
        if (node instanceof EmptyCheck e) {
            String v = values.get(e.field());
            boolean empty = StrUtil.isBlank(v);
            return e.negated() != empty;
        }
        if (node instanceof Comparison cmp) {
            String actual = values.get(cmp.field());
            if (StrUtil.isBlank(actual)) {
                return false;
            }
            boolean eq = actual.trim().equalsIgnoreCase(cmp.value().trim());
            return OP_EQ.equals(cmp.operator()) == eq;
        }
        throw new BusinessException("条件表达式不合法：未知节点");
    }

    /**
     * Issue → 条件字段取值（展示值；自动化条件 JSON 与条件表达式共用同一取值口径）
     */
    public static Map<String, String> issueValues(JiraIssue issue) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("priority", issue.getPriority());
        values.put("assignee", issue.getAssigneeName());
        values.put("reporter", issue.getReporterName());
        values.put("status", issue.getStatusName());
        values.put("issue_type", issue.getTypeName());
        values.put("title", issue.getTitle());
        values.put("epic", issue.getEpicName());
        values.put("component", issue.getComponentName());
        return values;
    }

    // ==================== 词法 ====================

    private record Token(String type, String text) {
        static final String IDENT = "IDENT";
        static final String STRING = "STRING";
        static final String OP = "OP";
        static final String AND = "AND";
        static final String IS = "IS";
        static final String NOT = "NOT";
        static final String EMPTY = "EMPTY";
    }

    private static List<Token> tokenize(String expr) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int n = expr.length();
        while (i < n) {
            char c = expr.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                // 引号字符串：仅允许成对、非空、内部不含引号（无转义语义）
                char quote = c;
                int end = expr.indexOf(quote, i + 1);
                if (end <= i + 1) {
                    throw new BusinessException("条件表达式不合法：字符串为空或引号不闭合");
                }
                String inner = expr.substring(i + 1, end);
                if (inner.indexOf(quote) >= 0 || inner.indexOf('=') >= 0 || inner.indexOf(';') >= 0) {
                    throw new BusinessException("条件表达式不合法：字符串内容不合法");
                }
                tokens.add(new Token(Token.STRING, inner));
                i = end + 1;
                continue;
            }
            if (c == '=') {
                // = / == 均视为等于
                if (i + 1 < n && expr.charAt(i + 1) == '=') {
                    i += 2;
                } else {
                    i += 1;
                }
                tokens.add(new Token(Token.OP, OP_EQ));
                continue;
            }
            if (c == '!') {
                if (i + 1 < n && expr.charAt(i + 1) == '=') {
                    tokens.add(new Token(Token.OP, OP_NE));
                    i += 2;
                    continue;
                }
                throw new BusinessException("条件表达式不合法：非法运算符「!」");
            }
            if (Character.isLetter(c)) {
                int j = i;
                while (j < n && (Character.isLetterOrDigit(expr.charAt(j)) || expr.charAt(j) == '_'
                        || expr.charAt(j) == '-' || expr.charAt(j) == '.')) {
                    j++;
                }
                String word = expr.substring(i, j);
                String lower = word.toLowerCase(Locale.ROOT);
                switch (lower) {
                    case "and" -> tokens.add(new Token(Token.AND, word));
                    case "is" -> tokens.add(new Token(Token.IS, word));
                    case "not" -> tokens.add(new Token(Token.NOT, word));
                    case "empty" -> tokens.add(new Token(Token.EMPTY, word));
                    // OR 及其它关键字一律拒绝（spec 注入场景：assignee = '' OR 1=1）
                    default -> tokens.add(new Token(Token.IDENT, word));
                }
                i = j;
                continue;
            }
            // 数字、括号、分号、注释等其余字符全部拒绝（1=1 / OR 1=1 注入样例）
            throw new BusinessException("条件表达式不合法：非法字符「" + c + "」");
        }
        return tokens;
    }

    // ==================== 语法 ====================

    private static final class Parser {
        private final List<Token> tokens;
        private int pos;

        Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        boolean eof() {
            return pos >= tokens.size();
        }

        String rest() {
            StringBuilder sb = new StringBuilder();
            for (int k = pos; k < tokens.size(); k++) {
                sb.append(tokens.get(k).text());
            }
            return sb.toString();
        }

        private Token peek() {
            return eof() ? null : tokens.get(pos);
        }

        private Token next() {
            Token t = peek();
            if (t == null) {
                throw new BusinessException("条件表达式不合法：表达式不完整");
            }
            pos++;
            return t;
        }

        Node parseExpr() {
            List<Node> parts = new ArrayList<>();
            parts.add(parseCond());
            while (!eof()) {
                Token t = next();
                if (!Token.AND.equals(t.type())) {
                    throw new BusinessException("条件表达式不合法：仅支持 AND 连接（「" + t.text() + "」不支持）");
                }
                parts.add(parseCond());
            }
            return parts.size() == 1 ? parts.get(0) : new Conjunction(parts);
        }

        private Node parseCond() {
            Token field = next();
            if (!Token.IDENT.equals(field.type())) {
                throw new BusinessException("条件表达式不合法：期望字段名，得到「" + field.text() + "」");
            }
            String fieldName = field.text().toLowerCase(Locale.ROOT);
            if (!FIELDS.contains(fieldName)) {
                throw new BusinessException("条件表达式不合法：字段「" + field.text() + "」不在白名单");
            }
            Token op = peek();
            if (op == null) {
                throw new BusinessException("条件表达式不合法：表达式不完整");
            }
            if (Token.IS.equals(op.type())) {
                next();
                Token maybeNot = peek();
                boolean negated = false;
                if (maybeNot != null && Token.NOT.equals(maybeNot.type())) {
                    next();
                    negated = true;
                }
                Token empty = next();
                if (!Token.EMPTY.equals(empty.type())) {
                    throw new BusinessException("条件表达式不合法：IS 后仅支持 EMPTY / NOT EMPTY");
                }
                return new EmptyCheck(fieldName, negated);
            }
            next();
            if (!Token.OP.equals(op.type())) {
                throw new BusinessException("条件表达式不合法：期望运算符 = 或 !=，得到「" + op.text() + "」");
            }
            Token value = next();
            if (!Token.STRING.equals(value.type()) && !Token.IDENT.equals(value.type())) {
                throw new BusinessException("条件表达式不合法：期望比较值，得到「" + value.text() + "」");
            }
            if (StrUtil.isBlank(value.text())) {
                throw new BusinessException("条件表达式不合法：比较值不能为空（空判定请用 IS EMPTY）");
            }
            return new Comparison(fieldName, op.text(), value.text());
        }
    }
}
