package com.opsguard.plagiarism.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时为尚未建立 SimHash 索引的历史/种子文档补齐索引，保证 LSH 查重可召回全库文档。
 */
@Slf4j
@Component
@Order(100)
public class SimHashIndexBootstrap implements ApplicationRunner {

    private final OpsDocumentMapper documentMapper;
    private final SimHashLshService simHashLshService;

    public SimHashIndexBootstrap(OpsDocumentMapper documentMapper, SimHashLshService simHashLshService) {
        this.documentMapper = documentMapper;
        this.simHashLshService = simHashLshService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            List<OpsDocument> missing = documentMapper.selectList(
                    new LambdaQueryWrapper<OpsDocument>()
                            .notInSql(OpsDocument::getId, "SELECT doc_id FROM ops_simhash_index")
                            .orderByAsc(OpsDocument::getId)
            );
            int indexed = 0;
            for (OpsDocument doc : missing) {
                if (doc.getPlainContent() == null || doc.getPlainContent().isBlank()) {
                    continue;
                }
                if (simHashLshService.indexDocumentOnly(doc) != null) {
                    indexed++;
                }
            }
            if (indexed > 0) {
                log.info("已为 {} 篇缺失索引的运维文档补齐 SimHash+LSH 索引", indexed);
            }
        } catch (Exception ex) {
            log.warn("SimHash 历史文档索引补齐跳过（请确认已导入 sql/schema.sql）: {}", ex.getMessage());
        }
    }
}
