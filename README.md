# normalAssistant

私有知识问答助手（RAG 实战学习项目）：把本地文档导入知识库，基于文档内容回答问题并给出可定位的引用。

技术栈：Java 21 + Spring Boot 4.2 + Spring AI 2.1 + MySQL 5.7 + Qdrant + Vue 3。

## 项目定位

- **主线**：文档解析 → 切片 → embedding → dense/关键词混合检索 → RRF → rerank → 上下文组装 → 带引用回答 → 评测。
- **形态**：`chat` 端用于知识问答，`manage` 端用于管理员维护知识库、用户、向量与运行参数。
- **场景**：通用私有知识问答；后续可扩展到客服知识库、文档分析、图片/音频理解。
- **边界**：第一版只做文本类文档（`md` / `txt` / `docx`）和公共知识库；私有文档与多模态只预留模型和扩展点。

## 当前进度

- [x] 项目仓库与目录初始化
- [x] 需求与功能边界（`docs/requirements.md`）
- [x] 核心数据模型设计（`docs/data-model.md`）
- [x] 分阶段开发路线（`docs/roadmap.md`）
- [x] 数据库迁移（`sql/V1__init_schema.sql`、`sql/V2__evaluation.sql`、`sql/V3__version_activation.sql`）并在本地建库
- [x] 后端骨架、注册/登录/鉴权、管理端用户管理
- [x] 文档解析（md / txt / docx）、结构感知切片、文档版本管理接口
- [x] 向量化入库（bge-m3 + Qdrant）、dense/关键词混合召回、RRF、rerank 与版本联动
- [ ] 会话、流式回答与引用
- [ ] chat / manage 前端
- [ ] 评测与 debug 链路

## 文档解析与切片

- 解析器统一输出 `DocumentBlock(index, type, text, headingPath)`：
  - `txt`：UTF-8（含 BOM）优先，非法 UTF-8 回退 GB18030；按空行拆段落；
  - `md`：CommonMark 解析，提取标题层级、段落、列表、代码块、表格、引用，维护 `headingPath`；
  - `docx`：Apache POI 按正文顺序提取标题/段落/表格，`Heading1`/`标题 1` 等样式维护 `headingPath`。
- 切片参数在 `application.yml` 的 `normalassistant.chunking`：`target-tokens: 350`、`max-tokens: 500`、`overlap-tokens: 60`（jtokkit CL100K_BASE）。
- 切片规则：章节变化强制换片且不跨章节重叠；同章节内达到 `target` 后下一块触发换片、不超过 `max`；换片从上一片尾部取不超过 `overlap` 的完整块重叠；单块超长按 token 窗口切分并保留重叠。
- 文档版本状态：`pending → parsing → chunking → indexing → ready`，失败置 `failed` 并记录 `error_message`；首个版本在向量化完成后自动设为 active，新版本 ready 后需显式激活；激活旧 active 版本置 `archived` 并清理其 Qdrant 点；回滚到 archived 版本时先异步重建索引，完成后再切换 active（`document_version.activate_after_index`）。
- 原始文件保存到 `source/documents/{documentId}/v{versionNo}/`，数据库只存相对路径；删除文档先删除 Qdrant 中点、再清理源文件目录并级联删除 MySQL 数据。
- 管理端接口（仅 admin）：
  - `GET /api/manage/documents`、`GET /api/manage/documents/{id}`
  - `POST /api/manage/documents`（multipart `file` + 可选 `title`）
  - `POST /api/manage/documents/{id}/versions`（上传新版本）
  - `POST /api/manage/documents/{id}/versions/{versionId}/activate`、`.../retry`
  - `GET /api/manage/documents/{id}/versions/{versionId}/chunks?page=&size=&keyword=`
  - `DELETE /api/manage/documents/{id}`

## 向量化与混合检索

