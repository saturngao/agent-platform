# Step 3 — 向量库与图谱存储（PostgreSQL + pgvector）

> 任务书｜适用工具：Claude Code｜前置：**A1、A2 关卡均已通过**
> 目标：把 Step 1 的块/图数据与 Step 2 的向量落到一个可过滤、可扩展、可幂等重建的存储层。

---

## 0. 上下文（Context）

- 数据量估算：**实测 ~2.9k 代码块**（初版文档预估 8k–15k，实测偏低；千万行代码才会到百万级块）
- 现有环境的痛点（**只读参考，不得改动**）：`sql/knowledge.sql` 注释明确写道「MySQL 无原生向量类型，检索时先关键词粗召回再在内存中做余弦重排」，向量只能以 JSON 字符串存在 `kb_chunk.embedding`
- 本 Step 的目标存储是完全独立的 PostgreSQL 实例，**与 MariaDB 上的 `ai_platform` 库零耦合**

### 选型结论

| 组件 | 默认 | 理由 |
|---|---|---|
| 向量库 | **pgvector（PostgreSQL 16 插件）** | 本规模完全撑得住；元数据过滤走 SQL 天然方便；与业务库同类型运维心智 |
| 图谱存储 | **PostgreSQL 邻接表 + CTE 递归** | 少一个组件；依赖图规模（万级边）CTE 足够；Neo4j 见 §6 可选分支 |
| 备选 | Chroma / Milvus | 仅当团队更熟悉专用向量库时启用，接口必须保持在 `stores/` 抽象之下 |

---

## 1. 前置条件（Preconditions）

- [ ] Step 1 / Step 2 产物齐备：`data/chunks.jsonl`、`data/embeddings.jsonl`、`data/graph_nodes.jsonl`、`data/graph_edges.jsonl`、`data/embed_meta.json`
- [ ] PostgreSQL 16 可用，且安装了 pgvector 0.7+
- [ ] 已确定 embedding **维度**并锁定（Step 2 probe 结果），**换模型必须整库重建**
- [ ] 仅允许新建库 `code_rag`，禁止触碰任何既有库

启动本地实例（建议 docker compose，写进 `code-rag/docker-compose.yml`）：

```yaml
services:
  pg:
    image: pgvector/pgvector:pg16
    container_name: code-rag-pg
    environment:
      POSTGRES_DB: code_rag
      POSTGRES_USER: code_rag
      POSTGRES_PASSWORD: ${PG_PASSWORD:?请在 .env 中设置}
    ports: ["55432:5432"]
    volumes: [pgdata:/var/lib/postgresql/data]
volumes: { pgdata: {} }
```

```bash
docker compose up -d
psql "postgresql://code_rag:${PG_PASSWORD}@localhost:55432/code_rag" -c "CREATE EXTENSION IF NOT EXISTS vector;"
psql "postgresql://code_rag:${PG_PASSWORD}@localhost:55432/code_rag" -c "SELECT extversion FROM pg_extension WHERE extname='vector';"
```

---

## 2. 目标（Objectives）

1. 建立 `code_chunk` 向量表 + HNSW 索引，支持元数据 SQL 过滤
2. 建立图谱邻接表 `code_graph_node` / `code_graph_edge`，支持 1–2 层递归扩展
3. 建立 BM25 / 关键词检索所需的 `tsvector` GIN 索引
4. 实现**幂等导入**：同一份数据重复导入结果完全一致；提供全量重建命令

---

## 3. 红线（Constraints）

- ❌ 只连接 `code_rag` 库；任何指向 `ai_platform`（MariaDB/MySQL）的写操作都是失败
- ❌ 不修改 `sql/knowledge.sql`、不修改任何 Java 侧代码与 Mapper
- ❌ 向量维度一旦确定，换 embedding 模型**必须**整库或整表重建，禁止混存
- ❌ 不得在生产端口 `5432` 冲突时强行改端口以外的方式绕过（用 `55432`）
- ⚠️ 删除/重命名为**墓碑**（`is_deleted=true`），不做物理删除，保证历史追溯

---

## 4. 实现要点（Implementation Guide）

### 4.1 目录与文件

