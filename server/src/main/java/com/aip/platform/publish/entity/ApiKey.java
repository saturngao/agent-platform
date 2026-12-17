package com.aip.platform.publish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 开放接口 API 密钥（对应表 api_key）
 *
 * <p>密钥本体 {@code pat_xxx} 只在生成时返回一次，库中仅保存 SHA-256 哈希。
 * 每个密钥绑定唯一目标对象（工作流或智能体）。</p>
 */
@Data
@TableName("api_key")
public class ApiKey implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 目标类型：工作流 */
    public static final String BIZ_WORKFLOW = "WORKFLOW";
    /** 目标类型：智能体 */
    public static final String BIZ_AGENT = "AGENT";

    /** 状态：有效 */
    public static final int STATUS_ACTIVE = 0;
    /** 状态：已吊销 */
    public static final int STATUS_REVOKED = 1;

    /** 密钥前缀（生成时拼接 pat_） */
    public static final String KEY_PREFIX = "pat_";

    @TableId(value = "key_id", type = IdType.AUTO)
    private Long keyId;

    /** 密钥 SHA-256 哈希 */
    private String keyHash;

    /** 掩码前缀（如 pat_a1b2） */
    private String keyPrefix;

    /** WORKFLOW / AGENT */
    private String bizType;

    /** 目标对象ID */
    private Long bizId;

    /** 密钥名称 */
    private String name;

    /** 过期时间（空=永久有效） */
    private LocalDateTime expireTime;

    /** 每分钟调用上限，0 不限 */
    private Integer rateLimitPm;

    /** 0有效 1已吊销 */
    private Integer status;

    /** 最近使用时间 */
    private LocalDateTime lastUsedTime;

    private String createBy;

    private LocalDateTime createTime;
}
