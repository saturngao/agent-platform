package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraFilter;
import com.aip.platform.jira.mapper.JiraFilterMapper;
import com.aip.platform.jira.service.IJiraFilterService;
import com.aip.platform.jira.service.IJiraSearchService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * JIRA 筛选器业务实现
 *
 * <p>可见性：共享（shared=1）对全部用户可见；个人（shared=0）仅创建者可见。
 * 编辑/删除仅限创建者与超管（筛选器不挂项目，无项目管理员归属，见 spec 偏离说明）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraFilterServiceImpl extends ServiceImpl<JiraFilterMapper, JiraFilter>
        implements IJiraFilterService {

    /** JQL 列上限（jira_filter.jql VARCHAR(2000)） */
    private static final int JQL_MAX = 2000;
    private static final int NAME_MAX = 100;

    private final IJiraSearchService searchService;

    @Override
    public List<JiraFilter> selectVisible() {
        String username = SecurityUtils.requireUsername();
        return list(new LambdaQueryWrapper<JiraFilter>()
                .and(w -> w.eq(JiraFilter::getShared, 1)
                        .or().eq(JiraFilter::getCreateBy, username))
                .orderByDesc(JiraFilter::getShared)
                .orderByAsc(JiraFilter::getFilterId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraFilter insertFilter(JiraFilter filter) {
        if (filter == null) {
            throw new BusinessException("筛选器不能为空");
        }
        String name = StrUtil.trim(filter.getName());
        if (StrUtil.isBlank(name)) {
            throw new BusinessException("筛选器名称不能为空");
        }
        if (name.length() > NAME_MAX) {
            throw new BusinessException("筛选器名称长度不能超过 " + NAME_MAX + " 字");
        }
        String jql = filter.getJql() == null ? "" : filter.getJql().trim();
        if (jql.isEmpty()) {
            throw new BusinessException("筛选器的 JQL 不能为空");
        }
        if (jql.length() > JQL_MAX) {
            throw new BusinessException("JQL 长度不能超过 " + JQL_MAX + " 字");
        }
        // 保存前校验：语法/未知字段/排序白名单
        searchService.validateJql(jql);
        if (filter.getShared() == null) {
            filter.setShared(0);
        }
        if (filter.getShared() != 0 && filter.getShared() != 1) {
            throw new BusinessException("共享标记仅支持 0/1");
        }
        filter.setFilterId(null);
        filter.setName(name);
        filter.setJql(jql);
        filter.setCreateBy(SecurityUtils.requireUsername());
        filter.setUpdateBy(null);
        save(filter);
        return filter;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateFilter(JiraFilter filter) {
        if (filter == null || filter.getFilterId() == null) {
            throw new BusinessException("筛选器 ID 不能为空");
        }
        JiraFilter db = requireOwned(filter.getFilterId());
        JiraFilter patch = new JiraFilter();
        patch.setFilterId(db.getFilterId());
        if (StrUtil.isNotBlank(filter.getName())) {
            String name = filter.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("筛选器名称不能为空");
            }
            if (name.length() > NAME_MAX) {
                throw new BusinessException("筛选器名称长度不能超过 " + NAME_MAX + " 字");
            }
            patch.setName(name);
        }
        if (filter.getJql() != null) {
            String jql = filter.getJql().trim();
            if (jql.isEmpty()) {
                throw new BusinessException("筛选器的 JQL 不能为空");
            }
            if (jql.length() > JQL_MAX) {
                throw new BusinessException("JQL 长度不能超过 " + JQL_MAX + " 字");
            }
            searchService.validateJql(jql);
            patch.setJql(jql);
        }
        if (filter.getShared() != null) {
            if (filter.getShared() != 0 && filter.getShared() != 1) {
                throw new BusinessException("共享标记仅支持 0/1");
            }
            patch.setShared(filter.getShared());
        }
        SecurityUtils.fillUpdate(patch);
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteFilters(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的筛选器");
        }
        int n = 0;
        for (Long id : ids) {
            requireOwned(id);
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    /** 加载并校验当前用户为创建者（或超管），否则抛业务异常 */
    private JiraFilter requireOwned(Long filterId) {
        JiraFilter filter = baseMapper.selectById(filterId);
        if (filter == null) {
            throw new BusinessException("筛选器不存在");
        }
        String username = SecurityUtils.getUsername();
        boolean owner = username != null && username.equals(filter.getCreateBy());
        if (!owner && !SecurityUtils.isSuperAdmin()) {
            throw new BusinessException("仅创建者可操作该筛选器");
        }
        return filter;
    }
}
