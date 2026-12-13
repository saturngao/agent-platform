package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;

import java.util.ArrayList;
import java.util.List;

/**
 * JQL 递归下降语法分析器（design D6）
 *
 * <p>语法（关键字大小写不敏感）：</p>
 * <pre>
 * query   := [orExpr] [ORDER BY orderItem (',' orderItem)*]
 * orExpr  := andExpr (OR andExpr)*
 * andExpr := unary (AND unary)*
 * unary   := NOT unary | primary
 * primary := '(' orExpr ')' | condition
 * condition := field op value
 *            | field [NOT] IN '(' value (',' value)* ')'
 *            | field IS [NOT] (EMPTY | NULL)
 * </pre>
 *
 * <p>语法错误抛 400 业务异常并带位置信息；字段合法性（白名单）由
 * {@link JqlSchema}+{@link JqlTranslator} 在翻译期校验。</p>
 */
public final class JqlParser {

    private final List<JqlToken> tokens;
    private int idx;

    private JqlParser(List<JqlToken> tokens) {
        this.tokens = tokens;
        this.idx = 0;
    }

    /**
     * 解析 JQL 文本；空白/null 返回无条件查询
     */
    public static JqlAst.JqlQuery parse(String jql) {
        if (jql == null || jql.isBlank()) {
            return new JqlAst.JqlQuery(null, List.of());
        }
        return new JqlParser(JqlLexer.tokenize(jql)).parseQuery();
    }

    // ==================== 语法规则 ====================

    private JqlAst.JqlQuery parseQuery() {
        JqlAst where = null;
        if (!peekOrder()) {
            where = parseOr();
        }
        List<JqlAst.JqlOrderBy> order = List.of();
        if (peekOrder()) {
            next(); // ORDER
            expectWord("by", "ORDER 后缺少 BY");
            order = parseOrderByItems();
        }
        JqlToken tail = peek();
        if (tail.getType() != JqlToken.Type.EOF) {
            if (tail.getType() == JqlToken.Type.RPAREN) {
                throw syntax("括号不匹配", tail);
            }
            throw syntax("意外的「" + tail.getText() + "」", tail);
        }
        return new JqlAst.JqlQuery(where, order);
    }

    private boolean peekOrder() {
        return peek().isWord("order");
    }

    private List<JqlAst.JqlOrderBy> parseOrderByItems() {
        List<JqlAst.JqlOrderBy> items = new ArrayList<>();
        while (true) {
            JqlToken field = expectWord(null, "缺少排序字段");
            boolean asc = true;
            if (peek().isWord("asc")) {
                next();
            } else if (peek().isWord("desc")) {
                asc = false;
                next();
            }
            items.add(new JqlAst.JqlOrderBy(field.getText(), asc, field.getPos()));
            if (peek().getType() == JqlToken.Type.COMMA) {
                next();
                continue;
            }
            break;
        }
        return items;
    }

    private JqlAst parseOr() {
        JqlAst left = parseAnd();
        while (peek().isWord("or")) {
            next();
            JqlAst right = parseAnd();
            left = new JqlAst.OrNode(left, right);
        }
        return left;
    }

    private JqlAst parseAnd() {
        JqlAst left = parseUnary();
        while (peek().isWord("and")) {
            next();
            JqlAst right = parseUnary();
            left = new JqlAst.AndNode(left, right);
        }
        return left;
    }

    private JqlAst parseUnary() {
        if (peek().isWord("not")) {
            next();
            return new JqlAst.NotNode(parseUnary());
        }
        return parsePrimary();
    }

    private JqlAst parsePrimary() {
        JqlToken tok = peek();
        if (tok.getType() == JqlToken.Type.LPAREN) {
            next();
            JqlAst inner = parseOr();
            JqlToken close = peek();
            if (close.getType() != JqlToken.Type.RPAREN) {
                throw syntax("括号不匹配", close);
            }
            next();
            return inner;
        }
        if (tok.getType() == JqlToken.Type.RPAREN) {
            throw syntax("括号不匹配", tok);
        }
        if (tok.getType() == JqlToken.Type.EOF) {
            throw syntax("表达式意外结束", tok);
        }
        return parseCondition();
    }

