package com.aip.platform.common;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 实体公共基类
 *
 * <p>审计字段标注 {@code FieldFill}，配合 {@code AuditMetaObjectHandler}
 * 实现插入/更新时自动填充操作人与时间（此前因缺少 fill 注解，严格填充不生效，
 * create_by/update_by 依赖数据库默认值为空串）。</p>
 */
@Data
public class BaseEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableField(fill = FieldFill.INSERT)
    private String createBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private String updateBy;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    private String remark;

    /**
     * 请求参数，用于接收前端传入的扩展查询条件。
     * 必须标注为非数据库字段，否则 MyBatis-Plus 的 insert/update 会把它当成真实列拼进 SQL。
     */
    @JsonIgnore
    @TableField(exist = false)
    private Map<String, Object> params;

    public Map<String, Object> getParams() {
        if (params == null) {
            params = new HashMap<>();
        }
        return params;
    }
}
