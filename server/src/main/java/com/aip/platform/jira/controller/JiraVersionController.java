package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraVersion;
import com.aip.platform.jira.service.IJiraVersionService;
import com.aip.platform.jira.vo.JiraVersionReleaseVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * JIRA 版本与路线图接口
 *
 * <p>查询走登录态 + 项目数据权限；创建需 {@code jira:release:add}，
 * 编辑/发布/归档/发布说明需 {@code jira:release:edit}，删除需 {@code jira:release:remove}。</p>
 */
@RestController
@RequestMapping("/api/jira/version")
@RequiredArgsConstructor
public class JiraVersionController {

    private final IJiraVersionService versionService;

    /**
     * 项目版本列表（含修复/影响版本聚合统计；includeArchived=true 时含归档）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraVersion>> list(@RequestParam("projectId") Long projectId,
                                      @RequestParam(value = "includeArchived", required = false,
                                              defaultValue = "false") boolean includeArchived) {
        return R.ok(versionService.selectVersions(projectId, includeArchived));
    }

    /**
     * 版本详情（含按修复版本聚合的状态类别统计与修复 Issue 列表）
     */
    @GetMapping("/{versionId}")
    public R<JiraVersion> detail(@PathVariable("versionId") Long versionId) {
        return R.ok(versionService.selectVersionDetail(versionId));
    }

    /**
     * 创建版本
     */
    @PreAuthorize("@permissionChecker.has('jira:release:add')")
    @PostMapping({"", "/add"})
    public R<JiraVersion> add(@RequestBody JiraVersion version) {
        versionService.insertVersion(version);
        return R.ok("新增成功", version);
    }

    /**
     * 编辑版本（仅未发布版本可编辑）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraVersion version) {
        versionService.updateVersion(version);
        return R.ok();
    }

    /**
     * 删除版本（仅未发布且无 Issue 关联时物理删除；有关联需 confirmed 逻辑删除；
     * 已发布/已归档版本删除被阻止，建议改用归档）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:remove')")
    @DeleteMapping({"/{versionId}", "/remove/{versionId}"})
    public R<Void> remove(@PathVariable("versionId") Long versionId,
                          @RequestParam(value = "confirmed", required = false,
                                  defaultValue = "false") boolean confirmed) {
        versionService.deleteVersion(versionId, confirmed);
        return R.ok();
    }

    /**
     * 发布版本（未完成修复 Issue 须已移出或允许遗留；发布说明固定为只读快照）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:edit')")
    @PutMapping("/release/{versionId}")
    public R<Void> release(@PathVariable("versionId") Long versionId,
                           @RequestBody(required = false) JiraVersionReleaseVO body) {
        versionService.releaseVersion(versionId, body != null && Boolean.TRUE.equals(body.getAllowLeftover()));
        return R.ok();
    }

    /**
     * 归档版本（归档后在版本下拉与路线图中隐藏）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:edit')")
    @PutMapping("/archive/{versionId}")
    public R<Void> archive(@PathVariable("versionId") Long versionId) {
        versionService.archiveVersion(versionId);
        return R.ok();
    }

    /**
     * 生成发布说明草稿（按修复版本 Issue 的类型分组，含编号与标题）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:edit')")
    @PutMapping("/notes/generate/{versionId}")
    public R<JiraVersion> generateNotes(@PathVariable("versionId") Long versionId) {
        return R.ok("草稿已生成", versionService.generateNotes(versionId));
    }

    /**
     * 编辑保存发布说明（仅未发布版本可改；发布后为只读快照）
     */
    @PreAuthorize("@permissionChecker.has('jira:release:edit')")
    @PutMapping("/notes")
    public R<Void> updateNotes(@RequestBody JiraVersion body) {
        if (body == null || body.getVersionId() == null) {
            return R.fail("版本ID不能为空");
        }
        versionService.updateNotes(body.getVersionId(), body.getNotesMd());
        return R.ok();
    }

    /**
     * 路线图时间线数据：非归档版本 + Epic + 有日期 Issue（逾期标记；无日期不返回），
     * assigneeId 可选（按经办人切换泳道）
     */
    @GetMapping("/roadmap")
    public R<Map<String, Object>> roadmap(@RequestParam("projectId") Long projectId,
                                           @RequestParam(value = "assigneeId", required = false) Long assigneeId) {
        return R.ok(versionService.selectRoadmap(projectId, assigneeId));
    }
}
