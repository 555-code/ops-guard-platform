package com.opsguard.doc.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.exception.BizException;
import com.opsguard.doc.entity.OpsDocCategory;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocCategoryMapper;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 同学 C：树形运维文档目录管理服务（查询、新增、编辑、删除与合法性校验）。
 */
@Service
public class DocCategoryService {

    private final OpsDocCategoryMapper categoryMapper;
    private final OpsDocumentMapper documentMapper;

    public DocCategoryService(OpsDocCategoryMapper categoryMapper, OpsDocumentMapper documentMapper) {
        this.categoryMapper = categoryMapper;
        this.documentMapper = documentMapper;
    }

    /** 返回完整目录树（按 parentId、sortOrder、id 排序）。 */
    public List<OpsDocCategory> tree() {
        List<OpsDocCategory> all = categoryMapper.selectList(
                new LambdaQueryWrapper<OpsDocCategory>()
                        .orderByAsc(OpsDocCategory::getParentId)
                        .orderByAsc(OpsDocCategory::getSortOrder)
                        .orderByAsc(OpsDocCategory::getId)
        );
        Map<Long, OpsDocCategory> map = new LinkedHashMap<>();
        for (OpsDocCategory c : all) {
            c.setChildren(new ArrayList<>());
            map.put(c.getId(), c);
        }
        List<OpsDocCategory> roots = new ArrayList<>();
        for (OpsDocCategory c : all) {
            Long parentId = c.getParentId();
            if (parentId == null || parentId == 0L) {
                roots.add(c);
            } else {
                OpsDocCategory parent = map.get(parentId);
                if (parent != null && !Objects.equals(parent.getId(), c.getId())) {
                    parent.getChildren().add(c);
                } else {
                    roots.add(c);
                }
            }
        }
        sortRecursively(roots);
        return roots;
    }

    private void sortRecursively(List<OpsDocCategory> nodes) {
        nodes.sort(Comparator.comparing((OpsDocCategory c) -> c.getSortOrder() == null ? 0 : c.getSortOrder())
                .thenComparing(c -> c.getId() == null ? 0L : c.getId()));
        for (OpsDocCategory node : nodes) {
            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                sortRecursively(node.getChildren());
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public OpsDocCategory create(OpsDocCategory req) {
        if (req == null) {
            throw new BizException(400, "目录参数不能为空");
        }
        String name = requireName(req.getCategoryName());
        Long parentId = req.getParentId() == null ? 0L : req.getParentId();
        validateParent(parentId, null);
        validateNameUnique(parentId, name, null);

        OpsDocCategory entity = new OpsDocCategory();
        entity.setParentId(parentId);
        entity.setCategoryName(name);
        entity.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        entity.setDescription(req.getDescription() == null ? null : req.getDescription().trim());
        categoryMapper.insert(entity);
        return categoryMapper.selectById(entity.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public OpsDocCategory update(Long id, OpsDocCategory req) {
        OpsDocCategory existing = categoryMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "目录不存在");
        }
        if (req == null) {
            throw new BizException(400, "目录参数不能为空");
        }
        String name = requireName(req.getCategoryName());
        Long parentId = req.getParentId() == null ? existing.getParentId() : req.getParentId();
        if (parentId == null) {
            parentId = 0L;
        }
        validateParent(parentId, id);
        validateNameUnique(parentId, name, id);

        existing.setParentId(parentId);
        existing.setCategoryName(name);
        if (req.getSortOrder() != null) {
            existing.setSortOrder(req.getSortOrder());
        }
        existing.setDescription(req.getDescription() == null ? null : req.getDescription().trim());
        categoryMapper.updateById(existing);
        return categoryMapper.selectById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        OpsDocCategory existing = categoryMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "目录不存在");
        }
        Long childCount = categoryMapper.selectCount(
                new LambdaQueryWrapper<OpsDocCategory>().eq(OpsDocCategory::getParentId, id)
        );
        if (childCount != null && childCount > 0) {
            throw new BizException(400, "该目录下存在子目录，请先删除或移动子目录");
        }
        Long docCount = documentMapper.selectCount(
                new LambdaQueryWrapper<OpsDocument>().eq(OpsDocument::getCategoryId, id)
        );
        if (docCount != null && docCount > 0) {
            throw new BizException(400, "该目录下存在文档，无法删除");
        }
        categoryMapper.deleteById(id);
    }

    private String requireName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BizException(400, "目录名称不能为空");
        }
        String name = rawName.trim();
        if (name.length() > 80) {
            throw new BizException(400, "目录名称长度不能超过 80 个字符");
        }
        return name;
    }

    private void validateParent(Long parentId, Long currentId) {
        if (parentId == null || parentId == 0L) {
            return;
        }
        if (Objects.equals(parentId, currentId)) {
            throw new BizException(400, "父目录不能选择自身");
        }
        OpsDocCategory parent = categoryMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException(400, "父目录不存在");
        }
        // 防止把目录移动到自己的子孙目录下形成环
        if (currentId != null) {
            Long cursor = parentId;
            Set<Long> visited = new HashSet<>();
            while (cursor != null && cursor != 0L && visited.add(cursor)) {
                if (Objects.equals(cursor, currentId)) {
                    throw new BizException(400, "不能将目录移动到其子目录下");
                }
                OpsDocCategory node = categoryMapper.selectById(cursor);
                if (node == null) {
                    break;
                }
                cursor = node.getParentId();
            }
        }
    }

    private void validateNameUnique(Long parentId, String name, Long excludeId) {
        LambdaQueryWrapper<OpsDocCategory> wrapper = new LambdaQueryWrapper<OpsDocCategory>()
                .eq(OpsDocCategory::getParentId, parentId)
                .eq(OpsDocCategory::getCategoryName, name)
                .ne(excludeId != null, OpsDocCategory::getId, excludeId);
        Long count = categoryMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "同一父目录下已存在同名目录：" + name);
        }
    }
}
