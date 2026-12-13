package com.aip.platform.pm.service;

import com.aip.platform.pm.dto.IssueLinkCreateDTO;
import com.aip.platform.pm.entity.PmIssueLink;

import java.util.List;

/**
 * 议题关联服务
 */
public interface IIssueLinkService {

    Long createLink(IssueLinkCreateDTO dto);

    List<PmIssueLink> listLinks(Long issueId);
}
