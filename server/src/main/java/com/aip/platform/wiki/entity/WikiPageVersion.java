package com.aip.platform.wiki.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Wiki 页面版本快照（每次保存生成一条，与页面保存同一事务，design D11）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wiki_page_version")
public class WikiPageVersion extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "version_id", type = IdType.AUTO)
    private Long versionId;

    /** 页面ID */
    private Long pageId;

    /** 空间ID（冗余，级联删除效率） */
    private Long spaceId;

    /** 版本号（与页面当前版本一致，页内单调递增） */
    private Long version;

    /** 版本标题 */
    private String title;

    /** 净化后的 HTML 内容快照 */
    private String content;

    /** 纯文本内容快照 */
    private String contentText;

    /** 修改说明（可选） */
    private String changeNote;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
