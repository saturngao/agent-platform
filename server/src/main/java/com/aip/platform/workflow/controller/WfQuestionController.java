package com.aip.platform.workflow.controller;

import com.aip.platform.common.R;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.service.IWfQuestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 工作流人工介入接口（4.6）
 *
 * <p>回复后同步续跑至终态，返回实例终态；重复回复返回业务异常（全局异常处理器转 R.fail）。</p>
 */
@RestController
@RequestMapping("/api/workflow/question")
@RequiredArgsConstructor
public class WfQuestionController {

    private final IWfQuestionService questionService;

    /** 回复问题并恢复实例执行 */
    @PostMapping("/{questionId}/answer")
    public R<WfInstance> answer(@PathVariable("questionId") Long questionId,
                                @RequestBody Map<String, String> body) {
        return R.ok(questionService.answer(questionId, body.get("answer")));
    }

    /** 实例的问题列表（问题面板展示） */
    @GetMapping("/instance/{instanceId}")
    public R<List<WfQuestion>> listByInstance(@PathVariable("instanceId") Long instanceId) {
        return R.ok(questionService.selectByInstanceId(instanceId));
    }
}