    private JqlAst parseCondition() {
        JqlToken field = peek();
        if (field.getType() != JqlToken.Type.WORD) {
            throw syntax("缺少字段名，意外的「" + textOf(field) + "」", field);
        }
        next();
        JqlToken op = next();
        switch (op.getType()) {
            case EQ, NE, GT, GTE, LT, LTE, TILDE -> {
                JqlOperator operator = switch (op.getType()) {
                    case EQ -> JqlOperator.EQ;
                    case NE -> JqlOperator.NE;
                    case GT -> JqlOperator.GT;
                    case GTE -> JqlOperator.GTE;
                    case LT -> JqlOperator.LT;
                    case LTE -> JqlOperator.LTE;
                    default -> JqlOperator.CONTAINS;
                };
                return new JqlAst.ConditionNode(field.getText(), field.getPos(),
                        operator, List.of(parseValue().getText()));
            }
            case WORD -> {
                String word = op.getText();
                if (word.equalsIgnoreCase("in")) {
                    return inCondition(field, JqlOperator.IN);
                }
                if (word.equalsIgnoreCase("not")) {
                    expectWord("in", "NOT 后应为 IN");
                    return inCondition(field, JqlOperator.NOT_IN);
                }
                if (word.equalsIgnoreCase("is")) {
                    return isEmptyCondition(field);
                }
                throw syntax("缺少运算符，意外的「" + word + "」", op);
            }
            case EOF -> throw syntax("缺少运算符，表达式意外结束", op);
            default -> throw syntax("缺少运算符，意外的「" + op.getText() + "」", op);
        }
    }

    /** in / not in 列表 */
    private JqlAst.ConditionNode inCondition(JqlToken field, JqlOperator op) {
        if (peek().getType() != JqlToken.Type.LPAREN) {
            throw syntax(op.getSymbol() + " 后应为「(」", peek());
        }
        next();
        if (peek().getType() == JqlToken.Type.RPAREN) {
            throw syntax(op.getSymbol() + " 列表不能为空", peek());
        }
        List<String> values = new ArrayList<>();
        while (true) {
            values.add(parseValue().getText());
            JqlToken sep = peek();
            if (sep.getType() == JqlToken.Type.COMMA) {
                next();
                continue;
            }
            if (sep.getType() == JqlToken.Type.RPAREN) {
                next();
                break;
            }
            if (sep.getType() == JqlToken.Type.EOF) {
                throw syntax("括号不匹配", sep);
            }
            throw syntax(op.getSymbol() + " 列表中应为「,」或「)」", sep);
        }
        return new JqlAst.ConditionNode(field.getText(), field.getPos(), op, values);
    }

    /** is empty / is not empty（NULL 视同 EMPTY） */
    private JqlAst.ConditionNode isEmptyCondition(JqlToken field) {
        boolean negated = false;
        if (peek().isWord("not")) {
            next();
            negated = true;
        }
        JqlToken word = next();
        if (!(word.getType() == JqlToken.Type.WORD
                && (word.getText().equalsIgnoreCase("empty")
                || word.getText().equalsIgnoreCase("null")))) {
            throw syntax("IS 后应为 EMPTY（或 NOT EMPTY）", word);
        }
        return new JqlAst.ConditionNode(field.getText(), field.getPos(),
                negated ? JqlOperator.IS_NOT_EMPTY : JqlOperator.IS_EMPTY, List.of());
    }

    /** 条件值：字符串或单词 */
    private JqlToken parseValue() {
        JqlToken value = peek();
        if (value.getType() == JqlToken.Type.STRING || value.getType() == JqlToken.Type.WORD) {
            return next();
        }
        if (value.getType() == JqlToken.Type.EOF) {
            throw syntax("缺少条件值，表达式意外结束", value);
        }
        throw syntax("非法的条件值「" + textOf(value) + "」", value);
    }

    // ==================== 私有辅助 ====================

    private JqlToken peek() {
        return tokens.get(idx);
    }

    private JqlToken next() {
        JqlToken token = tokens.get(idx);
        if (token.getType() != JqlToken.Type.EOF) {
            idx++;
        }
        return token;
    }

    /** 期望关键字（大小写不敏感）；keyword 为 null 时期望任意单词 */
    private JqlToken expectWord(String keyword, String message) {
        JqlToken token = peek();
        boolean ok = keyword == null
                ? token.getType() == JqlToken.Type.WORD
                : token.isWord(keyword);
        if (!ok) {
            throw syntax(message + "，意外的「" + textOf(token) + "」", token);
        }
        return next();
    }

    private static String textOf(JqlToken token) {
        return token.getType() == JqlToken.Type.EOF ? "输入结束" : token.getText();
    }

    private static BusinessException syntax(String message, JqlToken token) {
        return new BusinessException(400,
                "JQL 语法错误：" + message + "（位置 " + token.displayPos() + "）");
    }
}
