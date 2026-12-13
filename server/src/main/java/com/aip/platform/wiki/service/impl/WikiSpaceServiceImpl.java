package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.dto.WikiSpaceCreateDTO;
import com.aip.platform.wiki.dto.WikiSpaceQueryDTO;
import com.aip.platform.wiki.dto.WikiSpaceUpdateDTO;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.service.IWikiSpaceService;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiConstants;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * 空间服务实现
 *
 * <p>空间标识在有效空间（未逻辑删除）内唯一；删除仍含有效页面的空间会被拒绝。</p>
 */
@Service
@RequiredArgsConstructor
public class WikiSpaceServiceImpl extends ServiceImpl<WikiSpaceMapper, WikiSpace> implements IWikiSpaceService {

    private final WikiPageMapper pageMapper;

    private final PageTreeValidator pageTreeValidator;

    @Override
    public PageResult<WikiSpace> selectSpacePage(PageQuery query, WikiSpaceQueryDTO params) {
        PageQuery effective = query == null ? new PageQuery() : query;
        WikiSpaceQueryDTO q = normalize(params);
        IPage<WikiSpace> page = baseMapper.selectSpacePage(
                new Page<>(effective.getPageNum(), effective.getPageSize()), q);
        return PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public WikiSpace getSpace(Long spaceId) {
        return requireSpace(spaceId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSpace(WikiSpaceCreateDTO dto) {
        if (dto == null) {
            throw new BusinessException("空间参数不能为空");
        }
        String code = trimToNull(dto.getSpaceCode());
        if (code == null) {
            throw new BusinessException("空间标识不能为空");
        }
        String name = trimToNull(dto.getSpaceName());
        if (name == null) {
            throw new BusinessException("空间名称不能为空");
        }
        requireUniqueCode(code, null);

        WikiSpace space = new WikiSpace();
        space.setSpaceCode(code);
        space.setSpaceName(name);
        space.setSpaceType(normalizeSpaceType(dto.getSpaceType()));
        space.setDescription(dto.getDescription());
        space.setStatus(WikiConstants.SPACE_STATUS_NORMAL);
        space.setDelFlag(0);
        baseMapper.insert(space);
        return space.getSpaceId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSpace(WikiSpaceUpdateDTO dto) {
        if (dto == null || dto.getSpaceId() == null) {
            throw new BusinessException("空间ID不能为空");
        }
        WikiSpace existing = requireSpace(dto.getSpaceId());

        WikiSpace update = new WikiSpace();
        update.setSpaceId(existing.getSpaceId());

        String code = trimToNull(dto.getSpaceCode());
        if (code != null && !code.equals(existing.getSpaceCode())) {
            requireUniqueCode(code, existing.getSpaceId());
            update.setSpaceCode(code);
        }

        if (dto.getSpaceName() != null) {
            String name = trimToNull(dto.getSpaceName());
            if (name == null) {
                throw new BusinessException("空间名称不能为空");
            }
            update.setSpaceName(name);
        }

        if (dto.getSpaceType() != null) {
            update.setSpaceType(normalizeSpaceType(dto.getSpaceType()));
        }

        if (dto.getDescription() != null) {
            update.setDescription(dto.getDescription());
        }

        if (dto.getStatus() != null) {
            if (dto.getStatus() != WikiConstants.SPACE_STATUS_NORMAL
                    && dto.getStatus() != WikiConstants.SPACE_STATUS_DISABLED) {
                throw new BusinessException("空间状态不合法");
            }
            update.setStatus(dto.getStatus());
        }

        baseMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteSpace(Long spaceId) {
        WikiSpace existing = requireSpace(spaceId);
        pageTreeValidator.assertSpaceHasNoPages(pageMapper.selectValidBySpaceId(existing.getSpaceId()));
        // @TableLogic 逻辑删除
        baseMapper.deleteById(existing.getSpaceId());
    }

    private WikiSpace requireSpace(Long spaceId) {
        if (spaceId == null) {
            throw new BusinessException("空间ID不能为空");
        }
        WikiSpace space = baseMapper.selectById(spaceId);
        if (space == null || (space.getDelFlag() != null && space.getDelFlag() == WikiConstants.DELETED)) {
            throw new BusinessException("空间不存在或已被删除");
        }
        return space;
    }

    private void requireUniqueCode(String code, Long excludeSpaceId) {
        LambdaQueryWrapper<WikiSpace> wrapper = new LambdaQueryWrapper<WikiSpace>()
                .eq(WikiSpace::getSpaceCode, code);
        if (excludeSpaceId != null) {
            wrapper.ne(WikiSpace::getSpaceId, excludeSpaceId);
        }
        WikiSpace exists = baseMapper.selectOne(wrapper.last("LIMIT 1"));
        if (exists != null) {
            throw new BusinessException("空间标识已存在");
        }
    }

    private WikiSpaceQueryDTO normalize(WikiSpaceQueryDTO params) {
        WikiSpaceQueryDTO q = params == null ? new WikiSpaceQueryDTO() : params;
        q.setSpaceCode(trimToNull(q.getSpaceCode()));
        q.setSpaceName(trimToNull(q.getSpaceName()));
        return q;
    }

    private String normalizeSpaceType(String spaceType) {
        String normalized = trimToNull(spaceType);
        if (normalized == null) {
            return WikiConstants.SPACE_TYPE_PROJECT;
        }
        normalized = normalized.toUpperCase(Locale.ROOT);
        if (!WikiConstants.SPACE_TYPES.contains(normalized)) {
            throw new BusinessException("空间类型不合法，仅支持 PROJECT / CODE");
        }
        return normalized;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
