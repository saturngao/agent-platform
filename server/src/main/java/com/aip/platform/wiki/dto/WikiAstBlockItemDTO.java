package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * AST 清单中的单个代码块入参
 *
 * <p>字段名与前端提交的 JSON（camelCase）以及解析器产出保持一致。
 * 必填字段：relPath / symbol / startLine / endLine；symbol 为空白字符串时不算缺失，
 * 服务端在生成块标识时改用 {@code __file__} 占位。</p>
 */
@Data
public class WikiAstBlockItemDTO {

    /** 仓库内相对路径（服务端统一规范为 POSIX 相对路径） */
    private String relPath;

    /** 语言，如 java / javascript / vue */
    private String lang;

    /** 模块，如 server / web / sql / root */
    private String module;

    /** 符号名 */
    private String symbol;

    /** 符号类型，如 class / method / function */
    private String symbolKind;

    /** 类签名（可选） */
    private String classSignature;

    /** 结构标识（可选） */
    private String structuralId;

    /** 起始行号 */
    private Integer startLine;

    /** 结束行号 */
    private Integer endLine;

    /** 原始代码文本 */
    private String content;

    /** 内容哈希（可选） */
    private String contentHash;
}
