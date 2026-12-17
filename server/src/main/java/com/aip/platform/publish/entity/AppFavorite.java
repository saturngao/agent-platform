package com.aip.platform.publish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 应用广场收藏（对应表 app_favorite）
 */
@Data
@TableName("app_favorite")
public class AppFavorite implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 应用类型：工作流 */
    public static final String BIZ_WORKFLOW = "WORKFLOW";
    /** 应用类型：智能体 */
    public static final String BIZ_AGENT = "AGENT";

    @TableId(value = "fav_id", type = IdType.AUTO)
    private Long favId;

    /** WORKFLOW / AGENT */
    private String bizType;

    /** 应用对象ID */
    private Long bizId;

    /** 用户ID */
    private Long userId;

    private LocalDateTime createTime;
}
