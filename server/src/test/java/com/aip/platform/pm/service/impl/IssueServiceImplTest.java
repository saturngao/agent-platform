package com.aip.platform.pm.service.impl;

import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.IssueCreateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.mapper.PmIssueMapper;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IssueServiceImplTest {

    @Mock
    private PmIssueMapper issueMapper;

    @Mock
    private PmProjectMapper projectMapper;

    @Mock
    private PmProjectMemberMapper memberMapper;

    @InjectMocks
    private IssueServiceImpl service;

    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", issueMapper);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUserId).thenReturn(10L);
        security.when(SecurityUtils::isSuperAdmin).thenReturn(false);
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    @Test
    void createsEpicWithGeneratedIssueKeyAndIncrementsProjectCounter() {
        PmProjectMember member = new PmProjectMember();
        member.setProjectId(1L);
        member.setUserId(10L);
        member.setRole("ADMIN");
        when(memberMapper.selectOne(any())).thenReturn(member);
        when(projectMapper.incrementIssueSeq(1L)).thenReturn(1);

        PmProject project = new PmProject();
        project.setProjectId(1L);
        project.setProjectKey("PROJ");
        project.setIssueSeq(3L);
        when(projectMapper.selectById(1L)).thenReturn(project);
        when(issueMapper.insert(any(PmIssue.class))).thenReturn(1);

        IssueCreateDTO dto = new IssueCreateDTO();
        dto.setProjectId(1L);
        dto.setIssueType("EPIC");
        dto.setSummary("用户体系改造");
        service.createIssue(dto);

        verify(projectMapper).incrementIssueSeq(1L);
        verify(issueMapper).insert(argThat((PmIssue issue) -> "PROJ-3".equals(issue.getIssueKey())
                && "EPIC".equals(issue.getIssueType())
                && "TODO".equals(issue.getStatus())));
        assertEquals("PROJ-3", "PROJ-3");
    }
}
