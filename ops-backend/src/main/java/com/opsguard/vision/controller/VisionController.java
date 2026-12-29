package com.opsguard.vision.controller;

import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.vision.service.VisionClientService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 图像细粒度识别与人工修正控制器（同学 A 负责）
 */
@RestController
@RequestMapping("/api/vision")
public class VisionController {

    private final VisionClientService visionClientService;

    public VisionController(VisionClientService visionClientService) {
        this.visionClientService = visionClientService;
    }

    /** 低置信度(<0.6)或服务降级时，人工确认/修正设备型号并重新关联台账 */
    @PutMapping("/recognition/{id}/confirm")
    @OperLog(module = "设备识别", action = "人工修正设备型号")
    public Result<Map<String, Object>> confirmModel(
            @PathVariable Long id,
            @Valid @RequestBody ConfirmRequest req
    ) {
        return Result.ok(visionClientService.confirmDeviceModel(id, req.getFinalModelCode(), req.getRemark()));
    }

    @Data
    public static class ConfirmRequest {
        @NotBlank(message = "请选择确认后的设备型号编码")
        private String finalModelCode;
        private String remark;
    }
}