```
code-rag/
├── docker-compose.yml
├── migrations/
│   ├── 001_enable_vector.sql
│   ├── 002_code_chunk.sql
│   ├── 003_graph.sql
│   └── 004_keyword_index.sql
├── src/code_rag/stores/
│   ├── db.py              # psycopg 连接池 + 事务上下文
│   ├── chunk_store.py     # ★ upsert / delete-tombstone / filter 查询
│   ├── graph_store.py     # ★ 邻接表读写 + CTE 递归扩展
│   ├── keyword_store.py   # tsvector 检索
│   └── migrations.py      # 版本化迁移执行器
├── pipeline/load_db.py    # jsonl → PostgreSQL 幂等导入
├── Makefile               # db-up / db-reset / db-load / db-stat
└── tests/test_stores.py
```

### 4.2 向量表 DDL 骨架（`002_code_chunk.sql`）

```sql
CREATE TABLE IF NOT EXISTS code_chunk (
  block_id        TEXT PRIMARY KEY,
  repo_id         TEXT        NOT NULL,
  rel_path        TEXT        NOT NULL,
  lang            TEXT        NOT NULL,          -- java | javascript | vue | sql | xml ...
  module          TEXT        NOT NULL,          -- server | web | sql | root
  symbol          TEXT,
  symbol_kind     TEXT,                          -- class | method | function | component | block ...
  class_signature TEXT,
  structural_id   TEXT,                          -- 来自 JavaParser 的稳定签名，重命名追踪键
  start_line      INT         NOT NULL,
  end_line        INT         NOT NULL,
  content         TEXT        NOT NULL,
  content_hash    TEXT        NOT NULL,
  commit_id       TEXT,
  is_deleted      BOOLEAN     NOT NULL DEFAULT FALSE,
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  embedding       vector(1536)                   -- ★ 维度由 Step2 的 dim 决定；voyage-code-3 通常为 1024
);

CREATE INDEX IF NOT EXISTS idx_chunk_lang_module ON code_chunk (lang, module);
CREATE INDEX IF NOT EXISTS idx_chunk_path        ON code_chunk (rel_path);
CREATE INDEX IF NOT EXISTS idx_chunk_symbol      ON code_chunk (symbol);
CREATE INDEX IF NOT EXISTS idx_chunk_commit      ON code_chunk (commit_id);

-- HNSW：召回质量优先、无需预训练簇，适合本规模（万级）
CREATE INDEX IF NOT EXISTS idx_chunk_embedding
  ON code_chunk USING hnsw (embedding vector_cosine_ops)
  WITH (m = 16, ef_construction = 64);
```

**索引选型依据**（写进文档的理由，实现时不要随意改）：

| 索引 | 适用 | 本仓选择 |
|---|---|---|
| HNSW | 召回优先、无需预训练簇、建索引稍慢内存略高 | ✅ 默认 |
| IVFFlat | 需先聚类训练、数据量更大时省内存 | 数据量 > 50 万块再考虑 |

查询期参数：`SET hnsw.ef_search = 100;`（会话级，Step 4 在查询入口统一设置）。

### 4.3 图谱邻接表（`003_graph.sql`）

```sql
CREATE TABLE IF NOT EXISTS code_graph_node (
  node_id     TEXT PRIMARY KEY,      -- 与 graph_nodes.jsonl 对齐（优先使用同格式 block_id）
  kind        TEXT NOT NULL,         -- package | class | interface | enum | method | field
  symbol      TEXT NOT NULL,
  rel_path    TEXT NOT NULL,
  start_line  INT, end_line INT,
  module      TEXT,
  confidence  TEXT NOT NULL DEFAULT 'high'   -- high(JavaParser) | approx(降级)
);

CREATE TABLE IF NOT EXISTS code_graph_edge (
  src_id      TEXT NOT NULL,
  dst_id      TEXT NOT NULL,
  edge_type   TEXT NOT NULL,         -- CALL | EXTENDS | IMPLEMENTS | DEPENDS_ON | DECLARES | ANNOTATED_BY
  src_line    INT,                   -- 调用发生的行（与 code_chunk 对齐用）
  confidence  TEXT NOT NULL DEFAULT 'high',
  PRIMARY KEY (src_id, dst_id, edge_type, COALESCE(src_line, -1))
);
CREATE INDEX IF NOT EXISTS idx_edge_src ON code_graph_edge (src_id, edge_type);
CREATE INDEX IF NOT EXISTS idx_edge_dst ON code_graph_edge (dst_id, edge_type);
```

