package com.aip.platform.wiki.controller;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiAttachmentDownloadDTO;
import com.aip.platform.wiki.dto.WikiAttachmentQueryDTO;
import com.aip.platform.wiki.dto.WikiAttachmentUploadDTO;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.service.IWikiAttachmentService;
import com.aip.platform.wiki.service.impl.WikiAttachmentServiceImpl;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 附件接口单测：JUnit 5 + Mockito，不启动 Spring 上下文、不连库。
 */
@ExtendWith(MockitoExtension.class)
class WikiAttachmentControllerTest {

    @Mock
    private IWikiAttachmentService attachmentService;

    private WikiAttachmentController controller;

    @BeforeEach
    void setUp() {
        controller = new WikiAttachmentController(attachmentService);
    }

    @Test
    void uploadForwardsFileAndPageIdToService() {
        MultipartFile file = mock(MultipartFile.class);
        WikiAttachment saved = new WikiAttachment();
        saved.setAttachmentId(5L);
        saved.setPageId(100L);
        saved.setFileName("方案.pdf");
        when(attachmentService.upload(any(WikiAttachmentUploadDTO.class), any(MultipartFile.class)))
                .thenReturn(saved);

        R<WikiAttachment> response = controller.upload(file, 100L);

        assertEquals(200, response.getCode());
        assertEquals(5L, response.getData().getAttachmentId());

        ArgumentCaptor<WikiAttachmentUploadDTO> captor = ArgumentCaptor.forClass(WikiAttachmentUploadDTO.class);
        verify(attachmentService).upload(captor.capture(), any(MultipartFile.class));
        assertEquals(100L, captor.getValue().getPageId());
    }

    @Test
    void listReturnsValidAttachmentsOfPage() {
        WikiAttachment attachment = new WikiAttachment();
        attachment.setAttachmentId(5L);
        attachment.setPageId(100L);
        when(attachmentService.listByPage(any(WikiAttachmentQueryDTO.class))).thenReturn(List.of(attachment));

        R<List<WikiAttachment>> response = controller.list(100L);

        assertEquals(200, response.getCode());
        assertEquals(1, response.getData().size());

        ArgumentCaptor<WikiAttachmentQueryDTO> captor = ArgumentCaptor.forClass(WikiAttachmentQueryDTO.class);
        verify(attachmentService).listByPage(captor.capture());
        assertEquals(100L, captor.getValue().getPageId());
    }

    @Test
    void removeForwardsToService() {
        assertEquals(200, controller.remove(5L).getCode());
        verify(attachmentService).deleteAttachment(5L);
    }

