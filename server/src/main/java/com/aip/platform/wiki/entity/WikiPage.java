package com.aip.platform.wiki.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 知识文档-页面
 *
 * <p>显式声明审计字段与逻辑删除字段，不继承 BaseEntity，不复用 knowledge 域任何类。
 * 正文为 Markdown 原文，不内联任何二进制内容。</p>
 */
@Data
@TableName("wiki_page")
public class WikiPage {

    @TableId(value = "page_id", type = IdType.AUTO)
    private Long pageId;

    /** 所属空间ID */
    private Long spaceId;

    /** 父页面ID，根页面为 0 */
    private Long parentId;

    /** 页面标题 */
    private String title;

    /** 文档类型 PRD / PLAN / MEETING / CODE */
    private String docType;

    /** 来源类型 MANUAL / AST */
    private String sourceType;

    /** Markdown 正文原文 */
    private String content;

    /** 正文内容哈希（AST 来源使用） */
    private String contentHash;

    /** 同级排序值 */
    private Integer sortOrder;

    /** 仓库标识（AST 来源） */
    private String repoId;

    /** 仓库内 POSIX 相对路径（AST 来源） */
    private String relPath;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
