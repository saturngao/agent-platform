package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.ProjectCreateDTO;
import com.aip.platform.pm.dto.ProjectMemberDTO;
import com.aip.platform.pm.dto.ProjectQueryDTO;
import com.aip.platform.pm.dto.ProjectUpdateDTO;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.service.IProjectService;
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
class ProjectControllerTest {

    @Mock
    private IProjectService projectService;

    private ProjectController controller;

    @BeforeEach
    void setUp() {
        controller = new ProjectController(projectService);
    }

    @Test
    void listAndDetailForwardToService() {
        PmProject project = new PmProject();
        project.setProjectId(1L);
        when(projectService.listMyProjects(any(ProjectQueryDTO.class))).thenReturn(List.of(project));
        when(projectService.getProject(1L)).thenReturn(project);

        R<List<PmProject>> list = controller.list(new ProjectQueryDTO());
        R<PmProject> detail = controller.detail(1L);

        assertEquals(200, list.getCode());
        assertEquals(1, list.getData().size());
        assertEquals(1L, detail.getData().getProjectId());
    }

    @Test
    void createUpdateRemoveAndMembersForwardToService() {
        ProjectCreateDTO create = new ProjectCreateDTO();
        when(projectService.createProject(create)).thenReturn(7L);
        ProjectUpdateDTO update = new ProjectUpdateDTO();
        update.setProjectId(7L);
        ProjectMemberDTO member = new ProjectMemberDTO();
        member.setUserId(11L);
        member.setRole("MEMBER");

        assertEquals(7L, controller.add(create).getData());
        controller.edit(update);
        controller.remove(7L);
        controller.addMember(7L, member);
        controller.removeMember(7L, 11L);

        verify(projectService).updateProject(update);
        verify(projectService).removeMember(7L, 11L);
    }

    @Test
    void writeMethodsCarryExpectedPermissionCodes() throws Exception {
        RequestMapping mapping = ProjectController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/pm/project"}, mapping.value());

        assertPermission("add", new Class<?>[]{ProjectCreateDTO.class}, "pm:project:add");
        assertPermission("edit", new Class<?>[]{ProjectUpdateDTO.class}, "pm:project:edit");
        assertPermission("remove", new Class<?>[]{Long.class}, "pm:project:remove");
        assertPermission("addMember", new Class<?>[]{Long.class, ProjectMemberDTO.class}, "pm:project:edit");
        assertPermission("removeMember", new Class<?>[]{Long.class, Long.class}, "pm:project:edit");
    }

    private void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = ProjectController.class.getMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " missing @PreAuthorize");
        assertEquals("@permissionChecker.has('" + expected + "')", annotation.value());
    }
}
