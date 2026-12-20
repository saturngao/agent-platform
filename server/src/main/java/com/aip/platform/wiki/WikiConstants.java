package com.aip.platform.wiki;

/**
 * Wiki 知识空间模块公共常量
 */
public final class WikiConstants {

    private WikiConstants() {
    }

    // ==================== 空间可见性 ====================

    /** 公开：全员可读、成员可写 */
    public static final String VISIBILITY_PUBLIC = "PUBLIC";
    /** 私有：仅成员可访问 */
    public static final String VISIBILITY_PRIVATE = "PRIVATE";

    // ==================== 空间成员角色 ====================

    /** 空间管理员 */
    public static final String ROLE_ADMIN = "ADMIN";
    /** 普通成员（可读写页面） */
    public static final String ROLE_MEMBER = "MEMBER";
    /** 访客（只读） */
    public static final String ROLE_GUEST = "GUEST";

    // ==================== 附件用途 ====================

    /** 内嵌图片（编辑器内插入） */
    public static final String USAGE_INLINE = "INLINE";
    /** 页面附件（文件列表） */
    public static final String USAGE_FILE = "FILE";

    // ==================== 附件大小限制（与全局 multipart 一致） ====================

    /** 单文件上限 60MB */
    public static final long MAX_ATTACHMENT_SIZE = 60L * 1024 * 1024;
    /** 单次请求合计上限 120MB */
    public static final long MAX_ATTACHMENT_REQUEST_SIZE = 120L * 1024 * 1024;
}