1–2 层调用链扩展（写入 `graph_store.py::expand_neighbors`，用 CTE）：

```sql
WITH RECURSIVE reachable(root_id, node_id, depth, path) AS (
  SELECT :root_id, :root_id, 0, ARRAY[:root_id]
  UNION ALL
  SELECT r.root_id, e.dst_id, r.depth + 1, r.path || e.dst_id
  FROM code_graph_edge e
  JOIN reachable r ON e.src_id = r.node_id AND e.edge_type IN ('CALL','EXTENDS','IMPLEMENTS')
  WHERE r.depth < :max_depth AND NOT (e.dst_id = ANY(r.path))   -- 防环
)
SELECT DISTINCT node_id, depth FROM reachable WHERE depth > 0 ORDER BY depth;
```

> **必须实现防环**：Java 侧存在递归工具方法（如 `WorkflowEngine` 的循环也可能经 SymbolSolver 解析为自环），没有 `path` 保护会死循环。

### 4.4 关键词/符号检索（`004_keyword_index.sql`）

两种方案，**建议二选一并说明理由**：

| 方案 | 实现 | 优点 |
|---|---|---|
| **A（默认）** | PostgreSQL `to_tsvector('simple', content)` + GIN | 与元数据 SQL 过滤同层，省一次网络往返 |
| B | `ilike` / `~*` 正则（符号精确匹配） | 对 `LlmClient.chat` 这类点分符号最稳，无需分词器 |

推荐组合：**A 用于自然语言关键词召回，B 用于精确符号召回**，Step 4 的 BM25 通道取两者并集。

```sql
ALTER TABLE code_chunk ADD COLUMN IF NOT EXISTS content_tsv tsvector
  GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED;
CREATE INDEX IF NOT EXISTS idx_chunk_tsv ON code_chunk USING gin (content_tsv);
CREATE INDEX IF NOT EXISTS idx_chunk_symbol_trgm ON code_chunk USING gin (symbol gin_trgm_ops);  -- 需 pg_trgm
```

### 4.5 幂等导入（`pipeline/load_db.py`）

导入策略要求：
- `code_chunk` / `code_graph_*` 一律走 **`INSERT ... ON CONFLICT DO UPDATE`**（primary key 冲突时更新内容与向量，重置 `is_deleted=false`）
- 导入完对 Step 1 标记为删除的块执行**墓碑更新**：`UPDATE ... SET is_deleted=true WHERE block_id = ANY(...)`
- 记录 `repo_meta` 表：`repo_id / commit_id / embedding_provider / embedding_model / dim / loaded_at`，**provider+model 变化时拒绝导入**（保护方案：见 §5 第 7 条）
- 分批 `execute_values`，批大小 500，单批失败则整批重试，不允许半批成功
- 提供 `make db-reset`（drop + recreate）作为兜底

---

## 5. 验证命令（A3 关卡）

