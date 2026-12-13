package com.aip.platform.wiki.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 知识文档-空间
 *
 * <p>显式声明审计字段与逻辑删除字段，不继承 BaseEntity，不复用 knowledge 域任何类。</p>
 */
@Data
@TableName("wiki_space")
public class WikiSpace {

    @TableId(value = "space_id", type = IdType.AUTO)
    private Long spaceId;

    /** 空间标识（服务层保证有效空间内唯一） */
    private String spaceCode;

    /** 空间名称 */
    private String spaceName;

    /** 空间类型 PROJECT / CODE */
    private String spaceType;

    /** 空间说明 */
    private String description;

    /** 状态 0 正常 / 1 停用 */
    private Integer status;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
