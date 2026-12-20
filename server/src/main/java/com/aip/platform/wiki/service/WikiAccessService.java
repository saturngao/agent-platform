package com.aip.platform.wiki.service;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.wiki.WikiConstants;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.entity.WikiSpaceMember;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Wiki 资源级权限判定中心（design D2）
 *
 * <p>所有 Wiki 的 Controller / Service 经此入口做空间级读/写/管理校验，
 * 避免"列表接口过滤了、附件下载忘了"这类漏洞。规则：</p>
 *
 * <pre>
 * superAdmin            -> 全部放行
 * space.visibility PUBLIC + 已登录 -> read 放行
 * member.role in {ADMIN, MEMBER}   -> read + write
 * member.role == GUEST             -> read
 * otherwise                        -> deny
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class WikiAccessService {

    private final WikiSpaceMapper spaceMapper;
    private final WikiSpaceMemberMapper memberMapper;

    /** 当前用户是否可读该空间 */
    public boolean canRead(Long spaceId) {
        WikiSpace space = requireSpace(spaceId);
        return checkRead(space);
    }

    /** 校验读权限（不满足抛业务异常） */
    public WikiSpace requireRead(Long spaceId) {
        WikiSpace space = requireSpace(spaceId);
        if (!checkRead(space)) {
            throw new BusinessException("无权访问该知识空间");
        }
        return space;
    }

    /** 校验写权限（ADMIN/MEMBER/超管；GUEST 与非成员拒绝） */
    public WikiSpace requireWrite(Long spaceId) {
        WikiSpace space = requireRead(spaceId);
        if (!checkWrite(space)) {
            throw new BusinessException("无权编辑该知识空间的内容");
        }
        return space;
    }

    /** 校验空间管理员（超管或 ADMIN 成员；成员管理与空间设置用） */
    public WikiSpace requireAdmin(Long spaceId) {
        WikiSpace space = requireSpace(spaceId);
        if (!checkAdmin(space)) {
            throw new BusinessException("仅空间管理员可执行该操作");
        }
        return space;
    }

    /** 当前用户在某空间的角色（非成员返回 null；供前端展示） */
    public String myRole(Long spaceId) {
        if (SecurityUtils.isSuperAdmin()) {
            return WikiConstants.ROLE_ADMIN;
        }
        WikiSpaceMember member = memberMapper.selectMember(spaceId, SecurityUtils.getUserId());
        return member == null ? null : member.getRole();
    }

    // ==================== 私有辅助 ====================

    private WikiSpace requireSpace(Long spaceId) {
        if (spaceId == null) {
            throw new BusinessException("空间ID不能为空");
        }
        WikiSpace space = spaceMapper.selectById(spaceId);
        if (space == null) {
            throw new BusinessException("知识空间不存在或已被删除");
        }
        return space;
    }

    private boolean checkRead(WikiSpace space) {
        if (SecurityUtils.isSuperAdmin()) {
            return true;
        }
        if (WikiConstants.VISIBILITY_PUBLIC.equals(space.getVisibility())) {
            return true;
        }
        return memberOf(space.getSpaceId()) != null;
    }

    private boolean checkWrite(WikiSpace space) {
        if (SecurityUtils.isSuperAdmin()) {
            return true;
        }
        String role = memberRoleOf(space.getSpaceId());
        return WikiConstants.ROLE_ADMIN.equals(role) || WikiConstants.ROLE_MEMBER.equals(role);
    }

    private boolean checkAdmin(WikiSpace space) {
        if (SecurityUtils.isSuperAdmin()) {
            return true;
        }
        return WikiConstants.ROLE_ADMIN.equals(memberRoleOf(space.getSpaceId()));
    }

    private WikiSpaceMember memberOf(Long spaceId) {
        Long userId = SecurityUtils.getUserId();
        return userId == null ? null : memberMapper.selectMember(spaceId, userId);
    }

    private String memberRoleOf(Long spaceId) {
        WikiSpaceMember member = memberOf(spaceId);
        return member == null ? null : member.getRole();
    }
}
