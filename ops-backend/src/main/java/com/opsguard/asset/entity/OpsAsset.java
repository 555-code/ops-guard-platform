package com.opsguard.asset.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运维设备台账实体（同学 A 负责 · modelCode 与 Python 细粒度分类标签严格对齐）
 */
@Data
@TableName("ops_asset")
public class OpsAsset {
    @TableId(type = IdType.AUTO)
    private Long id;
    @NotBlank(message = "资产编号不能为空")
    private String assetCode;
    @NotBlank(message = "设备名称不能为空")
    private String assetName;
    @NotBlank(message = "设备大类不能为空")
    private String deviceType;
    @NotBlank(message = "设备厂商不能为空")
    private String vendor;
    @NotBlank(message = "细粒度型号编码不能为空")
    private String modelCode;
    @NotBlank(message = "型号全称不能为空")
    private String modelName;
    private String ipAddress;
    private String location;
    private String firmwareVersion;
    private String knownRisks;
    private String sopSummary;
    private Integer status;
    private Long ownerId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
