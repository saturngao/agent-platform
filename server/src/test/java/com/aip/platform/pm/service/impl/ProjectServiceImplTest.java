package com.aip.platform.pm.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.ProjectCreateDTO;
import com.aip.platform.pm.dto.ProjectMemberDTO;
import com.aip.platform.pm.dto.ProjectQueryDTO;
import com.aip.platform.pm.dto.ProjectUpdateDTO;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.mapper.PmProjectMapper;
import com.aip.platform.pm.mapper.PmProjectMemberMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectServiceImplTest {

    @Mock
    private PmProjectMapper projectMapper;

    @Mock
    private PmProjectMemberMapper memberMapper;

    @InjectMocks
    private ProjectServiceImpl service;

    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", projectMapper);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUserId).thenReturn(10L);
        security.when(SecurityUtils::isSuperAdmin).thenReturn(false);
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    @Test
    void createsProjectAndAddsCreatorAsOwner() {
        ProjectCreateDTO dto = new ProjectCreateDTO();
        dto.setProjectKey("PROJ");
        dto.setProjectName("研发项目");
        when(projectMapper.selectOne(any())).thenReturn(null);
        when(projectMapper.insert(any(PmProject.class))).thenReturn(1);
        when(memberMapper.insert(any(PmProjectMember.class))).thenReturn(1);

        service.createProject(dto);

        verify(memberMapper).insert(argThat((PmProjectMember member) -> Objects.equals(10L, member.getUserId())
                && "OWNER".equals(member.getRole())));
    }

    @Test
    void listsOnlyProjectsWhereUserIsMember() {
        when(memberMapper.selectList(any())).thenReturn(List.of(member(1L, 10L, "MEMBER")));
        when(projectMapper.selectBatchIds(anyCollection())).thenReturn(List.of(project(1L, "PROJ")));

        List<PmProject> projects = service.listMyProjects(new ProjectQueryDTO());

        assertEquals(1, projects.size());
        assertEquals("PROJ", projects.get(0).getProjectKey());
    }

    @Test
    void superAdminListsAllProjects() {
        security.when(SecurityUtils::isSuperAdmin).thenReturn(true);
        when(projectMapper.selectList(any())).thenReturn(List.of(project(1L, "PROJ")));

        List<PmProject> projects = service.listMyProjects(new ProjectQueryDTO());

        assertEquals(1, projects.size());
    }

    @Test
    void nonMemberCannotViewProject() {
        when(memberMapper.selectOne(any())).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.getProject(99L));
    }

    @Test
    void ordinaryMemberCannotUpdateProject() {
        when(memberMapper.selectOne(any())).thenReturn(member(1L, 10L, "MEMBER"));
        ProjectUpdateDTO dto = new ProjectUpdateDTO();
        dto.setProjectId(1L);
        dto.setProjectName("新名称");

        assertThrows(BusinessException.class, () -> service.updateProject(dto));
    }

    @Test
    void adminCanUpdateProject() {
        when(memberMapper.selectOne(any())).thenReturn(member(1L, 10L, "ADMIN"));
        when(projectMapper.updateById(any(PmProject.class))).thenReturn(1);
        ProjectUpdateDTO dto = new ProjectUpdateDTO();
        dto.setProjectId(1L);
        dto.setProjectName("新名称");

        service.updateProject(dto);

        verify(projectMapper).updateById(argThat((PmProject project) -> "新名称".equals(project.getProjectName())));
    }

    @Test
    void adminCanAddProjectMember() {
        when(memberMapper.selectOne(any())).thenReturn(member(1L, 10L, "ADMIN"));
        when(memberMapper.insert(any(PmProjectMember.class))).thenReturn(1);
        ProjectMemberDTO dto = new ProjectMemberDTO();
        dto.setProjectId(1L);
        dto.setUserId(11L);
        dto.setRole("MEMBER");

        service.addMember(dto);

        verify(memberMapper).insert(argThat((PmProjectMember member) -> Objects.equals(11L, member.getUserId())));
    }

    private PmProjectMember member(Long projectId, Long userId, String role) {
        PmProjectMember member = new PmProjectMember();
        member.setProjectId(projectId);
        member.setUserId(userId);
        member.setRole(role);
        return member;
    }

    private PmProject project(Long projectId, String key) {
        PmProject project = new PmProject();
        project.setProjectId(projectId);
        project.setProjectKey(key);
        return project;
    }
}
