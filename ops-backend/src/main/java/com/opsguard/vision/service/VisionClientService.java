package com.opsguard.vision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.storage.FileStorageService;
import com.opsguard.vision.entity.OpsImageRecognition;
import com.opsguard.vision.mapper.OpsImageRecognitionMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.*;

/**
 * 同学 A 负责：调用 Python FastAPI (:8001) 执行细粒度设备分类，内置超时降级与台账自动匹配
 */
@Slf4j
@Service
public class VisionClientService {

    private final OpsProperties opsProperties;
    private final FileStorageService fileStorageService;
    private final OpsImageRecognitionMapper recognitionMapper;
    private final OpsAssetMapper assetMapper;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public VisionClientService(
            OpsProperties opsProperties,
            FileStorageService fileStorageService,
            OpsImageRecognitionMapper recognitionMapper,
            OpsAssetMapper assetMapper,
            ObjectMapper objectMapper
    ) {
        this.opsProperties = opsProperties;
        this.fileStorageService = fileStorageService;
        this.recognitionMapper = recognitionMapper;
        this.assetMapper = assetMapper;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(opsProperties.getVision().getConnectTimeoutMs());
        factory.setReadTimeout(opsProperties.getVision().getReadTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(opsProperties.getVision().getBaseUrl())
                .requestFactory(factory)
                .build();
    }

    /**
     * 执行设备图像细粒度分类、保存结果并自动匹配设备台账；Python 离线/超时时自动降级为 DEGRADED
     */
    public Map<String, Object> recognizeAndLinkAsset(Long taskId, Long docId, MultipartFile imageFile) {
        String savedPath = fileStorageService.saveImage(imageFile);

        OpsImageRecognition record = new OpsImageRecognition();
        record.setTaskId(taskId);
        record.setDocId(docId);
        record.setImagePath(savedPath);
        record.setIsManualCorrected(0);

        List<CandidateItem> topK = List.of();
        OpsAsset matchedAsset = null;

        try {
            byte[] imageBytes = imageFile.getBytes();
            String originalName = imageFile.getOriginalFilename() != null ? imageFile.getOriginalFilename() : "device.jpg";
            ByteArrayResource resource = new ByteArrayResource(imageBytes) {
                @Override
                public String getFilename() {
                    return originalName;
                }
            };

            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", resource);
            body.add("top_k", 3);

            PythonClassifyResp resp = restClient.post()
                    .uri("/api/v1/classify")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(PythonClassifyResp.class);

            if (resp != null && resp.getTopK() != null && !resp.getTopK().isEmpty()) {
                topK = resp.getTopK();
                CandidateItem top1 = topK.get(0);
                double conf = top1.getConfidence() != null ? top1.getConfidence() : 0.0;
                double threshold = opsProperties.getVision().getLowConfidenceThreshold();

                record.setPredictedModelCode(top1.getModelCode());
                record.setPredictedModelName(top1.getModelName());
                record.setConfidence(BigDecimal.valueOf(conf));
                record.setTopKJson(objectMapper.writeValueAsString(topK));
                record.setFinalModelCode(top1.getModelCode());
                record.setInferenceMs(resp.getInferenceMs() != null ? resp.getInferenceMs() : 0);
                record.setStatus(conf < threshold ? "LOW_CONFIDENCE" : "SUCCESS");

                matchedAsset = findAssetByModelCode(top1.getModelCode());
                if (matchedAsset != null) {
                    record.setMatchedAssetId(matchedAsset.getId());
                }
            } else {
                record.setStatus("DEGRADED");
                record.setCorrectRemark("视觉识别服务返回空候选列表，已降级为手动选设备");
            }
        } catch (Exception ex) {
            log.warn("调用 Python 细粒度图像分类服务失败，触发自动降级 DEGRADED: {}", ex.getMessage());
            record.setStatus("DEGRADED");
            record.setTopKJson("[]");
            record.setCorrectRemark("视觉服务暂不可用或超时，请手动从设备台账选择型号");
        }

        recognitionMapper.insert(record);
        return buildResultMap(record, topK, matchedAsset);
    }

    /**
     * 低置信度人工修正 / 降级后人工指定设备型号
     */
    public Map<String, Object> confirmDeviceModel(Long recognitionId, String finalModelCode, String remark) {
        OpsImageRecognition record = recognitionMapper.selectById(recognitionId);
        if (record == null) {
            throw new BizException(404, "未找到对应的图像识别记录");
        }
        OpsAsset matchedAsset = findAssetByModelCode(finalModelCode);
        if (matchedAsset == null) {
            throw new BizException(400, "设备台账中不存在型号编码: " + finalModelCode);
        }

        record.setFinalModelCode(finalModelCode);
        record.setMatchedAssetId(matchedAsset.getId());
        record.setStatus("CONFIRMED");
        record.setIsManualCorrected(1);
        record.setCorrectRemark(remark != null && !remark.isBlank() ? remark : "已由运维人员人工确认设备型号");
        recognitionMapper.updateById(record);

        List<CandidateItem> topK = parseTopK(record.getTopKJson());
        return buildResultMap(record, topK, matchedAsset);
    }

    public OpsAsset findAssetByModelCode(String modelCode) {
        if (modelCode == null || modelCode.isBlank()) {
            return null;
        }
        return assetMapper.selectOne(
                new LambdaQueryWrapper<OpsAsset>()
                        .eq(OpsAsset::getModelCode, modelCode)
                        .last("LIMIT 1")
        );
    }

    private List<CandidateItem> parseTopK(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return Arrays.asList(objectMapper.readValue(json, CandidateItem[].class));
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Object> buildResultMap(OpsImageRecognition record, List<CandidateItem> topK, OpsAsset asset) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("recognitionId", record.getId());
        map.put("imageUrl", record.getImagePath());
        map.put("status", record.getStatus());
        map.put("predictedModelCode", record.getPredictedModelCode());
        map.put("predictedModelName", record.getPredictedModelName());
        map.put("finalModelCode", record.getFinalModelCode());
        map.put("confidence", record.getConfidence());
        map.put("inferenceMs", record.getInferenceMs());
        map.put("needManualConfirm", "LOW_CONFIDENCE".equals(record.getStatus()) || "DEGRADED".equals(record.getStatus()));
        map.put("isManualCorrected", record.getIsManualCorrected() != null && record.getIsManualCorrected() == 1);
        map.put("remark", record.getCorrectRemark());
        map.put("topK", topK);
        map.put("matchedAsset", asset);
        return map;
    }

    @Data
    public static class PythonClassifyResp {
        private Integer code;
        private String message;
        @JsonProperty("stub_mode")
        private Boolean stubMode;
        @JsonProperty("inference_ms")
        private Integer inferenceMs;
        @JsonProperty("top_k")
        private List<CandidateItem> topK;
    }

    @Data
    public static class CandidateItem {
        @JsonProperty("model_code")
        private String modelCode;
        @JsonProperty("model_name")
        private String modelName;
        private Double confidence;
    }
}
