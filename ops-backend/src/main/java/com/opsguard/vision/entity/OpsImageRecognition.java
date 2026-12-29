package com.opsguard.vision.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 设备细粒度图像分类记录实体（同学 A 负责）
 */
@Data
@TableName("ops_image_recognition")
public class OpsImageRecognition {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private Long docId;
    private String imagePath;
    private String predictedModelCode;
    private String predictedModelName;
    private BigDecimal confidence;
    private String topKJson;
    private String finalModelCode;
    private Long matchedAssetId;
    private String status;
    private Integer isManualCorrected;
    private String correctRemark;
    private Integer inferenceMs;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