- Embedding：硅基流动 `BAAI/bge-m3`（1024 维），由 Spring AI `EmbeddingModel` 统一调用；Qdrant collection `normal_assistant_chunks`，Cosine，`content-field-name=text`。
- 向量化流程：切片按批（`normalassistant.indexing.batch-size=32`）写入 Qdrant，point id 由 `chunk.id` 生成确定性 UUID（`ChunkPointIds`）；成功一批后回填 `document_chunk.qdrant_point_id` 并置 `embedding_status='indexed'`；失败批次置 `failed`，重试覆盖同一个 point，幂等。
- Qdrant payload：`text`、`chunk_id`、`document_id`、`version_id`、`chunk_index`、`token_count`、`visibility`、`owner_user_id`、`heading_path`、`source_type`（数值字段用 Integer，避免 Long 被写成字符串导致过滤失效）。
- 检索链路：
  1. **dense 召回**：`DenseChunkRetriever` 从文档表取当前 active version 列表，过滤 `version_id IN activeVersions`；normal 用户追加 `visibility == "PUBLIC" OR owner_user_id == 当前用户`。
  2. **关键词召回**：`KeywordChunkRetriever` 用 MySQL `MATCH ... AGAINST`（ngram）召回，同样限定 `document.active_version_id = chunk.version_id` 和文档可见性。
  3. **RRF 融合**：`score = Σ 1/(rrfK + rank)`，按 `chunkId` 去重，取前 `rerank.candidate-top-k` 条。
  4. **rerank**：调用硅基流动 `BAAI/bge-reranker-v2-m3`，低于 `normalassistant.rerank.min-score`（默认 0.2）丢弃，最多保留 `top-n`（默认 5）条。
- 管理端向量与检索接口（仅 admin）：
  - `GET /api/manage/vector/versions/{versionId}/chunks?status=&keyword=&page=&size=`
  - `GET /api/manage/vector/versions/{versionId}/chunk-stats`
  - `POST /api/manage/vector/versions/{versionId}/index?retryFailed=false`
  - `GET /api/manage/vector/versions/{versionId}/index/status`
  - `GET/PUT /api/manage/vector/settings`（HNSW `m`、`ef_construct`、`ef_search`；`ef_search` 持久化到 `runtime_config`，Spring AI QdrantVectorStore 暂未暴露查询级 `hnsw_ef` 参数）
  - `GET /api/manage/retrieval/search?query=...`（执行完整混合检索 + rerank 并返回中间链路 `trace`）
- 配置参数在 `application.yml` 的 `normalassistant.retrieval` / `normalassistant.rerank` / `normalassistant.indexing`；`LLM_API_KEY`、`EMBEDDING_API_KEY`、可选 `RERANK_API_KEY` 来自本地 `.env`。

## 目录规划

```text
normalAssistant/
├── backend/       # Spring Boot 后端（RAG、认证、管理端、评测）
├── frontend/      # Vue 3 前端（chat 端 + manage 管理端）
├── docs/          # 需求、数据模型、路线等设计文档
├── sql/           # MySQL 建表/迁移脚本
├── source/        # 上传的原始文档（不提交 Git）
├── .env.example   # 本地配置模板
└── README.md
```

## 本地配置

复制 `.env.example` 为 `.env` 并填写：

- `LLM_API_KEY`：大模型 API Key（DeepSeek）
- `EMBEDDING_API_KEY`：embedding API Key（硅基流动 `BAAI/bge-m3`）
- `RERANK_API_KEY`：rerank API Key（未填则复用 `EMBEDDING_API_KEY`）
- `MYSQL_HOST / MYSQL_PORT / MYSQL_DATABASE / MYSQL_USER / MYSQL_PASSWORD`：本地 MySQL 5.7 连接信息

`.env` 与 `source/` 下的原始文档不提交 Git。

## 文档索引

- [`docs/requirements.md`](docs/requirements.md)：角色权限、功能清单、第一版范围与非目标
- [`docs/data-model.md`](docs/data-model.md)：用户、文档、版本、切片、会话、评测等表设计
- [`docs/roadmap.md`](docs/roadmap.md)：分阶段开发顺序与验收点
