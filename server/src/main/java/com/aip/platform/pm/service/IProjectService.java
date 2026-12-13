package com.aip.platform.pm.service;

import com.aip.platform.pm.dto.ProjectCreateDTO;
import com.aip.platform.pm.dto.ProjectMemberDTO;
import com.aip.platform.pm.dto.ProjectQueryDTO;
import com.aip.platform.pm.dto.ProjectUpdateDTO;
import com.aip.platform.pm.entity.PmProject;

import java.util.List;

/**
 * 项目服务
 */
public interface IProjectService {

    Long createProject(ProjectCreateDTO dto);

    List<PmProject> listMyProjects(ProjectQueryDTO query);

    PmProject getProject(Long projectId);

    void updateProject(ProjectUpdateDTO dto);

    void deleteProject(Long projectId);

    void addMember(ProjectMemberDTO dto);

    void removeMember(Long projectId, Long userId);
}
