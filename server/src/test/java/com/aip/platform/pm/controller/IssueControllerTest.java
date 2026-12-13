package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.IssueCreateDTO;
import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.dto.IssueUpdateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.service.IIssueService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IssueControllerTest {

    @Mock
    private IIssueService issueService;

    private IssueController controller;

    @BeforeEach
    void setUp() {
        controller = new IssueController(issueService);
    }

    @Test
    void listAndDetailForwardToService() {
        PmIssue issue = new PmIssue();
        issue.setIssueId(1L);
        when(issueService.listIssues(any(IssueQueryDTO.class))).thenReturn(List.of(issue));
        when(issueService.getIssue(1L)).thenReturn(issue);

        R<List<PmIssue>> list = controller.list(new IssueQueryDTO());
        R<PmIssue> detail = controller.detail(1L);

        assertEquals(200, list.getCode());
        assertEquals(1, list.getData().size());
        assertEquals(1L, detail.getData().getIssueId());
    }

    @Test
    void createAndUpdateForwardToService() {
        IssueCreateDTO create = new IssueCreateDTO();
        when(issueService.createIssue(create)).thenReturn(7L);
        IssueUpdateDTO update = new IssueUpdateDTO();
        update.setIssueId(7L);
        update.setStatus("IN_PROGRESS");

        assertEquals(7L, controller.add(create).getData());
        assertEquals(200, controller.edit(update).getCode());

        verify(issueService).updateIssue(update);
    }

    @Test
    void writeMethodsCarryExpectedPermissionCodes() throws Exception {
        RequestMapping mapping = IssueController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/pm/issue"}, mapping.value());

        assertPermission("add", new Class<?>[]{IssueCreateDTO.class}, "pm:issue:add");
        assertPermission("edit", new Class<?>[]{IssueUpdateDTO.class}, "pm:issue:edit");
    }

    private void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = IssueController.class.getMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " missing @PreAuthorize");
        assertEquals("@permissionChecker.has('" + expected + "')", annotation.value());
    }
}
