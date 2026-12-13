package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;

/**
 * AST 代码块标识生成纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper。标识格式：
 * {@code <repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>}，与
 * {@code docs/code-rag/step1-ast-chunking.md} 的统一块 ID 契约保持一致，
 * 便于后续解析器产出直接对接。</p>
 *
 * <p>{@code symbol} 为空（null 或空白）时使用 {@link #FILE_SYMBOL_PLACEHOLDER} 占位；
 * 生成的标识长度不得超过 {@link #MAX_LENGTH}（受 {@code uk_block_key} 唯一索引列长限制）。</p>
 */
public class AstBlockKey {

    /** symbol 为空时的占位符 */
    public static final String FILE_SYMBOL_PLACEHOLDER = "__file__";

    /** 块标识最大长度（wiki_ast_block.block_key 为 VARCHAR(700)） */
    public static final int MAX_LENGTH = 700;

    /**
     * 归一化 symbol：null 或空白统一返回 {@link #FILE_SYMBOL_PLACEHOLDER}，否则返回去首尾空白后的值。
     */
    public String symbolOrPlaceholder(String symbol) {
        String trimmed = symbol == null ? "" : symbol.trim();
        return trimmed.isEmpty() ? FILE_SYMBOL_PLACEHOLDER : trimmed;
    }

    /**
     * 生成块标识。
     *
     * @param repoId    仓库标识，必填
     * @param relPath   仓库内 POSIX 相对路径，必填（调用方应先规范化）
     * @param symbol    符号名，可为 null / 空白（使用占位符）
     * @param startLine 起始行号，必填
     * @param endLine   结束行号，必填
     * @return 块标识
     */
    public String of(String repoId, String relPath, String symbol, Integer startLine, Integer endLine) {
        String repo = requireText(repoId, "仓库标识不能为空");
        String path = requireText(relPath, "相对路径不能为空");
        if (startLine == null || endLine == null) {
            throw new BusinessException("起止行号不能为空");
        }

        String key = repo + ":" + path + "#" + symbolOrPlaceholder(symbol)
                + "@" + startLine + "-" + endLine;
        assertLength(key);
        return key;
    }

    /**
     * 校验块标识长度不超过 {@link #MAX_LENGTH}。
     */
    public void assertLength(String blockKey) {
        if (blockKey == null || blockKey.isEmpty()) {
            throw new BusinessException("块标识不能为空");
        }
        if (blockKey.length() > MAX_LENGTH) {
            throw new BusinessException("块标识超过 " + MAX_LENGTH + " 字符上限（当前 " + blockKey.length() + " 字符）");
        }
    }

    private String requireText(String value, String message) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException(message);
        }
        return trimmed;
    }
}
