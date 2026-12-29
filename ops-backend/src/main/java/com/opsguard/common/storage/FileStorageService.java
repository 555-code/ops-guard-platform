package com.opsguard.common.storage;

import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.UUID;

/**
 * 本地磁盘安全存储服务：严格校验后缀白名单并使用 UUID 文件名防止路径遍历
 */
@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_DOC_EXT = Set.of("docx", "pdf", "md", "txt");
    private static final Set<String> ALLOWED_IMG_EXT = Set.of("jpg", "jpeg", "png", "webp");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final OpsProperties opsProperties;

    public FileStorageService(OpsProperties opsProperties) {
        this.opsProperties = opsProperties;
    }

    public String saveDocument(MultipartFile file) {
        return save(file, "docs", ALLOWED_DOC_EXT);
    }

    public String saveImage(MultipartFile file) {
        return save(file, "images", ALLOWED_IMG_EXT);
    }

    public String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
    }

    private String save(MultipartFile file, String subDir, Set<String> allowedExts) {
        if (file == null || file.isEmpty()) {
            throw new BizException("上传文件不能为空");
        }
        String ext = extractExtension(file.getOriginalFilename());
        if (!allowedExts.contains(ext)) {
            throw new BizException("不支持的文件类型: ." + ext + "，允许格式: " + allowedExts);
        }

        String dateFolder = LocalDate.now().format(DATE_FMT);
        String newFileName = UUID.randomUUID().toString().replace("-", "") + "." + ext;

        Path rootDir = Paths.get(opsProperties.getStorage().getUploadDir()).toAbsolutePath().normalize();
        Path targetDir = rootDir.resolve(subDir).resolve(dateFolder).normalize();
        if (!targetDir.startsWith(rootDir)) {
            throw new BizException(400, "非法文件存储路径");
        }

        try {
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(newFileName).normalize();
            file.transferTo(targetFile.toFile());
            return "/uploads/" + subDir + "/" + dateFolder + "/" + newFileName;
        } catch (IOException ex) {
            throw new BizException(500, "保存上传文件失败: " + ex.getMessage());
        }
    }
}
