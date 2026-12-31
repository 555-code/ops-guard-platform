package com.opsguard.plagiarism.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 校验 sql/schema.sql 中预置的 15 篇演示文档确实包含 3 组可触发预警的相似案例，且其余文档不误报。
 */
class SeedDocSimilarityTest {

    private final SimHashAlgorithm algorithm = new SimHashAlgorithm();

    @Test
    void seedDocumentsContainThreeSimilarPairsWithinAlertThreshold() throws Exception {
        String sql = Files.readString(Path.of("..", "sql", "schema.sql"), StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("\\('([^']+)', (\\d+), 'MANUAL',\\s*\\n\\s*'([^']*)',").matcher(sql);
        List<Long> hashes = new ArrayList<>();
        int count = 0;
        while (matcher.find()) {
            count++;
            hashes.add(algorithm.simHash64(matcher.group(3)));
        }
        assertEquals(15, count, "schema.sql 应预置 15 篇演示文档");
        assertEquals(15, hashes.size());

        // 3 组故意构造的相似案例：第 1-2、3-4、5-6 篇
        for (int i = 0; i < 6; i += 2) {
            int dist = algorithm.hammingDistance(hashes.get(i), hashes.get(i + 1));
            assertTrue(dist <= 12, "种子相似文档对 " + i + "/" + (i + 1) + " 海明距离应 <= 12，实际为 " + dist);
        }
        // 除 3 组相似对外，其余任意两篇文档不应触发查重预警（避免演示时误报）
        for (int i = 0; i < hashes.size(); i++) {
            for (int j = i + 1; j < hashes.size(); j++) {
                boolean expectedSimilarPair = (i % 2 == 0) && (j == i + 1) && i < 6;
                if (!expectedSimilarPair) {
                    int dist = algorithm.hammingDistance(hashes.get(i), hashes.get(j));
                    assertTrue(dist > 12, "非相似文档 " + i + "/" + j + " 不应触发预警，实际距离为 " + dist);
                }
            }
        }
    }
}
