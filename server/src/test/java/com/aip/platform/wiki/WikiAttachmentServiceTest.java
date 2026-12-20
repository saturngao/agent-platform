package com.aip.platform.wiki;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.file.WikiAttachmentStore;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMemberMapper;
import com.aip.platform.wiki.service.WikiAccessService;
import com.aip.platform.wiki.service.impl.WikiAttachmentServiceImpl;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WikiAttachmentService 单测（任务 5.2：上传成功、超 60MB 拒绝、GUEST 上传被拒、
 * 非成员读 PRIVATE 空间图片被拒、删除后下载返回不存在）
 */
class WikiAttachmentServiceTest extends WikiH2Base {

    @TempDir
    Path tempDir;

    private WikiAttachmentServiceImpl newService(SqlSession s) {
        return new WikiAttachmentServiceImpl(
                s.getMapper(WikiAttachmentMapper.class),
                s.getMapper(WikiPageMapper.class),
                new WikiAccessService(s.getMapper(WikiSpaceMapper.class),
                        s.getMapper(WikiSpaceMemberMapper.class)),
                new WikiAttachmentStore(tempDir.toString()));
    }

    private MultipartFile file(String name, byte[] bytes, String contentType) {
        return new MockMultipartFile("files", name, contentType, bytes);
    }

    private void seedPage() throws Exception {
        seedSpaces();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO wiki_page (page_id, space_id, parent_id, title, version, del_flag) VALUES "
                    + "(101, 1, 0, '公开页', 1, 0),"
                    + "(102, 2, 0, '私有页', 1, 0)");
        }
    }

    @Test
    void uploadSucceedsWithUsageInline() throws Exception {
        seedPage();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);

        List<WikiAttachment> saved = service.upload(1L, 101L, WikiConstants.USAGE_INLINE,
                List.of(file("截图.png", "fake-image".getBytes(), "image/png")));

        assertEquals(1, saved.size());
        WikiAttachment a = saved.get(0);
        assertNotNull(a.getAttachmentId());
        assertEquals("INLINE", a.getUsageType());
        assertEquals("截图.png", a.getFileName());
        assertTrue(a.getStorePath().startsWith("wiki/1/101/"), "目录应为 wiki/{spaceId}/{pageId}/：" + a.getStorePath());
        assertTrue(java.nio.file.Files.exists(tempDir.resolve(a.getStorePath())));

        // 上传后列表可见
        List<WikiAttachment> list = service.selectByPage(101L);
        assertEquals(1, list.size());
    }

    @Test
    void oversizeFileRejected() throws Exception {
        seedPage();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);

        // 61MB > 60MB
        byte[] big = new byte[(int) (61L * 1024 * 1024)];
        BusinessException ex = assertThrows(BusinessException.class, () ->
                service.upload(1L, 101L, "FILE", List.of(file("big.bin", big, "application/octet-stream"))));
        assertTrue(ex.getMessage().contains("60MB"), ex.getMessage());
    }

    @Test
    void guestUploadRejected() throws Exception {
        seedPage();
        loginAs(3L, "lisi", false); // lisi 是 SEC 的 GUEST
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);

        assertThrows(BusinessException.class, () ->
                service.upload(2L, 102L, "FILE",
                        List.of(file("x.txt", "x".getBytes(), "text/plain"))));
    }

    @Test
    void nonMemberCannotReadPrivateSpaceImage() throws Exception {
        seedPage();
        // 先以 zhangwei（SEC ADMIN）上传到 PRIVATE 空间页面 102
        loginAs(2L, "zhangwei", false);
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);
        WikiAttachment saved = service.upload(2L, 102L, "INLINE",
                List.of(file("私有截图.png", "img".getBytes(), "image/png"))).get(0);
        Long id = saved.getAttachmentId();

        // 切到非成员 lisi（lisi 虽是 SEC 的 GUEST——改为完全非成员：用 user 1 降级）
        loginAs(1L, "admin", false); // admin 降级且非 SEC 成员
        SqlSession s2 = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service2 = newService(s2);
        assertThrows(BusinessException.class, () -> service2.requireAttachment(id),
                "非成员读 PRIVATE 空间图片应被拒绝");
    }

    @Test
    void removedAttachmentReturnsNotFound() throws Exception {
        seedPage();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);

        WikiAttachment saved = service.upload(1L, 101L, "FILE",
                List.of(file("手册.pdf", "pdf".getBytes(), "application/pdf"))).get(0);
        Long id = saved.getAttachmentId();

        // 下载可用（requireAttachment + resolveFile）
        Path path = service.resolveFile(service.requireAttachment(id));
        assertTrue(java.nio.file.Files.exists(path));

        // 逻辑删除后再下载 → 不存在
        service.removeAttachment(id);
        assertThrows(BusinessException.class, () -> service.requireAttachment(id),
                "删除后下载应返回不存在");
    }

    @Test
    void guestCanListButNotDelete() throws Exception {
        seedPage();
        SqlSession s = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service = newService(s);
        WikiAttachment saved = service.upload(1L, 101L, "FILE",
                List.of(file("a.txt", "a".getBytes(), "text/plain"))).get(0);

        // lisi 不是 DEV 成员但 PUBLIC 可读列表
        loginAs(3L, "lisi", false);
        SqlSession s2 = sqlSessionFactory.openSession(true);
        WikiAttachmentServiceImpl service2 = newService(s2);
        assertEquals(1, service2.selectByPage(101L).size(), "PUBLIC 页面附件列表对非成员可读");

        // 删除需要写权限
        assertThrows(BusinessException.class, () -> service2.removeAttachment(saved.getAttachmentId()));
    }
}
