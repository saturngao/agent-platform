# 附录 — 项目画像与环境要求

> 数据为编写文档时实测所得（命令：`find` / `ls` / `pom.xml` 读取）。
> 用途：给 Claude Code 提供确定性事实，避免臆造文件/符号；执行 Step 1 前应**重跑一遍 §1 的统计命令**确认无漂移。

---

## 1. 实测文件统计

复算命令：

```bash
cd /Users/mac/WorkBuddy/开发相关/agent-platform
for ext in java jsp js ts jsx tsx xml sql yml yaml properties vue html css; do
  c=$(find . -type f -name "*.$ext" \
      -not -path "*/node_modules/*" -not -path "*/target/*" -not -path "*/.git/*" 2>/dev/null | wc -l | tr -d ' ')
  echo "$ext: $c"
done
```

| 扩展名 | 实测数量 | 索引优先级 | 说明 |
|---|---|---|---|
| `java` | **193** | P0 | 深度 + 广度双管线 |
| `js` | **56** | P1 | tree-sitter 广度管线 |
| `vue` | **31** | P1 | SFC 分段处理 |
| `css` | 15 | P3 | 暂不索引 |
| `xml` | 8 | P2 | MyBatis mapper 等，Phase 2 |
| `sql` | 8 | P2 | DDL/迁移脚本，Phase 2 |
| `html` | 3 | P2 | 入口 HTML |
| `yml` | 1 | P2 | 配置，Phase 2 |
| `jsp` | **0** | — | ❗**不存在**，原方案中的 JSP 分支无需实现 |
| `ts` / `tsx` / `jsx` | 0 | — | ❗不存在，无需 grammar |

**代码块规模实测：2,871 块**（`2026-10-15` 首次全量，`make index-full`）

| 语言 | 代码块数 | 文件数 |
|---|---|---|
| Java | 2,148 | 193（**100% 覆盖**） |
| Vue `<script>` | 331 | — |
| Vue `<template>` | 162 | — |
| JavaScript | 230 | — |
| **合计** | **2,871** | **245** |

> 初版预估 8,000–15,000 偏高。真实规模由「方法 + 字段 + 类 + 函数」构成，
> 本仓库 ~4 万行代码对应约 2.9k 块。后续若要提高召回粒度，可把 `max_method_lines` 调小做二次切分。

---

## 2. 目录结构

```
/Users/mac/WorkBuddy/开发相关/agent-platform/
├── README.md              # 项目说明（技术栈、功能清单、快速开始）
├── pom.xml 不存在          # 构建入口在 server/pom.xml
├── server/                # Spring Boot 后端
│   ├── pom.xml            # com.aip:agent-platform:1.0.0，Java 17，Spring Boot 3.2.5
│   ├── src/main/java/com/aip/platform/
│   │   ├── agent/         # 智能体定义、会话、SSE 输出
│   │   ├── common/        # R / SecurityUtils / GlobalExceptionHandler / Constants / BaseEntity
│   │   ├── config/        # SecurityConfig / WebConfig / MybatisPlusConfig / AsyncConfig
│   │   ├── knowledge/     # ⚠️ 文档型 RAG（红线：不得修改）
│   │   ├── llm/           # 大模型供应商 / 模型实例 / 调用客户端 / 调用日志
│   │   ├── security/      # JWT 过滤器、token 提供者、登录用户
│   │   ├── skill/
│   │   ├── system/        # 用户/角色/菜单/部门/岗位/字典/参数
│   │   ├── work/          # 工作日志、AI 总结、邮件推送
│   │   └── workflow/      # DAG 引擎、节点类型、条件求值器、执行器
│   ├── src/main/resources/mapper/
│   └── target/            # 构建产物（排除）
├── web/                   # Vue 前端
│   ├── package.json       # Vue 3.4 / Vite 5 / Element Plus 2.7 / Vue Flow / ECharts 5
│   ├── src/
│   ├── dist/              # 构建产物（排除）
│   └── node_modules/      # 依赖（排除）
├── sql/                   # 8 个 SQL 脚本（含 knowledge.sql）
├── data/knowledge, data/skills   # 业务数据/脚本（排除，勿当源码索引）
├── docs/
│   ├── images/
│   └── code-rag/          # ★ 本套文档所在位置（唯一允许写 MD 的地方）
└── target/                # 顶层构建产物（排除）
```

---

## 3. 已核实的关键符号（供 Step 4 验收题与实现参考）

> 路径前缀统一为 `server/src/main/java/com/aip/platform/`

