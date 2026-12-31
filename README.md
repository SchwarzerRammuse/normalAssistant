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
- [x] 问答、会话、SSE 流式回答、引用快照、短期记忆、token 用量/配额与会话级 debug
- [x] chat / manage 前端（Vue 3 + Vite）
- [ ] 评测（hit/recall/mrr）与调优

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
  1. **dense 召回**：`DenseChunkRetriever` 从文档表取当前 active version 列表，过滤 `version_id IN activeVersions`；normal 用户追加 `visibility == "PUBLIC" OR owner_user_id == 当前用户`；top-k 默认取 `retrieval.top-k`（10）。
  2. **关键词召回**：`KeywordChunkRetriever` 用 MySQL `MATCH ... AGAINST`（ngram）召回，同样限定 `document.active_version_id = chunk.version_id` 和文档可见性，默认 `keyword-top-k=30`。
  3. **RRF 融合**：`score = Σ 1/(rrfK + rank)`，按 `chunkId` 去重，取前 `rerank.candidate-top-k` 条，`rrf-k=60`。
  4. **rerank**：调用硅基流动 `BAAI/bge-reranker-v2-m3`，低于 `normalassistant.rerank.min-score`（默认 0.2）丢弃，最多保留 `top-n`（默认 5）条。
- 管理端向量与检索接口（仅 admin）：
  - `GET /api/manage/vector/versions/{versionId}/chunks?status=&keyword=&page=&size=`
  - `GET /api/manage/vector/versions/{versionId}/chunk-stats`
  - `POST /api/manage/vector/versions/{versionId}/index?retryFailed=false`
  - `GET /api/manage/vector/versions/{versionId}/index/status`
  - `GET/PUT /api/manage/vector/settings`（HNSW `m`、`ef_construct`、`ef_search`；`ef_search` 持久化到 `runtime_config`，Spring AI QdrantVectorStore 暂未暴露查询级 `hnsw_ef` 参数）
  - `GET /api/manage/retrieval/search?query=...`（执行完整混合检索 + rerank 并返回中间链路 `trace`）
- 配置参数在 `application.yml` 的 `normalassistant.retrieval` / `normalassistant.rerank` / `normalassistant.indexing`；`LLM_API_KEY`、`EMBEDDING_API_KEY`、可选 `RERANK_API_KEY` 来自本地 `.env`。

## 问答、会话与流式输出

- **上下文组装**：`PromptContextBuilder` 按 rerank 顺序去重（同 `chunkId` 或同正文只保留一次）、跳过空白切片，按 `context.max_tokens` / `context.max_chunks` 预算组装带编号的上下文；引用编号从 `[1]` 连续递增，只给最终进入上下文的切片编号。
- **引用快照**：每条助手消息落库时保存当时的 `index / chunkId / documentId / versionId / documentTitle / versionNo / chunkIndex / headingPath / blockStart / blockEnd / text / retrievalScore / rerankScore`，后续文档版本更新或删除不影响历史展示。
- **生成与无命中兜底**：`ChatGenerationService` 将 system prompt（只依据参考资料、用 `[编号]` 标注引用、资料不足明确说明）+ 最近对话 + 参考资料 + 问题交给 DeepSeek（`deepseek-chat`）；没有可用上下文时直接返回兜底文案，不调用大模型，token 用量记 0。
- **短期记忆**：仅取当前问题落库之前的最近 `memory.max_turns` 轮（每轮 user + assistant，默认 6 轮），按 `memory.max_tokens=1200` 裁剪；历史回答中的 `[1]` 等引用标记会先剥离，避免和本轮参考资料编号混淆。记忆不落额外表，直接从 `chat_message` 读取最近消息。
- **同步与 SSE 流式**：`POST /api/conversations/{id}/messages` 同步返回 `ChatExchange`；`POST /api/conversations/{id}/messages/stream` 返回 `text/event-stream`，`delta` 事件推送文本增量，`done` 事件推送落库后的完整 `ChatExchange`（含消息 ID、引用、用量、可选 debugTrace）。
- **token 用量与配额**：助手消息记录 `prompt_tokens / completion_tokens / total_tokens / model / latency_ms`；模型响应未返回 usage 时用 jtokkit 本地估算并记录 WARN。请求前按 `quota.user_max_tokens` 和 `quota.conversation_max_tokens` 检查累计用量（0 表示不限制），超限返回 429 `TOKEN_QUOTA_EXCEEDED`，不会写入新消息。
- **会话归属**：普通用户只能访问自己的会话，不存在或不属于当前用户统一 404；管理员可通过管理端查看全部用户会话、消息与 debug 链路。
- **脱敏**：知识问答场景普通用户保留回答中的 `[1]/[2]` 标记和 `citations` 引用列表，只剥离 `debugTrace`；管理员原样返回。
- **会话级 debug**：`conversation.debug_enabled` 仅管理员可切换；只有“管理员请求 + 会话开启 debug”时才采集并落库 `debug_trace`，包含请求与生效参数、权限范围、dense/keyword 候选、RRF 融合、rerank 候选与过滤原因、最终上下文、system/user prompt、历史数量与生成用量/耗时；普通用户请求即使会话开着 debug 也不采集、不返回。
- **chat 端接口**（均需登录，仅操作自己的会话）：
  - `POST /api/conversations`（可选 `title`，空标题首轮提问后自动截断生成）
  - `GET /api/conversations`、`GET /api/conversations/{id}`、`PATCH /api/conversations/{id}`、`DELETE /api/conversations/{id}`
  - `PUT /api/conversations/{id}/debug`（仅 admin，body `{"enabled":true}`）
  - `GET /api/conversations/{id}/messages`
  - `POST /api/conversations/{id}/messages`、`POST /api/conversations/{id}/messages/stream`
