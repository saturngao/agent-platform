package com.aip.platform.wiki.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.aip.platform.wiki.WikiConstants;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.entity.WikiSpaceMember;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiPageVersionMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import com.aip.platform.wiki.service.IWikiSpaceService;
import com.aip.platform.wiki.service.WikiAccessService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.aip.platform.system.vo.PageParam;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Wiki 知识空间业务实现
 *
 * <p>数据权限：超管可见全部空间；其他用户可见 PUBLIC 空间与自己为成员的空间
 * （SQL 层过滤，见 {@link WikiSpaceMapper#SPACE_CONDITIONS}）。
 * 资源级写/管理操作经 {@link WikiAccessService} 判定。</p>
 */
@Service
@RequiredArgsConstructor
public class WikiSpaceServiceImpl extends ServiceImpl<WikiSpaceMapper, WikiSpace>
        implements IWikiSpaceService {

    /** 空间键：大写字母数字，长度 2-16 */
    private static final Pattern KEY_PATTERN = Pattern.compile("^[A-Za-z0-9]{2,16}$");

    private final WikiSpaceMemberMapper memberMapper;
    private final WikiPageMapper pageMapper;
    private final WikiPageVersionMapper versionMapper;
    private final WikiAttachmentMapper attachmentMapper;
    private final com.aip.platform.jira.mapper.JiraProjectMapper jiraProjectMapper;
    private final WikiAccessService accessService;
    private final ISysUserService userService;

    @Override
    public PageResult<WikiSpace> selectPage(PageQuery query, WikiSpace q) {
        WikiSpace condition = q == null ? new WikiSpace() : q;
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();

        if (PageParam.isNoPaging(query)) {
            List<WikiSpace> all = baseMapper.selectSpaceList(condition, admin, userId);
            all.forEach(this::fillMyRole);
            return PageResult.page(all, 1, Math.max(all.size(), 1));
        }
        IPage<WikiSpace> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<WikiSpace> result = baseMapper.selectSpacePage(page, condition, admin, userId);
        result.getRecords().forEach(this::fillMyRole);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public List<WikiSpace> selectList(WikiSpace q) {
        WikiSpace condition = q == null ? new WikiSpace() : q;
        List<WikiSpace> list = baseMapper.selectSpaceList(condition,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        list.forEach(this::fillMyRole);
        return list;
    }

    @Override
    public WikiSpace selectById(Long spaceId) {
        WikiSpace space = accessService.requireRead(spaceId);
        // 统计列与关联项目信息经 Mapper 联查回填（按唯一键重查本行）
        WikiSpace fresh = baseMapper.selectBySpaceKey(space.getSpaceKey());
        if (fresh != null) {
            space.setMemberCount(fresh.getMemberCount());
            space.setPageCount(fresh.getPageCount());
            space.setJiraProjectKey(fresh.getJiraProjectKey());
            space.setJiraProjectName(fresh.getJiraProjectName());
        }
        space.setMyRole(accessService.myRole(spaceId));
        return space;
    }

    @Override
    public WikiSpace selectByKey(String spaceKey) {
        if (StrUtil.isBlank(spaceKey)) {
            throw new BusinessException("空间键不能为空");
        }
        WikiSpace space = baseMapper.selectBySpaceKey(spaceKey);
        if (space == null) {
            throw new BusinessException("知识空间不存在或已被删除");
        }
        accessService.requireRead(space.getSpaceId());
        space.setMyRole(accessService.myRole(space.getSpaceId()));
        return space;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WikiSpace insertSpace(WikiSpace space) {
        if (space == null) {
            throw new BusinessException("空间参数不能为空");
        }
        if (StrUtil.isBlank(space.getName())) {
            throw new BusinessException("空间名称不能为空");
        }
        String key = normalizeKey(space.getSpaceKey());
        space.setSpaceKey(key);

        // 大小写不敏感查重
        WikiSpace exist = baseMapper.selectBySpaceKey(key);
        if (exist != null) {
            throw new BusinessException("空间键已存在");
        }

        // 可见性默认 PUBLIC
        if (StrUtil.isBlank(space.getVisibility())) {
            space.setVisibility(WikiConstants.VISIBILITY_PUBLIC);
        }
        if (!WikiConstants.VISIBILITY_PUBLIC.equals(space.getVisibility())
                && !WikiConstants.VISIBILITY_PRIVATE.equals(space.getVisibility())) {
            throw new BusinessException("可见性仅支持 PUBLIC / PRIVATE");
        }

        // 关联 JIRA 项目（可选；校验该项目未被其他空间关联）
        if (space.getJiraProjectId() != null) {
            checkJiraProjectAvailable(space.getJiraProjectId(), null);
        }

        baseMapper.insert(space);

        // 创建者自动成为空间管理员
        Long creator = SecurityUtils.getUserId();
        if (creator != null) {
            WikiSpaceMember member = new WikiSpaceMember();
            member.setSpaceId(space.getSpaceId());
            member.setUserId(creator);
            member.setRole(WikiConstants.ROLE_ADMIN);
            memberMapper.insert(member);
        }
        return space;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateSpace(WikiSpace space) {
        if (space == null || space.getSpaceId() == null) {
            throw new BusinessException("空间ID不能为空");
        }
        accessService.requireAdmin(space.getSpaceId());
        WikiSpace db = baseMapper.selectById(space.getSpaceId());
        if (db == null) {
            throw new BusinessException("知识空间不存在或已被删除");
        }
        if (StrUtil.isNotBlank(space.getSpaceKey())
                && !db.getSpaceKey().equals(space.getSpaceKey().trim().toUpperCase(java.util.Locale.ROOT))) {
            throw new BusinessException("空间键创建后不可修改");
        }
        if (space.getVisibility() != null && !WikiConstants.VISIBILITY_PUBLIC.equals(space.getVisibility())
                && !WikiConstants.VISIBILITY_PRIVATE.equals(space.getVisibility())) {
            throw new BusinessException("可见性仅支持 PUBLIC / PRIVATE");
        }
        // 关联 JIRA 项目变更：校验未被其他空间占用；传 0/null 清空关联
        if (space.getJiraProjectId() != null) {
            if (space.getJiraProjectId() == 0L) {
                space.setJiraProjectId(null);
            } else if (!space.getJiraProjectId().equals(db.getJiraProjectId())) {
                checkJiraProjectAvailable(space.getJiraProjectId(), space.getSpaceId());
            }
        }
        // 键不参与更新
        space.setSpaceKey(null);
        return baseMapper.updateById(space);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteSpaces(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要删除的空间");
        }
        int n = 0;
        for (Long id : ids) {
            accessService.requireAdmin(id);
            // 级联逻辑删除：页面 → 版本（冗余 space_id 一条 SQL）→ 附件 → 成员 → 空间
            pageMapper.deleteBySpace(id);
            versionMapper.deleteBySpace(id);
            attachmentMapper.deleteBySpace(id);
            memberMapper.delete(new LambdaQueryWrapper<WikiSpaceMember>()
                    .eq(WikiSpaceMember::getSpaceId, id));
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    @Override
    public List<WikiSpaceMember> selectMembers(Long spaceId) {
        accessService.requireRead(spaceId);
        return memberMapper.selectMembersBySpace(spaceId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertMember(WikiSpaceMember member) {
        if (member == null || member.getSpaceId() == null || member.getUserId() == null) {
            throw new BusinessException("空间与成员均不能为空");
        }
        accessService.requireAdmin(member.getSpaceId());
        User user = userService.selectUserById(member.getUserId());
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        WikiSpaceMember exist = memberMapper.selectMember(member.getSpaceId(), member.getUserId());
        if (exist != null) {
            throw new BusinessException("该用户已是空间成员");
        }
        if (StrUtil.isBlank(member.getRole())) {
            member.setRole(WikiConstants.ROLE_MEMBER);
        }
        if (!isValidRole(member.getRole())) {
            throw new BusinessException("空间角色仅支持 ADMIN / MEMBER / GUEST");
        }
        return memberMapper.insert(member);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateMember(WikiSpaceMember member) {
        if (member == null || member.getMemberId() == null) {
            throw new BusinessException("成员ID不能为空");
        }
        WikiSpaceMember db = memberMapper.selectById(member.getMemberId());
        if (db == null) {
            throw new BusinessException("成员记录不存在");
        }
        accessService.requireAdmin(db.getSpaceId());
        if (StrUtil.isNotBlank(member.getRole()) && !isValidRole(member.getRole())) {
            throw new BusinessException("空间角色仅支持 ADMIN / MEMBER / GUEST");
        }
        member.setSpaceId(null);
        member.setUserId(null);
        return memberMapper.updateById(member);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteMember(Long memberId) {
        if (memberId == null) {
            throw new BusinessException("成员ID不能为空");
        }
        WikiSpaceMember db = memberMapper.selectById(memberId);
        if (db == null) {
            throw new BusinessException("成员记录不存在");
        }
        accessService.requireAdmin(db.getSpaceId());
        return memberMapper.deleteById(memberId);
    }

    @Override
    public WikiSpace findByJiraProject(Long projectId) {
        if (projectId == null) {
            return null;
        }
        // 只读入口：不校验调用方权限，展示与否由 JIRA 侧结合 canRead 决定
        WikiSpace space = baseMapper.selectByJiraProject(projectId);
        if (space == null) {
            return null;
        }
        // 项目被逻辑删除后关联信息返回空（space 本身正常）
        return space;
    }

    // ==================== 私有辅助 ====================

    /** 空间键归一化：去空白、转大写；格式 ^[A-Za-z0-9]{2,16}$ */
    private static String normalizeKey(String rawKey) {
        String key = rawKey == null ? "" : rawKey.trim().toUpperCase(java.util.Locale.ROOT);
        if (key.isEmpty()) {
            throw new BusinessException("空间键不能为空");
        }
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException("空间键仅支持字母与数字，长度 2-16");
        }
        return key;
    }

    /** 校验 JIRA 项目可被本空间关联（未被其他空间占用；项目不存在或已删除也拒绝） */
    private void checkJiraProjectAvailable(Long projectId, Long excludeSpaceId) {
        WikiSpace other = baseMapper.selectByJiraProject(projectId);
        if (other != null && (excludeSpaceId == null || !excludeSpaceId.equals(other.getSpaceId()))) {
            throw new BusinessException("该项目已被其他空间关联");
        }
        // 项目不存在或已逻辑删除（@TableLogic 自动过滤 del_flag）时拒绝关联
        com.aip.platform.jira.entity.JiraProject project = jiraProjectMapper.selectById(projectId);
        if (project == null) {
            throw new BusinessException("JIRA 项目不存在或已被删除");
        }
    }

    private static boolean isValidRole(String role) {
        return WikiConstants.ROLE_ADMIN.equals(role) || WikiConstants.ROLE_MEMBER.equals(role)
                || WikiConstants.ROLE_GUEST.equals(role);
    }

    private void fillMyRole(WikiSpace space) {
        space.setMyRole(accessService.myRole(space.getSpaceId()));
    }
}