| 主题 | 事实 | 行号 |
|---|---|---|
| DAG 引擎 | `workflow/engine/WorkflowEngine.java`：**顺序遍历**主循环（不是拓扑排序）；对外 `run` / `runAsync` | 主循环 159-226；`run` 85；`runAsync` 99；私有 `run` 108 |
| 引擎保护 | 环路保护常量（节点数\*3+20）、重复执行判定 | 152 / 172 |
| 节点类型 | `workflow/engine/NodeType.java`：`START/LLM/CODE/CONDITION/HTTP/AGENT/KNOWLEDGE/END` | 11-32；解析 `of` 57 |
| 条件求值 | `workflow/engine/SimpleConditionEvaluator.java`：`matches`、`\|\|`、`&&`、`evalAtom`（含 `== null`） | 45 / 55-62 / 64-71 / 80（100-103） |
| 条件调用点 | `executor/ConditionExecutor.java` | 52 |
| JWT 过滤器 | `security/JwtAuthenticationFilter.java`：`doFilterInternal`、取 Bearer | 32 / 35-37 |
| Token 解析 | `security/JwtTokenProvider.java`：`parseToken`、`key()`、`generateToken` | 64 / 38 / 44 |
| 过滤器注册 | `config/SecurityConfig.java`：`addFilterBefore(...)` 在 `filterChain` Bean 内；放行名单 `PERMIT_URLS` | 93（Bean 74）/ 41-48 |
| LLM 调用 | `llm/client/LlmClient.java`：**JDK HttpClient**（非 WebClient）；`chat`、真实 `send`、`buildRequestBody`、`resolveEndpoint`（自动补 `/chat/completions`） | 53-57 / 93 / 110 / 258 / 239 |
| LLM 鉴权体 | `buildRequest`：缺 apiKey 抛错、`Authorization: Bearer` | 298-301 / 307-309 |
| 流式 | `stream` 两重载、`data:` 逐行解析、`extractDelta`、包成 `Flux` | 138、143 / 168-185 / 348 / 145 |
| 对外 SSE | `agent/controller/AgentController.java`：`produces="text/event-stream"` → `agentService.chatStream` | 155 / 160 |
| 智能体链路 | `agent/service/impl/AgentServiceImpl.java`：`chatStream`、`buildKnowledgeContext` | 273 / 449（另 302） |
| 知识库检索 | `knowledge/service/impl/KnowledgeSearchServiceImpl.java`：`search`（关键词粗召回 → 向量重排）、权重 0.45/0.55、阈值 0.15 截断 | 55 / 48、52 / 99-105；`rerankByVector` 227；`buildContext` 142 |
| Embedding | `knowledge/search/EmbeddingClient.java`：单实现类，批上限 16，`/embeddings` 自动拼接，按返回长度动态建数组（**不定长**） | 38 / 64、70 / 133 / 110-124 |
| 相似度 | `knowledge/search/VectorUtil.java`：`cosine`（长度不等返回 0） | 18 |
| 重试链路 | `workflow/service/impl/WfInstanceServiceImpl.java` `retry` → `WorkflowEngine` → `LlmExecutor` → `LlmClient` | 103、121 / 108、191 / 44 / 93、110 |

**明确不存在的东西（不要假设存在）**：
- AST / tree-sitter / JavaParser 类工具类 —— 无
- WebClient / RestTemplate 实现 —— 无（统一 `java.net.http.HttpClient`）
- 原生向量列类型 —— 无（MySQL/MariaDB，向量以 JSON 字符串存 `kb_chunk`）

---

## 4. 排除目录清单（扫描器硬编码）

```
.git/  .idea/  node_modules/  web/node_modules/  web/dist/  dist/  build/
target/  server/target/  __pycache__/  .venv/
data/knowledge/  data/skills/
docs/code-rag/  code-rag/
*.lock  package-lock.json  yarn.lock  *.min.js  *.js.map  *.css.map
```

---

## 5. 环境版本要求

| 组件 | 版本 | 用途 | 是否必须 |
|---|---|---|---|
| Python | ≥ 3.11 | 广度管线、embedding、检索 | ✅ |
| PostgreSQL | 16 | 向量库 + 图谱 | ✅ |
| pgvector | ≥ 0.7 | `vector` 类型 + HNSW | ✅ |
| pg_trgm | PostgreSQL 自带 contrib | 符号模糊索引 | 推荐 |
| Java | ≥ 17 | JavaParser 深度管线 | Step 1 深度管线必需 |
| Maven | ≥ 3.9 | 构建侧车模块、生成 classpath | Step 1 深度管线必需 |
| Docker | ≥ 24 | 起 PostgreSQL（也可本地装） | 推荐 |
| Node | ≥ 18 | 仅当 Vue SFC 解析需要辅助时 | 可选 |

Python 依赖（`requirements.txt` 基线）：

```
tree-sitter>=0.23
tree-sitter-java
tree-sitter-javascript
psycopg[binary,pool]>=3.2
pgvector>=0.3
pyyaml>=6.0
pydantic>=2.7
tiktoken>=0.7            # token 预算估算
openai>=1.40             # OpenAI 兼容 Provider（默认）
voyageai>=0.2            # Voyage Provider（推荐）
rank_bm25>=0.2           # 可选：Python 侧 BM25
fastapi>=0.112 uvicorn   # 可选：HTTP 接口
pytest>=8.0
```

---

## 6. 环境变量

| 变量 | 用途 | 必填 |
|---|---|---|
| `OPENAI_API_KEY` | OpenAI 兼容 embedding/chat | 默认 Provider 时必填 |
| `OPENAI_EMBEDDING_BASE_URL` | 兼容网关地址（默认 `https://api.openai.com/v1`） | 否 |
| `VOYAGE_API_KEY` | Voyage Code 3 / rerank | 使用推荐 Provider 时必填 |
| `PG_PASSWORD` / `PG_DSN` | PostgreSQL 连接 | 是 |

> ❗密钥只能通过环境变量或 `.env` 提供；**执行前确认 `.gitignore` 已覆盖 `.env`**（当前 `.gitignore` 内容需复核）。

---

## 7. 规模估算参考（便于后续横向扩展）

| 代码规模 | 代码块估数 | 建议 |
|---|---|---|
| 本仓库（约 4 万行） | **2,871（实测）** | pgvector + HNSW，单机足够 |
| 30 万行 | ~20k | pgvector + HNSW，单机足够 |
| 100 万行 | ~20 万块 | pgvector 仍可，建议分区 + 调高 `ef_search` |
| 1000 万行 | ~100 万块 | pgvector 依然可行（对应原方案提到的千万行规模），或评估 Milvus |
