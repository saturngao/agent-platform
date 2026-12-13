# Step 4 — 混合检索 + 重排

> 任务书｜适用工具：Claude Code｜前置：**A1 / A2 / A3 关卡均已通过**
> 目标：实现「向量语义 + BM25 符号 + 图谱调用链扩展」三路召回，融合后可选精排，并对 12 道真实代码验收题达标。

---

## 0. 上下文（Context）

Step 1–3 已建立：`code_chunk`（含 `embedding` + 元数据 + `content_tsv`）、`code_graph_node`、`code_graph_edge`。

现在要回答两类问题：

| 问题类型 | 例子 | 依赖通道 |
|---|---|---|
| 语义型 | 「哪个函数负责处理工作流重跑/重试」 | 向量召回 |
| 符号型 | 「`SimpleConditionEvaluator` 在哪被调用」 | BM25 / 精确符号 |
| 流程型 | 「一次 SSE 对话从 Controller 到最终向量打分的完整链路」 | **图谱扩展**（这是普通文本 RAG 没有的能力，对「理解完整业务流程」至关重要） |

> 对照物（**只读参考**）：现有 Java 侧 `KnowledgeSearchServiceImpl.search`（第 55 行）只做「关键词粗召回 → 内存版向量重排」（权重 0.45/0.55，阈值 0.15）。本 Step 要在此基础上加第三路并下推到 SQL。

---

## 1. 前置条件（Preconditions）

- [ ] A1/A2/A3 全部通过，数据库已导入（`code_chunk` 行数 == `chunks.jsonl`）
- [ ] `hnsw.ef_search` 可在会话里设置；`pgvector` 距离算子可用（`<=>` 余弦）
- [ ] 查询侧的 embedding 与文档侧使用**同一 provider/model**，且 Voyage 的 `input_type=query` 已正确设置
- [ ] Step 2 的 `text_build.py` 可复用（查询文本拼装必须与之一致）

---

## 2. 目标（Objectives）

1. 三路召回：向量语义 / BM25+符号 / 图谱扩展
2. RRF 融合 + 可选 cross-encoder 重排（10–20 → 5–8）
3. 上下文拼装 + token 预算裁剪
4. 提供 `search` CLI 与（可选）HTTP 接口
5. 通过 12 道基于本仓库真实代码的 ground-truth 验收题

---

## 3. 红线（Constraints）

- ❌ 不得修改任何 Java 侧检索代码；本 Step 完全在 Python 侧
- ❌ 不得把「图谱扩展」做成无界遍历：深度上限 2，结果条数必须有上限
- ❌ 检索结果不得杜撰：每个返回块必须带 `rel_path` + 行号 + `content`，可回源核对
- ❌ 验收不通过时不得放宽阈值蒙混，必须分析召回失败原因并调整（分块粒度 / 前缀策略 / 融合权重）

---

## 4. 实现要点（Implementation Guide）

### 4.1 目录与文件

```
code-rag/
├── src/code_rag/retrieval/
│   ├── query.py            # 查询预处理：识别自然语言 vs 符号/点分标识符
│   ├── vector_retriever.py # pgvector 余弦召回（可带元数据 SQL 过滤）
│   ├── keyword_retriever.py# tsvector + 符号精确/正则召回，BM25 打分
│   ├── graph_expander.py   # ★ CTE 递归：上下游 1-2 层扩展
│   ├── fusion.py           # RRF / 加权融合
│   ├── reranker.py         # 可选 cross-encoder（默认关闭）
│   ├── context.py          # 上下文拼装 + token 预算裁剪
│   └── service.py          # 编排：QueryAnalyzer -> 三路 -> 融合 -> 重排 -> 拼装
├── api/
│   ├── cli.py              # python -m code_rag.cli search "..." --k 8 --explain
│   └── server.py           # 可选 FastAPI: POST /search
├── eval/
│   ├── ground_truth.jsonl  # ★ 12 道验收题（见 §6）
│   └── evaluate.py         # Recall@5 / MRR / 图谱扩展命中率
└── tests/test_retrieval.py
```

### 4.2 查询理解（`query.py`）

先做**轻量分类**，决定三路权重：

