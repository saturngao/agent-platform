package com.aip.platform.publish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 开放接口调用日志（对应表 api_call_log）
 */
@Data
@TableName("api_call_log")
public class ApiCallLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    /** 密钥ID */
    private Long keyId;

    /** WORKFLOW / AGENT */
    private String bizType;

    /** 目标对象ID */
    private Long bizId;

    /** 入参摘要（截断） */
    private String requestSummary;

    /** 响应状态码 */
    private Integer statusCode;

    /** 耗时毫秒 */
    private Integer costMs;

    private String errorMsg;

    private LocalDateTime createTime;
}
