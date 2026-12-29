package com.opsguard.rag.controller;

import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.UserContext;
import com.opsguard.rag.service.AnalysisOrchestratorService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 联合分析工作台入口控制器（阶段一：并行查重 + 设备图像细粒度分类 + 历史任务回溯）
 */
@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private final AnalysisOrchestratorService orchestratorService;

    public AnalysisController(AnalysisOrchestratorService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    @PostMapping(value = "/submit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @OperLog(module = "智能分析", action = "提交图文联合查重与设备识别")
    public Result<Map<String, Object>> submit(
            @RequestParam("title") String title,
            @RequestParam(value = "categoryId", required = false, defaultValue = "1") Long categoryId,
            @RequestParam(value = "docFile", required = false) MultipartFile docFile,
            @RequestParam(value = "content", required = false) String content,
            @RequestParam(value = "deviceImage", required = false) MultipartFile deviceImage
    ) {
        return Result.ok(orchestratorService.submitStageOne(
                UserContext.getUserId(), title, categoryId, docFile, content, deviceImage
        ));
    }

    /** 查询近期联合分析任务历史（工程师仅看本人，主管/管理员看全局） */
    @GetMapping("/tasks")
    public Result<List<Map<String, Object>>> listTasks(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(orchestratorService.listRecentTasks(UserContext.get(), limit));
    }

    /** 恢复指定历史分析任务的阶段一与阶段二完整快照 */
    @GetMapping("/tasks/{taskId}")
    public Result<Map<String, Object>> taskDetail(@PathVariable Long taskId) {
        return Result.ok(orchestratorService.getTaskDetail(taskId, UserContext.get()));
    }
}