| 特征 | 判定 | 处理 |
|---|---|---|
| 含点分标识符（`LlmClient.chat`、`persistence`） | 符号型 | 提升 BM25 权重，提取符号走 `symbol` 精确匹配 |
| 含「在哪/谁调用/被谁引用」 | 引用查询 | **必须**触发图谱 `dst → src` 反向扩展 |
| 含「流程/链路/怎么走到/上下游」 | 流程型 | 图谱 2 层扩展 + 结果按深度排序 |
| 其它自然语言 | 语义型 | 向量为主 |

### 4.3 三路召回

**① 向量语义检索**（`vector_retriever.py`）

```sql
SET hnsw.ef_search = 100;
SELECT block_id, rel_path, symbol, start_line, end_line, content, class_signature,
       1 - (embedding <=> :qvec) AS score
FROM code_chunk
WHERE is_deleted = FALSE
  AND (:lang   IS NULL OR lang   = :lang)      -- 元数据 SQL 过滤，这是选 pgvector 的核心收益
  AND (:module IS NULL OR module = :module)
ORDER BY embedding <=> :qvec
LIMIT :k;
```

**② BM25 + 精确符号检索**（`keyword_retriever.py`）

两路并集：
- `content_tsv @@ plainto_tsquery('simple', :q)` + `ts_rank_cd` 打分
- 符号精确/模糊：`symbol ILIKE '%X%'`、`rel_path ILIKE '%X%'`、驼峰拆分（`SimpleConditionEvaluator` → `simple | condition | evaluator`）
- 取 Top-N（建议 20），再用 BM25 公式重打分（可用 Python `rank_bm25` 或直接在 SQL 里用 `ts_rank_cd`）

**③ 图谱扩展**（`graph_expander.py`）

输入：①②融合后的 Top-M（M 建议 6–8 个种子块）
流程：块 → 其所属 `symbol`/`structural_id` → 在 `code_graph_node` 定位 → CTE 递归（深度 1–2，双向：`CALLS` 向下、`CALLED_BY` 向上）

```sql
-- 已在 step3 §4.3 给出骨架；此处强调三个必须项：
--   1) edge_type 白名单：CALL / EXTENDS / IMPLEMENTS（避免 DECLARES 把整个类所有成员拉进来）
--   2) NOT (dst_id = ANY(path)) 防环
--   3) 结果上限（建议 <= 12 个补充块），超出按 depth asc, symbol asc 截断
```

输出：带 `hop` 距离的补充块，标记 `[图谱补充·调用链 hop=1]` 供上下文拼装区分。

### 4.4 融合：RRF（默认）

```python
# fusion.py —— Reciprocal Rank Fusion，k=60
def rrf(rank_lists: dict[str, list[str]], k: int = 60) -> list[tuple[str, float]]:
    scores: dict[str, float] = {}
    for source, ids in rank_lists.items():
        for rank, bid in enumerate(ids, start=1):
            scores[bid] = scores.get(bid, 0.0) + 1.0 / (k + rank)
    return sorted(scores.items(), key=lambda x: -x[1])
```

选择 RRF 而非加权求和的理由：三路分数量纲不同（余弦相似度 / BM25 / hop 距离），RRF 只需名次，无需归一化，鲁棒性最好。

### 4.5 可选 cross-encoder 重排（`reranker.py`）

- 默认 **关闭**，通过 `config.yaml` 的 `retrieval.rerank.enabled` 开启
- 流程：候选 10–20 个 → cross-encoder 打分 → 精排到 5–8 个
- 建议先跑一遍 A4 评测拿到「未重排」基线，再决定是否值得这份延迟
- 若不便引入 torch 依赖，可用 Voyage `rerank-2` 等 API 侧重排替代

### 4.6 上下文拼装与 token 预算（`context.py`）

```
## 代码块 1  [直接命中 score=0.83]
路径: server/src/main/java/com/aip/platform/llm/client/LlmClient.java   行: 93-136
符号: LlmClient.chat
```java
<code>
```
## 代码块 2  [图谱补充·调用链 hop=1]
...
```

- 预算：默认 6k token 上限，超出时按「优先保留直接命中 → hop 小 → score 高」裁剪
- 同一文件相邻块应合并展示（减少重复头信息）
- 尾部必须附 METADATA 索引：`Block_ID -> 路径:行号`，便于 LLM 精确引用