```bash
cd code-rag
export PG_DSN="postgresql://code_rag:${PG_PASSWORD}@localhost:55432/code_rag"

# 1) 迁移执行 + 扩展版本
make db-up
psql "$PG_DSN" -c "SELECT extname, extversion FROM pg_extension WHERE extname IN ('vector','pg_trgm');"

# 2) 数据导入
make db-load

# 3) 行数与 Step1 产出对齐
psql "$PG_DSN" -c "SELECT lang, count(*) AS chunks FROM code_chunk GROUP BY lang ORDER BY 2 DESC;"
psql "$PG_DSN" -c "SELECT count(*) FROM code_chunk;"          # 应等于 data/chunks.jsonl 行数
psql "$PG_DSN" -c "SELECT edge_type, count(*) FROM code_graph_edge GROUP BY 1 ORDER BY 2 DESC;"

# 4) 幂等性：再导一次，行数不得变化
make db-load
psql "$PG_DSN" -c "SELECT count(*) FROM code_chunk;"

# 5) HNSW 索引存在且被使用
psql "$PG_DSN" -c "SELECT indexname, indexdef FROM pg_indexes WHERE tablename='code_chunk';"
psql "$PG_DSN" -c "SET hnsw.ef_search=100; EXPLAIN (ANALYZE) SELECT block_id FROM code_chunk ORDER BY embedding <=> (SELECT embedding FROM code_chunk LIMIT 1) LIMIT 5;"

# 6) 元数据过滤可用性
psql "$PG_DSN" -c "SELECT count(*) FROM code_chunk WHERE lang='java' AND module='server' AND symbol_kind='method';"

# 7) 维度/模型保护：故意写入不同维度应报错
python3 -m pytest tests/test_stores.py -q -k "dim_mismatch or model_guard or idempotent or tombstone"

# 8) 图谱 1-2 层扩展可用性（以真实符号为例）
psql "$PG_DSN" -c "
SELECT n.symbol, min(r.depth) AS depth
FROM code_graph_node n
JOIN LATERAL (
  WITH RECURSIVE rec AS (
    SELECT 'com.aip.platform.llm.client.LlmClient#chat'::text AS node_id, 0 AS depth, ARRAY['com.aip.platform.llm.client.LlmClient#chat']::text[] AS path
    UNION ALL
    SELECT e.dst_id, rec.depth+1, rec.path || e.dst_id
    FROM code_graph_edge e JOIN rec ON e.src_id=rec.node_id
    WHERE rec.depth < 2 AND e.edge_type IN ('CALL','EXTENDS','IMPLEMENTS')
      AND NOT (e.dst_id = ANY(rec.path))
  ) SELECT node_id, depth FROM rec
) r ON r.node_id = n.node_id
WHERE r.depth > 0 GROUP BY n.symbol ORDER BY 2 LIMIT 20;
"
```

### 通过标准（全部满足才进入 Step 4）

| # | 标准 | 阈值 |
|---|---|---|
| 1 | `vector` / `pg_trgm` 扩展就绪 | `extversion` 非空 |
| 2 | `code_chunk` 行数 == `chunks.jsonl` 行数 | 误差 0 |
| 3 | 向量非空率 | 100%（除被标记 skipped 的注释型块） |
| 4 | 图谱边：`CALL` ≥ 500，`EXTENDS`+`IMPLEMENTS` ≥ 100 | 与 A1 一致 |
| 5 | 幂等导入 | 二次导入行数不变、`updated_at` 变化 |
| 6 | HNSW 生效 | `EXPLAIN ANALYZE` 出现 `Index Scan using idx_chunk_embedding` |
| 7 | 模型守卫 | 换 provider/model 导入被拒绝并给出可读错误 |
| 8 | 墓碑机制 | Step 1 标记删除的块 `is_deleted=true` 但仍在表中 |
| 9 | 图谱扩展 SQL | 真实符号（如 `LlmClient#chat`）能返回 ≥ 1 条 1–2 层邻居，且**无死循环** |
| 10 | 零耦合 | `git -C <repo> status` 除 `docs/code-rag`、`code-rag/` 外无变更 |

---

## 6. 可选分支：Chroma / Milvus / Neo4j

若团队更熟悉专用库，可在不改变上层接口的前提下替换：

- 向量库：实现 `stores/vector_backend.py` 的同一接口（Chroma 用 `PersistentClient` + metadata filter；Milvus 用 `IVF_FLAT` + 表达式过滤）
- 图数据库：Neo4j 版本仅需替换 `graph_store.py::expand_neighbors` 为 Cypher 的
  `MATCH (a)-[:CALL|EXTENDS|IMPLEMENTS*1..2]->(b) RETURN DISTINCT b.symbol, ...`（Neo4j 原生防环更好用）
- 替代时必须在 A3 报告中标注被替换的组件与理由

---

## 7. 交付物清单

- [ ] `docker-compose.yml`（pgvector/pg16，端口 55432）
- [ ] `migrations/00*.sql`（4 个迁移脚本）
- [ ] `src/code_rag/stores/{db,chunk_store,graph_store,keyword_store,migrations}.py`
- [ ] `pipeline/load_db.py` + `make db-up/db-reset/db-load/db-stat`
- [ ] `tests/test_stores.py`（≥ 10 个用例，含幂等、墓碑、维度守卫、CTE 扩展）
- [ ] **`repo_meta` 表记录**（provider / model / dim / commit_id / loaded_at）
- [ ] **A3 验证报告**（含行数、索引、EXPLAIN 结果）

完成后：**把 A3 报告贴给用户，等待确认再进入 `step4-hybrid-retrieval.md`。**