- **管理端会话接口**（仅 admin）：
  - `GET /api/manage/conversations?userId=`、`GET /api/manage/conversations/{id}/messages`
  - `PUT /api/manage/conversations/{id}/debug`（可切换任意用户会话的 debug）

## 运行参数（global / local）

- 参数优先顺序：`application.yml` 默认值 → `runtime_config` 的 `global`（scope_id=0）→ `conversation` 覆盖（scope_id=会话 ID，local 优先）。
- 已知参数共 11 个，全部经过类型/范围校验，`rerank.top_n` 不能大于 `rerank.candidate_top_k`：
  - 检索：`retrieval.top_k`（dense 召回数，1–200）、`retrieval.similarity_threshold`（0–1）、`retrieval.keyword_top_k`（1–200）、`retrieval.rrf_k`（1–1000）
  - 精排：`rerank.candidate_top_k`（1–200）、`rerank.top_n`（1–100）、`rerank.min_score`（0–1）
  - 上下文：`context.max_tokens`（1–20000）、`context.max_chunks`（1–20）
  - 配额：`quota.user_max_tokens`、`quota.conversation_max_tokens`（大于等于 0，0 表示不限制）
- 管理端接口（仅 admin）：
  - `GET /api/manage/configs`：参数定义（含默认值、范围、说明）+ global 覆盖 + 所有 conversation 覆盖
  - `PUT /api/manage/configs/global`、`DELETE /api/manage/configs/global?key=`（body/values 为 `{"values":{"key":"value"}}`）
  - `PUT /api/manage/configs/conversations/{conversationId}`、`DELETE /api/manage/configs/conversations/{conversationId}?key=`
- 读取参数时若数据库值被手工改坏，会记录 WARN 并回退默认值。

## 前端（Vue 3 + Vite）

- 技术栈：Vue 3（`<script setup>`）+ Vue Router 4 + Vite 6，无额外 UI 组件库；样式集中在 `src/assets/styles.css`。
- 路由与权限：`/login`、`/register`、`/chat`（需登录）、`/manage/*`（仅 admin）；普通用户访问 `/manage` 重定向回 `/chat`，未登录访问受保护页面跳 `/login?redirect=`。
- chat 端（`src/views/ChatView.vue`）：
  - 会话列表：新建、选择、重命名、删除；未选会话时欢迎页可直接提问并自动创建会话；
  - 对话区：SSE 流式增量渲染、停止生成、Markdown/换行展示、`[n]` 引用可点击；
  - 引用抽屉：文档/版本/切片/章节/块区间/召回分/精排分/原文/底层 ID；
  - Debug：管理员对已有会话可切换 debug 开关，助手消息可查看完整请求与检索/生成链路（普通用户不返回 debugTrace，前端也不显示入口）。
- manage 端（`src/layouts/ManageLayout.vue` + `src/views/manage/*`）：
  - 概览：用户/文档/会话/运行参数统计与最近动态；
  - 用户管理：搜索、角色/状态筛选、新建、编辑、启停、删除（保护当前登录管理员）；
  - 文档与版本：上传文档、上传新版本、设为激活版本、回滚 archived 版本并重新索引、失败重试、删除、处理中任务轮询；
  - 切片与向量：版本切换、索引任务进度与开始/继续索引、失败切片重试、切片筛选分页与全文展开、HNSW `m/efConstruct/efSearch` 查看与保存；
  - 运行参数：Global 覆盖保存/清除、会话级 Local 覆盖新增/移除，展示优先级；
  - 会话与调试：筛选/搜索全部用户会话、查看消息与引用、切换 Debug、查看 debug 链路；
  - 检索调试：输入查询查看最终切片与 5 阶段完整链路（含丢弃原因与原文展开）；
  - 测试评测：阶段 6 占位页（指标说明与示意表格）。
- 本地启动：
  - 后端默认 `8080`：在 `backend/` 下 `mvn spring-boot:run`；
  - 前端开发：在 `frontend/` 下 `npm install`、`npm run dev`（默认 `5173`，通过 Vite 代理 `/api` 到 `http://127.0.0.1:8080`，可用 `VITE_PROXY_TARGET` 覆盖后端地址）；
  - 生产构建：`npm run build`，产物在 `frontend/dist`。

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