### 4.7 接口

```bash
# CLI
python -m code_rag.cli search "工作流实例重跑是在哪里触发的" --k 8 --explain
python -m code_rag.cli search "SimpleConditionEvaluator 在哪被调用" --k 5 --expand-graph 2

# HTTP（可选，FastAPI）
curl -s localhost:8123/search -H 'content-type: application/json' \
  -d '{"q":"JWT token 在哪里解析","k":8,"lang":"java"}' | jq '.hits[].rel_path'
```

`data:*` 都不对外暴露；仅只读查询。

---

## 5. 配置项

```yaml
retrieval:
  top_k_final: 8
  candidates:
    vector: 20
    keyword: 20
    graph_seeds: 8          # 由融合结果取前 N 个作为图谱种子
    graph_max_results: 12
    graph_max_depth: 2
  fusion: { method: rrf, rrf_k: 60 }
  rerank:
    enabled: false
    model: cross-encoder/ms-marco-MiniLM-L-6-v2   # 或 voyage-rerank-2
    input_candidates: 20
    output_top: 8
  context: { max_tokens: 6000, merge_adjacent: true }
  vector_search_params: { hnsw_ef_search: 100 }
```

---

## 6. A4 关卡 — 12 道 ground-truth 验收题

> 题目均来自本仓库**已核实的真实代码**（路径相对仓库根 `/Users/mac/WorkBuddy/开发相关/agent-platform/`）。
> 全部答案锚点以 `rel_path + 行号区间` 为准，评测时核对 **Recall@5**：预期锚点块是否出现在 Top-5。
> ⚠️ 若实现时发现某道题的锚点与代码不符，**以代码为准并在报告中说明理由**，不要反向改答案去迁就实现。

### 语义型（4 题）

| # | 查询 | 期望 Top-5 命中的锚点 |
|---|---|---|
| Q1 | 「工作流运行时：`WorkflowEngine` 里真正执行节点的主循环在哪里？」 | `server/src/main/java/com/aip/platform/workflow/engine/WorkflowEngine.java` 行 108-226（入口 `run` 85、`runAsync` 99，主循环 159-226） |
| Q2 | 「工作流执行是如何做环路保护 / 防止死循环的？」 | `WorkflowEngine.java` 行 152（环路保护常量，节点数\*3+20）、172（重复执行判定） |
| Q3 | 「工作流节点有哪 8 种类型，定义在哪？」 | `server/src/main/java/com/aip/platform/workflow/engine/NodeType.java` 行 11-32（START/LLM/CODE/CONDITION/HTTP/AGENT/KNOWLEDGE/END），解析 `of` 行 57 |
| Q4 | 「大模型流式输出 SSE 是怎么逐行解析 `data:` 的？」 | `server/src/main/java/com/aip/platform/llm/client/LlmClient.java` 行 138-185（`stream` 138/143，`data:` 解析 168-185，`extractDelta` 348） |

### 符号型（4 题）

| # | 查询 | 期望 Top-5 命中的锚点 |
|---|---|---|
| Q5 | 「`SimpleConditionEvaluator` 的 `matches` 方法在哪被调用？」 | `server/src/main/java/com/aip/platform/workflow/engine/executor/ConditionExecutor.java` 行 52 → `SimpleConditionEvaluator.java` 行 45 |
| Q6 | 「JWT 的 Bearer token 是从请求头哪里取出的？」 | `server/src/main/java/com/aip/platform/security/JwtAuthenticationFilter.java` 行 32-37（`doFilterInternal` 32） |
| Q7 | 「token 的签名验证 / 解析具体在哪个方法？」 | `server/src/main/java/com/aip/platform/security/JwtTokenProvider.java` 行 64（`parseToken`，密钥 `key()` 38） |
| Q8 | 「放行不需要登录的接口名单定义在哪？」 | `server/src/main/java/com/aip/platform/config/SecurityConfig.java` 行 41-48（`PERMIT_URLS`） |

### 流程/调用链型（4 题 —— 必须靠图谱扩展才能高质量回答）

