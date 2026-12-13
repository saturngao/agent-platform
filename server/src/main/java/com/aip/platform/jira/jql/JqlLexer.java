package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;

import java.util.ArrayList;
import java.util.List;

/**
 * JQL 词法分析器（design D6）
 *
 * <p>支持：双/单引号字符串（反斜杠转义）、单词（字母/数字/下划线开头，可含连字符与点号，
 * 兼容 {@code NRM-12}、{@code 2026-01-01} 这类未加引号的值）、运算符（= != &gt; &gt;= &lt; &lt;= ~）、
 * 括号与逗号。词法错误抛 400 业务异常并定位位置。</p>
 */
public final class JqlLexer {

    private JqlLexer() {
    }

    /**
     * 切分输入为词法单元列表（以 EOF 结尾）
     */
    public static List<JqlToken> tokenize(String input) {
        List<JqlToken> tokens = new ArrayList<>();
        int i = 0;
        int n = input == null ? 0 : input.length();
        while (i < n) {
            char c = input.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            // 引号字符串
            if (c == '"' || c == '\'') {
                int start = i;
                StringBuilder sb = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < n) {
                    char ch = input.charAt(i);
                    if (ch == '\\' && i + 1 < n) {
                        sb.append(input.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    if (ch == c) {
                        closed = true;
                        i++;
                        break;
                    }
                    sb.append(ch);
                    i++;
                }
                if (!closed) {
                    throw syntax("引号不匹配", start);
                }
                tokens.add(new JqlToken(JqlToken.Type.STRING, sb.toString(), start));
                continue;
            }
            switch (c) {
                case '(' -> { tokens.add(new JqlToken(JqlToken.Type.LPAREN, "(", i)); i++; }
                case ')' -> { tokens.add(new JqlToken(JqlToken.Type.RPAREN, ")", i)); i++; }
                case ',' -> { tokens.add(new JqlToken(JqlToken.Type.COMMA, ",", i)); i++; }
                case '=' -> { tokens.add(new JqlToken(JqlToken.Type.EQ, "=", i)); i++; }
                case '~' -> { tokens.add(new JqlToken(JqlToken.Type.TILDE, "~", i)); i++; }
                case '!' -> {
                    if (i + 1 < n && input.charAt(i + 1) == '=') {
                        tokens.add(new JqlToken(JqlToken.Type.NE, "!=", i));
                        i += 2;
                    } else {
                        throw syntax("非法字符「!」", i);
                    }
                }
                case '>' -> {
                    if (i + 1 < n && input.charAt(i + 1) == '=') {
                        tokens.add(new JqlToken(JqlToken.Type.GTE, ">=", i));
                        i += 2;
                    } else {
                        tokens.add(new JqlToken(JqlToken.Type.GT, ">", i));
                        i++;
                    }
                }
                case '<' -> {
                    if (i + 1 < n && input.charAt(i + 1) == '=') {
                        tokens.add(new JqlToken(JqlToken.Type.LTE, "<=", i));
                        i += 2;
                    } else {
                        tokens.add(new JqlToken(JqlToken.Type.LT, "<", i));
                        i++;
                    }
                }
                default -> i = lexWord(input, i, tokens);
            }
        }
        tokens.add(new JqlToken(JqlToken.Type.EOF, "", n));
        return tokens;
    }

    /**
     * 词法切分单词：字母/数字/下划线开头，后续可含连字符与点号（NRM-12 / 2026-01-01 / 3.5）
     */
    private static int lexWord(String input, int start, List<JqlToken> tokens) {
        char c = input.charAt(start);
        if (!isWordStart(c)) {
            throw syntax("非法字符「" + c + "」", start);
        }
        int i = start + 1;
        int n = input.length();
        while (i < n && isWordPart(input.charAt(i))) {
            i++;
        }
        tokens.add(new JqlToken(JqlToken.Type.WORD, input.substring(start, i), start));
        return i;
    }

    /** 单词起始：字母、数字、下划线；负号后跟字母/数字也视为起始（负数） */
    private static boolean isWordStart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-';
    }

    /** 单词后续字符：起始字符外加连字符与点号 */
    private static boolean isWordPart(char c) {
        return isWordStart(c) || c == '.' || c == '-';
    }

    private static BusinessException syntax(String message, int pos) {
        return new BusinessException(400, "JQL 语法错误：" + message + "（位置 " + (pos + 1) + "）");
    }
}
