# Agent Platform 代码 RAG 系统 — Claude Code 执行手册

> 本目录是一套**给 Claude Code 用的任务书（提示词文档）**，不是运行时代码。
> 目标：为本地项目 `agent-platform` 构建一套「AST 感知分块 + 图谱增强 + 混合检索」的代码 RAG 系统。
> 运行时产物落在项目根的 `code-rag/` 目录（由 Claude Code 按 Step 文档逐阶段实现），**与现有 Java 工程零耦合**。

---

## 0. 如何使用本文档

按顺序执行，**每个 Step 必须通过其验证关卡（A1–A4）后才能进入下一个**：

```
Step1 → A1 关卡 → Step2 → A2 关卡 → Step3 → A3 关卡 → Step4 → A4 关卡
```

每个 Step 文档都采用统一的任务书结构：**上下文 / 前置条件 / 目标 / 红线 / 实现要点 / 验证命令 / 通过标准 / 交付物清单**，可直接整体投喂给 Claude Code。

| 顺序 | 文档 | 主题 | 关卡 |
|---|---|---|---|
| — | [`README.md`](./README.md)（本文档） | 总索引、项目画像、选型、红线 | — |
| 1 | [`step1-ast-chunking.md`](./step1-ast-chunking.md) | AST 感知分块（双管线） | A1 |
| 2 | [`step2-embedding.md`](./step2-embedding.md) | 嵌入模型分级策略 | A2 |
| 3 | [`step3-vector-store.md`](./step3-vector-store.md) | pgvector + 图谱存储 | A3 |
| 4 | [`step4-hybrid-retrieval.md`](./step4-hybrid-retrieval.md) | 混合检索 + 重排 | A4 |
| 附录 | [`appendix-project-profile.md`](./appendix-project-profile.md) | 实测项目画像与环境要求 | — |

调用方式示例（在 Claude Code 中）：

```bash
@docs/code-rag/README.md @docs/code-rag/step1-ast-chunking.md
请先阅读总索引与 Step1，确认前置条件是否满足，不满足就停下列清单；
满足则从 Step1 第一节开始实现，完成后执行验证命令并把结果贴给我。
```

---

## 1. 被索引对象：`agent-platform` 项目画像

路径：`/Users/mac/WorkBuddy/开发相关/agent-platform`

**技术栈（README 明示 + `server/pom.xml` 实测）**

| 层 | 选型 |
|---|---|
| 前端 `web/` | Vue 3.4 + Vite 5 + Vue Router 4 + Pinia 2 + Element Plus 2.7 + Vue Flow + ECharts 5 + markdown-it |
| 后端 `server/` | Spring Boot 3.2.5 + MyBatis-Plus 3.5.7 + Spring Security + JWT(JJWT 0.12) + Hutool，Java 17 |
| 数据库 | MySQL 5.7+ / MariaDB 10.6+（MariaDB 11.8 验证，**未使用 MySQL 8 专有语法**） |
| 大模型 | 任意 **OpenAI 兼容协议**（OpenAI / DeepSeek / 通义千问 / 智谱 / Ollama / 自建网关） |
| 坐标 | groupId `com.aip`，artifactId `agent-platform`，version 1.0.0 |

**文件体量实测（排除 `node_modules` / `target` / `.git`）**

| 语言/类型 | 数量 | 索引策略 |
|---|---|---|
| Java | 193 | tree-sitter 切块 + JavaParser 深度解析（主力） |
| JS | 56 | tree-sitter 切块 |
| Vue SFC | 31 | SFC 分段后按 script/template/style 分别处理 |
| CSS | 15 | 暂不索引（可降级为整文件块） |
| XML / SQL / HTML | 8 / 8 / 3 | 低优先级，Phase 2 再纳入 |
| **JSP** | **0** | **无，相关 query 模板可不实现** |
| TS / TSX / JSX | 0 | 无需支持 |

> ⚠️ 原始构想把（Java / JSP / JS）作为切块目标 —— 本仓库**不存在 JSP**，请替换为 **Java / Vue / JS**。

**后端包结构**（`server/src/main/java/com/aip/platform/`）
`llm`、`skill`、`config`、`security`、`agent`、`system`、`common`、`knowledge`、`work`、`workflow`

---

## 2. 目标与非目标

### 目标

- 对 `agent-platform` 全量代码建立语义 + 符号 + 结构三层可检索的知识库
- 支持「彻底理解业务流程」型提问（例：*支付回调在这里由谁处理 / 这个异常从哪条调用链抛出来*）
- 支持日常开发迭代中的低成本增量更新

