package com.aip.platform.config;

import com.aip.platform.common.SecurityUtils;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;

/**
 * 审计字段自动填充（createBy / createTime / updateBy / updateTime）
 *
 * <p>从 {@code MybatisPlusConfig} 抽出为独立类以便单元测试复用。
 * 配合 {@code BaseEntity} 上的 {@code FieldFill} 注解生效。</p>
 */
@Slf4j
public class AuditMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        try {
            LocalDateTime now = LocalDateTime.now();
            this.strictInsertFill(metaObject, "createTime", LocalDateTime.class, now);
            this.strictInsertFill(metaObject, "updateTime", LocalDateTime.class, now);
            String username = SecurityUtils.getUsername();
            if (username != null) {
                this.strictInsertFill(metaObject, "createBy", String.class, username);
                this.strictInsertFill(metaObject, "updateBy", String.class, username);
            }
        } catch (Exception ignored) {
            // 字段不存在时静默跳过
        }
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        try {
            this.strictUpdateFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());
            String username = SecurityUtils.getUsername();
            if (username != null) {
                this.strictUpdateFill(metaObject, "updateBy", String.class, username);
            }
        } catch (Exception ignored) {
            // 字段不存在时静默跳过
        }
    }
}
