package com.aip.platform.wiki.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Wiki 页面
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wiki_page")
public class WikiPage extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "page_id", type = IdType.AUTO)
    private Long pageId;

    /** 所属空间ID */
    private Long spaceId;

    /** 父页面ID（0=根级页面） */
    private Long parentId;

    /** 标题（1-200 字符） */
    private String title;

    /** 净化后的 HTML 内容（渲染用；服务端写入时净化） */
    private String content;

    /** 纯文本内容（搜索与下期检索用；服务端从净化后 HTML 派生） */
    private String contentText;

    /**
     * 当前版本号（兼做乐观锁，不用 MyBatis-Plus @Version，design D5：
     * 保存 SQL 手写 UPDATE ... WHERE page_id=? AND version=?）
     */
    private Long version;

    /** 同级排序号 */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 提交时客户端持有的版本号（乐观锁校验用；非库列） */
    @TableField(exist = false)
    private Long baseVersion;

    /** 修改说明（随版本快照记录；非库列） */
    @TableField(exist = false)
    private String changeNote;

    /** 最后编辑人展示名（联查 sys_user） */
    @TableField(exist = false)
    private String lastEditorName;

    /** 所属空间键（联查） */
    @TableField(exist = false)
    private String spaceKey;
}