| # | 查询 | 期望链路（至少覆盖 3 个 hop 中的 2 个以上） |
|---|---|---|
| Q9 | 「一次智能体 SSE 对话请求，从 Controller 到知识库向量打分的完整链路是什么？」 | `agent/controller/AgentController.java` 155-160 → `agent/service/impl/AgentServiceImpl.java` 273（`chatStream`）/449（`buildKnowledgeContext`）→ `knowledge/service/impl/KnowledgeSearchServiceImpl.java` 142 → 123 → 55 → 227（`rerankByVector`）→ `knowledge/search/EmbeddingClient.java` 70 → 86 → `VectorUtil.java` 18 |
| Q10 | 「工作流实例重跑（retry）最终会调到哪个 LLM 调用方法？」 | `workflow/service/impl/WfInstanceServiceImpl.java` 103-121（`retry`）→ `workflow/engine/WorkflowEngine.java` 108/191 → `executor/LlmExecutor.java` 44 → `llm/client/LlmClient.java` 93/110 → `recordLog` 364 |
| Q11 | 「缺少 apiKey 时大模型调用在哪一步报错？」 | `llm/client/LlmClient.java` 295-309（`buildRequest`，缺 apiKey 抛错 298-301；`Authorization: Bearer` 307-309），endpoint 自动补全在 239 |
| Q12 | 「知识库检索的关键词权重和向量权重分别是多少，在哪融合？」 | `knowledge/service/impl/KnowledgeSearchServiceImpl.java` 48/52（0.45 / 0.55）、90-96（加权融合）、99-105（阈值 0.15 截断） |

### 评测实现

```jsonc
// eval/ground_truth.jsonl 每行
{"qid":"Q1","type":"semantic","query":"工作流运行时 WorkflowEngine 里真正执行节点的主循环在哪里",
 "anchors":["server/src/main/java/com/aip/platform/workflow/engine/WorkflowEngine.java#run@108-226"],
 "keywords":["WorkflowEngine","主循环","执行"]}
```

```bash
cd code-rag
python3 -m code_rag.eval.evaluate --k 5 --with-graph      # 开启图谱扩展
python3 -m code_rag.eval.evaluate --k 5 --no-graph        # 对照：关闭图谱扩展
python3 -m code_rag.eval.evaluate --k 5 --rerank          # 对照：开启重排
```

### 通过标准（A4，全部满足才算项目完成）

| # | 标准 | 阈值 |
|---|---|---|
| 1 | **Recall@5 总体** | ≥ **10 / 12** |
| 2 | 符号型（Q5–Q8）Recall@5 | **4 / 4**（BM25 通道应稳拿） |
| 3 | 流程型（Q9–Q12）Recall@5 | ≥ 3 / 4 |
| 4 | **图谱扩展增益**（Q9–Q12 的--with-graph 比 --no-graph 的 MRR 提升） | ≥ **15%** —— 证明图谱不是摆设 |
| 5 | 延迟 P95（单次查询，含 embedding 调用） | < 1.5s（本地 pg，无重排）；开启重排可放宽到 3s |
| 6 | 结果可回源 | 100% 的返回块能按 `rel_path + 行号` 在仓库中核对到内容 |
| 7 | 过滤正确性 | `--lang javascript` 时结果不得出现 Java 块 |
| 8 | 单元测试 | `tests/test_retrieval.py` 全部通过（≥ 12 例） |
| 9 | 零耦合 | `git -C <repo> status` 除 `docs/code-rag`、`code-rag/` 外无变更 |

---

## 7. 交付物清单

- [ ] `src/code_rag/retrieval/`（query / vector / keyword / graph / fusion / rerank / context / service）
- [ ] `api/cli.py`（含 `--explain` 打印三路命中与融合排名）+ 可选 `api/server.py`
- [ ] `eval/ground_truth.jsonl`（12 题） + `eval/evaluate.py`（Recall@5 / MRR / 增益对比）
- [ ] `tests/test_retrieval.py`
- [ ] `config.yaml` 的 `retrieval` 配置段
- [ ] **A4 评测报告**：三份对照（无图谱 / 有图谱 / 有图谱+重排）的 Recall@5 与延迟表 + 未达标题目根因分析

完成后：**把 A4 报告贴给用户，并给出「下一步可优化项」（如：cross-encoder 是否值得开启、是否需要把 SQL/XML 纳入索引）。**
