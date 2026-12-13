package com.aip.platform.wiki.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 知识文档-AST 代码块
 *
 * <p>显式声明审计字段与逻辑删除字段，不继承 BaseEntity，不复用 knowledge 域任何类。
 * 块标识 {@code block_key} 在库中有唯一索引，重复导入只更新既有记录；
 * 失效用 {@code status}（ACTIVE / STALE）表达，不做物理删除。</p>
 */
@Data
@TableName("wiki_ast_block")
public class WikiAstBlock {

    @TableId(value = "block_id", type = IdType.AUTO)
    private Long blockId;

    /** 块标识 &lt;repo_id&gt;:&lt;rel_path&gt;#&lt;symbol&gt;@&lt;start_line&gt;-&lt;end_line&gt; */
    private String blockKey;

    /** 所属页面ID */
    private Long pageId;

    /** 仓库标识 */
    private String repoId;

    /** 仓库内 POSIX 相对路径 */
    private String relPath;

    /** 语言 */
    private String lang;

    /** 模块 */
    private String module;

    /** 符号名 */
    private String symbol;

    /** 符号类型 */
    private String symbolKind;

    /** 类签名 */
    private String classSignature;

    /** 结构标识 */
    private String structuralId;

    /** 起始行号 */
    private Integer startLine;

    /** 结束行号 */
    private Integer endLine;

    /** 代码内容原文 */
    private String content;

    /** 内容哈希 */
    private String contentHash;

    /** 提交标识 */
    private String commitId;

    /** 状态 ACTIVE / STALE */
    private String status;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