### 非目标（明确不做）

- **不做**通用文档问答；现有文档知识库（`kb_base` / `kb_document` / `kb_chunk`）继续由既有 Java 模块负责
- **不做**代码补全 / 代码生成 IDE 插件
- **不做**跨仓库联邦检索（本期仅 `agent-platform` 单仓）

### 红线（Claude Code 违反即视为任务失败）

1. ❌ 不得修改、重构、删除 `server/src/main/java/com/aip/platform/knowledge/**` 下任何文件
2. ❌ 不得修改 `sql/knowledge.sql` 与 `kb_*` 表结构，不得向 MariaDB 写入任何 RAG 数据
3. ❌ 不得改动 `agent-platform` 任何业务代码，不得向 `server/pom.xml` 或 `web/package.json` 新增依赖
4. ❌ 不得把runtime产物写在 `docs/` 内（本目录只允许 MD 文档）；runtime 一律写在根 `code-rag/`
5. ❌ 密钥（`OPENAI_API_KEY` / `VOYAGE_API_KEY` / 数据库口令）禁止落盘或写进 `config.yaml` 明文，只允许走环境变量或 `.env`（`.gitignore` 已存在，需确认覆盖）

---

## 3. 总体架构

### 3.1 两条写入管线

| 管线 | 工具 | 频率 | 产出 | 去向 |
|---|---|---|---|---|
| **深度管线** | JavaParser + JavaSymbolSolver | 低频全量（首次 / 大版本） | 方法级调用链、类继承图、模块依赖图 | PostgreSQL 图谱表（`code_graph_node` / `code_graph_edge`） |
| **广度管线** | tree-sitter（Python）Query | 高频增量 | 代码块 + 元数据 + embedding | pgvector 表 `code_chunk` |

两条管线在 **「代码块 ID + 文件路径 + 行号」** 三元组上对齐：检索时向量库负责语义召回，图谱负责调用链 1–2 层扩展。

### 3.2 三层检索

```
查询
 ├─ 向量语义检索   ："哪个函数处理回调" —— 语义相近的块
 ├─ BM25 关键词检索 ："PaymentService 在哪被引用" —— 精确符号命中
 └─ 图谱扩展        ：命中块沿调用链上下各 1–2 层，补齐业务流程上下文
        ↓ RRF 融合
        ↓ （可选）cross-encoder 重排 10–20 → 5–8
        ↓ 上下文拼装 + token 预算裁剪 → LLM
```

### 3.3 架构图

```mermaid
flowchart LR
  subgraph W["写入管线"]
    A["Java 源码<br/>server/src/main/java"] --> JP["JavaParser<br/>+ SymbolSolver"]
    JP --> G["PostgreSQL 图谱表<br/>calls / extends / depends"]
    A --> TS["tree-sitter<br/>Java / Vue / JS"]
    B["Vue + JS 源码<br/>web/src"] --> TS
    TS --> EMB["Embedding Provider<br/>OpenAI 兼容默认 / Voyage Code 3 推荐"]
    EMB --> V["pgvector<br/>code_chunk"]
  end
  subgraph R["检索"]
    Q["查询"] --> VR["向量召回"]
    Q --> BM["BM25 符号召回"]
    VR --> F["RRF 融合"]
    BM --> F
    F --> GE["图谱扩展<br/>调用链 1-2 层"]
    GE --> CE["cross-encoder 重排<br/>10-20 → 5-8"]
    CE --> L["上下文拼装 + LLM"]
  end
  TS -. "块ID + 路径 + 行号对齐" .-> JP
  G --> GE
  V --> VR
```

---

## 4. 技术选型（默认值，均可在 `config.yaml` 切换）

| 维度 | 默认 | 可选/推荐升级 | 理由 |
|---|---|---|---|
| 深度解析 | JavaParser + JavaSymbolSolver | javalang（降级近似） | 强类型、高置信；需完整 classpath |
| 广度切块 | tree-sitter (Python) | — | 快、有 `changed_ranges` 增量能力 |
| **Embedding** | **OpenAI 兼容接口** | **推荐 Voyage Code 3 / Code 2** | 代码专用模型显著优于通用文本模型；分级策略便于无 key 时开跑 |
| 向量库 | **PostgreSQL + pgvector** | Chroma / Milvus | 实测 ~2.9k 块，pgvector 完全够用；即使后续增长到 8k–15k 也仍单机可扛；元数据过滤走 SQL 天然方便 |
| 图谱存储 | **PostgreSQL 邻接表 + CTE 递归** | Neo4j | 少一个组件；依赖图规模小（万级边）CTE 足够 |
| 关键词检索 | PostgreSQL `tsvector` GIN | Python `rank_bm25` | 与 SQL 元数据过滤同处一层，减少 round-trip |
| 融合 | RRF（k=60） | 加权求和 | 无量纲、无需归一化 |
| 重排 | 关闭（Phase 2 开） | cross-encoder | 先用 Top-K 质量数据决定是否值得加延迟 |