    @Test
    void downloadUsesOriginalFileNameAndOriginalContentType() throws IOException {
        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(5L);
        download.setFileName("方案.pdf");
        download.setContentType("application/pdf");
        download.setFileSize(5L);
        download.setStream(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
        when(attachmentService.download(5L)).thenReturn(download);

        MockHttpServletResponse servletResponse = responseWithForcedCharset();
        ResponseEntity<Resource> response = controller.download(5L, servletResponse);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("application/pdf", response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        assertEquals("application/pdf", servletResponse.getContentType());
        assertEquals(5L, response.getHeaders().getContentLength());

        String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertNotNull(disposition);
        assertTrue(disposition.startsWith("attachment"), disposition);
        assertEquals("方案.pdf", ContentDisposition.parse(disposition).getFilename());

        try (InputStream in = response.getBody().getInputStream()) {
            assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /**
     * text/plain：Content-Type 头必须逐字符等于上传时保存的原始类型，不得追加 charset。
     */
    @Test
    void downloadKeepsOriginalTextPlainContentTypeWithoutCharset() {
        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(6L);
        download.setFileName("说明.txt");
        download.setContentType("text/plain");
        download.setFileSize(5L);
        download.setStream(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
        when(attachmentService.download(6L)).thenReturn(download);

        MockHttpServletResponse servletResponse = responseWithForcedCharset();
        ResponseEntity<Resource> response = controller.download(6L, servletResponse);

        assertEquals("text/plain", response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        assertEquals("text/plain", servletResponse.getContentType());
        assertEquals("text/plain", servletResponse.getHeader(HttpHeaders.CONTENT_TYPE));
        assertFalse(servletResponse.getContentType().contains("charset"),
                "原始 text/plain 不得被追加 charset：" + servletResponse.getContentType());

        String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertNotNull(disposition);
        assertEquals("说明.txt", ContentDisposition.parse(disposition).getFilename());
    }

    /**
     * image/png：二进制类型同样必须逐字符等于原始值，不得追加 charset。
     */
    @Test
    void downloadKeepsOriginalImagePngContentTypeWithoutCharset() {
        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(7L);
        download.setFileName("截图.png");
        download.setContentType("image/png");
        download.setFileSize(5L);
        download.setStream(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
        when(attachmentService.download(7L)).thenReturn(download);

        MockHttpServletResponse servletResponse = responseWithForcedCharset();
        ResponseEntity<Resource> response = controller.download(7L, servletResponse);

        assertEquals("image/png", response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        assertEquals("image/png", servletResponse.getContentType());
        assertEquals("image/png", servletResponse.getHeader(HttpHeaders.CONTENT_TYPE));
        assertFalse(servletResponse.getContentType().contains("charset"),
                "原始 image/png 不得被追加 charset：" + servletResponse.getContentType());

        String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertNotNull(disposition);
        assertEquals("截图.png", ContentDisposition.parse(disposition).getFilename());
    }

    @Test
    void downloadFallsBackToOctetStreamWhenContentTypeMissing() {
        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(5L);
        download.setFileName("方案.pdf");
        download.setContentType(null);
        download.setStream(new ByteArrayInputStream(new byte[0]));
        when(attachmentService.download(5L)).thenReturn(download);

        MockHttpServletResponse servletResponse = responseWithForcedCharset();
        ResponseEntity<Resource> response = controller.download(5L, servletResponse);

        assertEquals(MediaType.APPLICATION_OCTET_STREAM, response.getHeaders().getContentType());
        assertEquals(MediaType.APPLICATION_OCTET_STREAM_VALUE, servletResponse.getContentType());
    }

    @Test
    void downloadFallsBackToOctetStreamWhenContentTypeIllegal() {
        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(8L);
        download.setFileName("方案.pdf");
        download.setContentType("not-a-media-type");
        download.setStream(new ByteArrayInputStream(new byte[0]));
        when(attachmentService.download(8L)).thenReturn(download);

        MockHttpServletResponse servletResponse = responseWithForcedCharset();
        ResponseEntity<Resource> response = controller.download(8L, servletResponse);

        assertEquals(MediaType.APPLICATION_OCTET_STREAM_VALUE,
                response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        assertEquals(MediaType.APPLICATION_OCTET_STREAM_VALUE, servletResponse.getContentType());
    }

    @Test
    void writeMethodsCarryExpectedPermissionCodes() throws Exception {
        RequestMapping mapping = WikiAttachmentController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/wiki/attachment"}, mapping.value());

        assertPermission("upload", new Class<?>[]{MultipartFile.class, Long.class}, "wiki:attachment:upload");
        assertPermission("remove", new Class<?>[]{Long.class}, "wiki:attachment:remove");
    }

    @Test
    void queryMethodsCarryNoPermissionAnnotation() throws Exception {
        assertNull(WikiAttachmentController.class
                .getMethod("list", Long.class)
                .getAnnotation(PreAuthorize.class));
        assertNull(WikiAttachmentController.class
                .getMethod("download", Long.class, HttpServletResponse.class)
                .getAnnotation(PreAuthorize.class));
    }

    /* ------------------------- 校验失败不落盘（真实服务 + 临时目录） ------------------------- */

    @Test
    void rejectedExtensionLeavesNoFileInDirectory(@TempDir Path tmp) {
        WikiAttachmentController realController = realController(tmp, "1KB", "pdf,txt");
        MultipartFile file = multipart("payload.exe", 10L, "application/octet-stream");

        BusinessException e = assertThrows(BusinessException.class, () -> realController.upload(file, 100L));

        assertTrue(e.getMessage().contains("不支持的文件类型"));
        assertDirectoryHasNoResidue(tmp);
    }

    @Test
    void rejectedSizeLeavesNoFileInDirectory(@TempDir Path tmp) {
        WikiAttachmentController realController = realController(tmp, "1KB", "pdf,txt");
        MultipartFile file = multipart("方案.pdf", 2L * 1024L, "application/pdf");

        BusinessException e = assertThrows(BusinessException.class, () -> realController.upload(file, 100L));

        assertTrue(e.getMessage().contains("超过"));
        assertDirectoryHasNoResidue(tmp);
    }

    @Test
    void rejectedDuplicateNameLeavesNoFileInDirectory(@TempDir Path tmp) {
        WikiAttachmentMapper attachmentMapper = mock(WikiAttachmentMapper.class);
        WikiPageMapper pageMapper = mock(WikiPageMapper.class);
        WikiAttachment existing = new WikiAttachment();
        existing.setAttachmentId(1L);
        existing.setPageId(100L);
        existing.setFileName("方案.pdf");
        existing.setDelFlag(0);
        lenient().when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L));
        lenient().when(attachmentMapper.selectValidByPageId(100L)).thenReturn(List.of(existing));

        WikiAttachmentController realController = realController(tmp, "1MB", "pdf,txt", pageMapper, attachmentMapper);
        MultipartFile file = multipart("方案.pdf", 10L, "application/pdf");

        BusinessException e = assertThrows(BusinessException.class, () -> realController.upload(file, 100L));

        assertTrue(e.getMessage().contains("已存在同名附件"));
        assertDirectoryHasNoResidue(tmp);
    }

    @Test
    void acceptedUploadWritesFileUnderSpaceAndPageDirectory(@TempDir Path tmp) throws IOException {
        WikiAttachmentMapper attachmentMapper = mock(WikiAttachmentMapper.class);
        WikiPageMapper pageMapper = mock(WikiPageMapper.class);
        lenient().when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L));
        lenient().when(attachmentMapper.selectValidByPageId(100L)).thenReturn(List.of());
        lenient().when(attachmentMapper.insert(any(WikiAttachment.class))).thenReturn(1);

        WikiAttachmentController realController = realController(tmp, "1MB", "pdf,txt", pageMapper, attachmentMapper);
        MultipartFile file = multipart("方案.pdf", 5L, "application/pdf");

        R<WikiAttachment> response = realController.upload(file, 100L);

        WikiAttachment saved = response.getData();
        assertEquals("方案.pdf", saved.getFileName());
        assertEquals("application/pdf", saved.getContentType());
        assertEquals(10L, saved.getSpaceId());
        assertTrue(saved.getStoredPath().startsWith("10/100/"), saved.getStoredPath());
        assertNotNull(saved.getFileHash());
        assertEquals(64, saved.getFileHash().length());
        assertTrue(Files.exists(tmp.resolve(saved.getStoredPath())));
    }

    /* ------------------------- helpers ------------------------- */

    /**
     * 模拟 {@code server.servlet.encoding.force=true} 时 CharacterEncodingFilter 预置响应字符集的场景：
     * 只有控制器主动清掉字符集，容器才不会在 Content-Type 后追加 {@code ;charset=}。
     */
    private static MockHttpServletResponse responseWithForcedCharset() {
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        servletResponse.setCharacterEncoding(StandardCharsets.UTF_8.name());
        return servletResponse;
    }

    private WikiAttachmentController realController(Path tmp, String maxSize, String extensions) {
        WikiAttachmentMapper attachmentMapper = mock(WikiAttachmentMapper.class);
        WikiPageMapper pageMapper = mock(WikiPageMapper.class);
        lenient().when(pageMapper.selectById(100L)).thenReturn(page(100L, 10L));
        lenient().when(attachmentMapper.selectValidByPageId(100L)).thenReturn(List.of());
        return realController(tmp, maxSize, extensions, pageMapper, attachmentMapper);
    }

    private WikiAttachmentController realController(Path tmp, String maxSize, String extensions,
                                                    WikiPageMapper pageMapper, WikiAttachmentMapper attachmentMapper) {
        WikiAttachmentServiceImpl service =
                new WikiAttachmentServiceImpl(pageMapper, tmp.toString(), maxSize, extensions);
        ReflectionTestUtils.setField(service, "baseMapper", attachmentMapper);
        return new WikiAttachmentController(service);
    }

    private static WikiPage page(Long pageId, Long spaceId) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(spaceId);
        page.setDelFlag(0);
        return page;
    }

    private static MultipartFile multipart(String originalFilename, long size, String contentType) {
        MultipartFile file = mock(MultipartFile.class);
        lenient().when(file.isEmpty()).thenReturn(false);
        lenient().when(file.getOriginalFilename()).thenReturn(originalFilename);
        lenient().when(file.getSize()).thenReturn(size);
        lenient().when(file.getContentType()).thenReturn(contentType);
        try {
            lenient().when(file.getInputStream())
                    .thenReturn(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return file;
    }

    private static void assertDirectoryHasNoResidue(Path tmp) {
        try (var paths = Files.walk(tmp)) {
            List<Path> entries = paths.filter(p -> !p.equals(tmp)).toList();
            assertTrue(entries.isEmpty(), "校验失败后目录中不应有任何残留：" + entries);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = WikiAttachmentController.class.getMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " missing @PreAuthorize");
        assertEquals("@permissionChecker.has('" + expected + "')", annotation.value());
    }
}
