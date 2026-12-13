package com.aip.platform.jira.jql;

/**
 * JQL 词法单元（design D6：手写 tokenizer）
 */
public final class JqlToken {

    /** 词法单元类型 */
    public enum Type {
        /** 单词：标识符或未加引号的值（可含中文、数字、连字符、点号） */
        WORD,
        /** 双引号/单引号字符串（已脱引号） */
        STRING,
        /** 左括号 */
        LPAREN,
        /** 右括号 */
        RPAREN,
        /** 逗号 */
        COMMA,
        /** = */
        EQ,
        /** != */
        NE,
        /** > */
        GT,
        /** >= */
        GTE,
        /** < */
        LT,
        /** <= */
        LTE,
        /** ~（包含） */
        TILDE,
        /** 输入结束 */
        EOF
    }

    /** 单词文本（STRING 为脱引号后的内容，EOF 为空串） */
    private final String text;

    /** 起始位置（0 基字符下标，错误定位用） */
    private final int pos;

    private final Type type;

    public JqlToken(Type type, String text, int pos) {
        this.type = type;
        this.text = text;
        this.pos = pos;
    }

    public Type getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    public int getPos() {
        return pos;
    }

    /** 位置描述（1 基，便于阅读） */
    public int displayPos() {
        return pos + 1;
    }

    /** 是否为指定关键字的 WORD（大小写不敏感） */
    public boolean isWord(String keyword) {
        return type == Type.WORD && text != null && text.equalsIgnoreCase(keyword);
    }

    @Override
    public String toString() {
        return type + "(" + text + ")@" + pos;
    }
}
