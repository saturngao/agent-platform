# knowledge

<!-- Part of agent-platform -->

## Scope

文档型知识库模块：建库时配置嵌入模型、分片策略、召回方式与相似度阈值，上传文档后解析、分片并构建向量，检索时采用关键词粗召回与向量重排的混合方式，为工作流知识注入节点与智能体提供参考上下文。本模块只处理文档型知识，与代码符号检索明确区分；代码 RAG 是独立系统，不在本模块内原地重构。

## Key Source Files

- `server/src/main/java/com/aip/platform/knowledge/controller/KnowledgeBaseController.java`、`server/src/main/java/com/aip/platform/knowledge/controller/KnowledgeDocumentController.java`、`server/src/main/java/com/aip/platform/knowledge/controller/KnowledgeSearchController.java`。
- `server/src/main/java/com/aip/platform/knowledge/service/`、`server/src/main/java/com/aip/platform/knowledge/service/impl/`：`KnowledgeDocumentServiceImpl.java`（343 行）、`KnowledgeSearchServiceImpl.java`（279 行）。
- `server/src/main/java/com/aip/platform/knowledge/entity/`、`server/src/main/java/com/aip/platform/knowledge/mapper/`：`KnowledgeBase`、`KnowledgeDocument`、`KnowledgeChunk`。
- `server/src/main/java/com/aip/platform/knowledge/parser/`： `DocumentParserFactory.java`、`PdfParser.java`、`OfficeParser.java`、`CsvParser.java`、`PlainTextParser.java`、`TextSplitter.java`。
- `server/src/main/java/com/aip/platform/knowledge/search/EmbeddingClient.java`、`server/src/main/java/com/aip/platform/knowledge/search/KeywordTokenizer.java`、`server/src/main/java/com/aip/platform/knowledge/search/VectorUtil.java`。
- `server/src/main/java/com/aip/platform/knowledge/file/KnowledgeFileStore.java`。
- `web/src/api/knowledge.js`。
- `web/src/views/knowledge/base/index.vue`。

## Related Context

- `process/context/database/all-database.md`：知识库、文档与分片表结构。
- `process/context/uxui/all-uxui.md`：建库、上传与检索界面约定。
- `process/context/tests/all-tests.md`：解析、分片与混合检索测试。
- `process/features/llm-config/_GUIDE.md`：Embedding 调用依赖模型配置。
- `process/features/wiki-docs/_GUIDE.md`：文档知识库与代码/项目文档中心的边界声明。

## Current Status

Status: stable

理由：规格已冻结内存相似度、JSON 向量、固定上限、无 AST 图谱为当前基线；`docs/code-rag/README.md` 规定代码 RAG 为独立系统，后续扩展走独立 code-rag，不原地重构本模块。

## Folder Contents

```
process/features/knowledge/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
