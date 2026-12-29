package com.opsguard.asset.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 运维设备台账管理控制器（同学 A 负责）
 */
@RestController
@RequestMapping("/api/assets")
public class AssetController {

    private final OpsAssetMapper assetMapper;

    public AssetController(OpsAssetMapper assetMapper) {
        this.assetMapper = assetMapper;
    }

    @GetMapping
    public Result<Page<OpsAsset>> pageAssets(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String deviceType
    ) {
        LambdaQueryWrapper<OpsAsset> wrapper = new LambdaQueryWrapper<OpsAsset>()
                .eq(deviceType != null && !deviceType.isBlank(), OpsAsset::getDeviceType, deviceType)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(OpsAsset::getAssetName, keyword)
                        .or().like(OpsAsset::getModelCode, keyword)
                        .or().like(OpsAsset::getModelName, keyword)
                        .or().like(OpsAsset::getIpAddress, keyword)
                )
                .orderByAsc(OpsAsset::getId);
        return Result.ok(assetMapper.selectPage(new Page<>(current, size), wrapper));
    }

    /** 提供全部设备下拉列表，供低置信度/降级时人工修正选择 */
    @GetMapping("/options")
    public Result<List<OpsAsset>> listAllOptions() {
        return Result.ok(assetMapper.selectList(
                new LambdaQueryWrapper<OpsAsset>().eq(OpsAsset::getStatus, 1).orderByAsc(OpsAsset::getId)
        ));
    }

    @PostMapping
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "设备台账", action = "新增运维设备")
    public Result<OpsAsset> createAsset(@Valid @RequestBody OpsAsset asset) {
        if (asset.getStatus() == null) {
            asset.setStatus(1);
        }
        assetMapper.insert(asset);
        return Result.ok(asset);
    }

    @PutMapping("/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "设备台账", action = "更新运维设备")
    public Result<OpsAsset> updateAsset(@PathVariable Long id, @Valid @RequestBody OpsAsset asset) {
        asset.setId(id);
        assetMapper.updateById(asset);
        return Result.ok(asset);
    }

    @DeleteMapping("/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "设备台账", action = "删除运维设备")
    public Result<Void> deleteAsset(@PathVariable Long id) {
        assetMapper.deleteById(id);
        return Result.ok();
    }
}
