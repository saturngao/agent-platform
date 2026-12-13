package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAttachmentQueryDTO;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.support.DocTypeGuard;
import com.aip.platform.wiki.support.PageOrderApplier;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiPageQueryFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 页面删除连带附件单测：不启动 Spring、不连库，Mapper 用内存状态桩。
 */
@ExtendWith(MockitoExtension.class)
class PageAttachmentCascadeTest {

    @Mock
    private WikiPageMapper pageMapper;

    @Mock
    private WikiSpaceMapper spaceMapper;

    @Mock
    private WikiAttachmentMapper attachmentMapper;

    private final List<WikiAttachment> attachments = new ArrayList<>();

    private WikiPageServiceImpl pageService;

    private WikiAttachmentServiceImpl attachmentService;

    @BeforeEach
    void setUp(@TempDir Path tmp) {
        attachments.clear();
        attachments.add(attachment(1L, 100L, "方案.pdf", 0));
        attachments.add(attachment(2L, 100L, "会议纪要.docx", 0));
        attachments.add(attachment(3L, 200L, "方案.pdf", 0));

        pageService = new WikiPageServiceImpl(spaceMapper, new PageTreeValidator(), new PageOrderApplier(),
                new DocTypeGuard(), new WikiPageQueryFilter(), attachmentMapper);
        ReflectionTestUtils.setField(pageService, "baseMapper", pageMapper);

        attachmentService = new WikiAttachmentServiceImpl(pageMapper, tmp.toString(), "50MB", "pdf,docx");
        ReflectionTestUtils.setField(attachmentService, "baseMapper", attachmentMapper);

        lenient().when(attachmentMapper.selectValidByPageId(any())).thenAnswer(invocation -> {
            Long pageId = invocation.getArgument(0);
            return attachments.stream()
                    .filter(a -> a.getPageId().equals(pageId) && a.getDelFlag() == 0)
                    .toList();
        });
        lenient().when(attachmentMapper.markDeletedByPageId(any())).thenAnswer(invocation -> {
            Long pageId = invocation.getArgument(0);
            int affected = 0;
            for (WikiAttachment attachment : attachments) {
                if (attachment.getPageId().equals(pageId) && attachment.getDelFlag() == 0) {
                    attachment.setDelFlag(2);
                    affected++;
                }
            }
            return affected;
        });
    }

    @Test
    void deletingPageWithoutChildrenLogicallyDeletesAllItsAttachments() {
        when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L, 0L));
        when(pageMapper.selectValidByParentId(100L)).thenReturn(List.of());
        when(pageMapper.deleteById(100L)).thenReturn(1);

        pageService.deletePage(100L);

        verify(pageMapper).deleteById(100L);
        verify(attachmentMapper).markDeletedByPageId(100L);
        assertTrue(listByPage(100L).isEmpty(), "页面删除后其附件不应再出现在任何附件查询中");
    }

    @Test
    void deletingPageKeepsAttachmentsOfOtherPages() {
        when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L, 0L));
        when(pageMapper.selectValidByParentId(100L)).thenReturn(List.of());
        when(pageMapper.deleteById(100L)).thenReturn(1);

        pageService.deletePage(100L);

        assertEquals(1, listByPage(200L).size());
    }

    @Test
    void pageWithValidChildrenIsStillRejectedAndAttachmentsSurvive() {
        when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L, 0L));
        when(pageMapper.selectValidByParentId(100L)).thenReturn(List.of(page(101L, 10L, 100L)));

        BusinessException e = assertThrows(BusinessException.class, () -> pageService.deletePage(100L));

        assertTrue(e.getMessage().contains("子页面"));
        verify(pageMapper, never()).deleteById(any(Long.class));
        verify(attachmentMapper, never()).markDeletedByPageId(any());
        assertEquals(2, listByPage(100L).size());
    }

    private List<WikiAttachment> listByPage(Long pageId) {
        WikiAttachmentQueryDTO query = new WikiAttachmentQueryDTO();
        query.setPageId(pageId);
        return attachmentService.listByPage(query);
    }

    private static WikiPage page(Long pageId, Long spaceId, Long parentId) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(spaceId);
        page.setParentId(parentId);
        page.setTitle("页面" + pageId);
        page.setDocType("PRD");
        page.setSourceType("MANUAL");
        page.setDelFlag(0);
        return page;
    }

    private static WikiAttachment attachment(Long attachmentId, Long pageId, String fileName, int delFlag) {
        WikiAttachment attachment = new WikiAttachment();
        attachment.setAttachmentId(attachmentId);
        attachment.setPageId(pageId);
        attachment.setSpaceId(10L);
        attachment.setFileName(fileName);
        attachment.setStoredPath("10/" + pageId + "/" + attachmentId + "_" + fileName);
        attachment.setDelFlag(delFlag);
        return attachment;
    }
}
