package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * AST 清单校验纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper。承担导入前的全部校验：
 * 字段完整性（缺失即整批拒绝并指出缺失字段）、路径规范化（统一 POSIX 相对路径、
 * 不含前导 {@code ./}）、排除路径（命中即整批拒绝并指出命中路径）与块标识长度上限。</p>
 *
 * <p>校验全部通过后才返回规范化后的清单副本；任何校验失败都不会产生可写入的数据，
 * 从而保证“整批拒绝、不写入任何代码块与页面”。</p>
 */
public class AstManifestValidator {

    /** 被排除的路径段：命中任一即整批拒绝 */
    public static final Set<String> EXCLUDED_PATH_SEGMENTS = Set.of(
            "node_modules", "dist", "target", ".git", "data", "code-rag");

    private final AstBlockKey blockKey;

    public AstManifestValidator() {
        this(new AstBlockKey());
    }

    public AstManifestValidator(AstBlockKey blockKey) {
        this.blockKey = blockKey == null ? new AstBlockKey() : blockKey;
    }

    /**
     * 规范化相对路径：去首尾空白、{@code \} 转 {@code /}、折叠重复 {@code /}、
     * 去掉前导 {@code ./}（含重复出现）。
     *
     * @return 规范化后的 POSIX 相对路径；入参为 null 时返回 null
     */
    public String normalizeRelPath(String relPath) {
        if (relPath == null) {
            return null;
        }
        String normalized = relPath.trim().replace('\\', '/');
        while (normalized.contains("//")) {
            normalized = normalized.replace("//", "/");
        }
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        return normalized;
    }

    /**
     * 校验整份清单并返回规范化副本（不修改入参对象）。
     *
     * @param repoId 仓库标识
     * @param blocks 清单项
     * @return 规范化后的清单副本（relPath 已规范化、symbol 已去首尾空白）
     */
    public List<WikiAstBlockItemDTO> validate(String repoId, List<WikiAstBlockItemDTO> blocks) {
        String repo = repoId == null ? "" : repoId.trim();
        if (repo.isEmpty()) {
            throw new BusinessException("仓库标识不能为空");
        }
        if (blocks == null || blocks.isEmpty()) {
            throw new BusinessException("清单中没有任何代码块");
        }

        // ---- 1. 字段完整性（缺失即整批拒绝，指出缺失字段）----
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            WikiAstBlockItemDTO item = blocks.get(i);
            int position = i + 1;
            if (item == null) {
                missing.add("第 " + position + " 项缺少 relPath、symbol、startLine、endLine");
                continue;
            }
            List<String> fields = new ArrayList<>();
            if (isBlank(item.getRelPath())) {
                fields.add("relPath");
            }
            if (item.getSymbol() == null) {
                fields.add("symbol");
            }
            if (item.getStartLine() == null) {
                fields.add("startLine");
            }
            if (item.getEndLine() == null) {
                fields.add("endLine");
            }
            if (!fields.isEmpty()) {
                missing.add("第 " + position + " 项缺少 " + String.join("、", fields));
            }
        }
        if (!missing.isEmpty()) {
            throw new BusinessException("清单项字段缺失：" + String.join("；", missing));
        }

        // ---- 2. 路径规范化 ----
        List<WikiAstBlockItemDTO> normalized = new ArrayList<>(blocks.size());
        for (WikiAstBlockItemDTO item : blocks) {
            normalized.add(copyOf(item));
        }

        // ---- 3. 排除路径（命中即整批拒绝，指出命中路径）----
        Set<String> hits = new LinkedHashSet<>();
        for (WikiAstBlockItemDTO item : normalized) {
            String excluded = findExcludedSegment(item.getRelPath());
            if (excluded != null) {
                hits.add(item.getRelPath() + "（命中 " + excluded + "）");
            }
        }
        if (!hits.isEmpty()) {
            throw new BusinessException("清单包含被排除的路径：" + String.join("；", hits));
        }

        // ---- 4. 块标识长度上限 ----
        for (WikiAstBlockItemDTO item : normalized) {
            blockKeyOf(repo, item);
        }

        return normalized;
    }

    /**
     * 计算单个清单项的块标识（使用规范化后的 relPath）。
     */
    public String blockKeyOf(String repoId, WikiAstBlockItemDTO item) {
        if (item == null) {
            throw new BusinessException("清单项不能为空");
        }
        return blockKey.of(repoId, item.getRelPath(), item.getSymbol(),
                item.getStartLine(), item.getEndLine());
    }

    /**
     * 返回路径中命中的排除路径段名；未命中返回 null。
     */
    public String findExcludedSegment(String relPath) {
        if (relPath == null || relPath.isEmpty()) {
            return null;
        }
        for (String segment : relPath.split("/")) {
            if (EXCLUDED_PATH_SEGMENTS.contains(segment)) {
                return segment;
            }
        }
        return null;
    }

    private WikiAstBlockItemDTO copyOf(WikiAstBlockItemDTO item) {
        WikiAstBlockItemDTO copy = new WikiAstBlockItemDTO();
        copy.setRelPath(normalizeRelPath(item.getRelPath()));
        copy.setLang(item.getLang());
        copy.setModule(item.getModule());
        // symbol 为空白字符串不算缺失，原样去首尾空白后保留（块标识改用 __file__ 占位）
        copy.setSymbol(item.getSymbol() == null ? null : item.getSymbol().trim());
        copy.setSymbolKind(item.getSymbolKind());
        copy.setClassSignature(item.getClassSignature());
        copy.setStructuralId(item.getStructuralId());
        copy.setStartLine(item.getStartLine());
        copy.setEndLine(item.getEndLine());
        copy.setContent(item.getContent());
        copy.setContentHash(item.getContentHash());
        return copy;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