---

## 5. 排除目录（必须在扫描器中硬编码）

```
.git/  .idea/  node_modules/  web/dist/  web/node_modules/
target/  server/target/  dist/  build/
data/knowledge/  data/skills/   # 业务数据/脚本，不是源码
docs/code-rag/  code-rag/       # 避免索引自身
*.lock  package-lock.json  *.min.js  *.map
```

---

## 6. Runtime 目录规范（`code-rag/`，本次不产出，仅约定）

```
code-rag/
├── config.yaml              # 分级策略：embedding / vector store / 路径 / 排除规则
├── requirements.txt         # 或 pyproject.toml
├── Makefile                 # make index / make embed / make search / make test
├── src/code_rag/
│   ├── parsers/             # tree-sitter 切块 + JavaParser 结果读取
│   ├── embedders/           # OpenAI 兼容 Provider / Voyage Provider
│   ├── stores/              # pgvector 仓储 + 图谱仓储
│   ├── retrieval/           # 向量 / BM25 / 图谱 / RRF / rerank
│   ├── pipeline/            # index / embed / incremental 编排
│   ├── api/                 # CLI + HTTP（可选 FastAPI）
│   └── common/              # 块 ID、hashing、日志、配置模型
├── parser-java/             # JavaParser + SymbolSolver 侧车 Maven 模块（Step1）
├── tests/
└── data/                    # 中间产物（JSONL），不入库
```

---

## 7. 验证关卡总览

| 关卡 | 属于 | 通过标准摘要 |
|---|---|---|
| **A1** | Step 1 | 代码块产出完整率 ≥ 98%、块 ID 唯一且两管线可 join、Java 调用边 ≥ 500 条、增量重嵌入后结果与全量重建一致 |
| **A2** | Step 2 | 双 Provider 均可调用、失败重试与限流生效、换模型触发重建提示、向量维度与表列一致 |
| **A3** | Step 3 | pgvector 行数与 Step1 产出一致、HNSW 索引建立、图谱 CTE 递归查询可用、重复导入幂等（行数不变） |
| **A4** | Step 4 | 12 道 ground-truth 验收题 Recall@5 ≥ 10/12；图谱扩展命中率 ≥ 8/12；单查询 P95 < 1.5s |

> 每关的详细命令与通过标准见对应 Step 文档。**未通过的阶段必须修复后重跑，不得跳过。**

---

## 8. 与现有 Java 知识库模块的边界（重要）

`server/src/main/java/com/aip/platform/knowledge/` 已有一套**文档型** RAG 实现，可作为本方案的对照与灵感来源，但**只读参考、不得改动**：

| 现有实现 | 代码 RAG 的差异 |
|---|---|
| `EmbeddingClient`（单实现类，批处理上限 16，动态维度不补齐） | 需要 Provider 抽象 + 双实现 + 固定维度落库 |
| `VectorUtil.cosine` 内存版余弦 | pgvector 侧下推到 SQL，内存中只做重排 |
| `KnowledgeSearchServiceImpl.search`（关键词粗召回 → 向量重排，权重 0.45/0.55，阈值 0.15） | 三路召回 + RRF + 图谱扩展 |
| MySQL 无原生向量类型，向量以 JSON 字符串存 `kb_chunk` | PostgreSQL `vector` 列 + HNSW 索引 |

这些差异是本方案存在的理由，实现时不要试图「复用」Java 侧代码。

---

## 9. 环境要求

- Python 3.11+
- PostgreSQL 16 + pgvector 0.7+（本地可用 `docker compose`，Step 3 给出 compose 片段）
- Java 17 + Maven 3.9+（仅 Step 1 深度管线需要）
- Node 18+（仅当 Step 1 处理 Vue SFC 需要辅助解析时）

详见 [`appendix-project-profile.md`](./appendix-project-profile.md)。
