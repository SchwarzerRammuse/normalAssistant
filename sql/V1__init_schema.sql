-- normalAssistant 第一阶段核心表（MySQL 5.7+，utf8mb4）
CREATE DATABASE IF NOT EXISTS normal_assistant
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE normal_assistant;

-- 1. 用户与角色（admin / normal）
CREATE TABLE IF NOT EXISTS app_user (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(16) NOT NULL DEFAULT 'normal' COMMENT 'admin / normal',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=禁用',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_app_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户';

-- 2. 逻辑文档（跨版本稳定；预留私有文档 owner_user_id + visibility）
CREATE TABLE IF NOT EXISTS document (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  title VARCHAR(255) NOT NULL COMMENT '文档标题',
  owner_user_id BIGINT UNSIGNED NULL COMMENT '归属用户；PUBLIC 文档可为 NULL；预留私有文档',
  visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC' COMMENT 'PUBLIC / PRIVATE',
  active_version_id BIGINT UNSIGNED NULL COMMENT '当前生效版本；解析/索引未完成时为 NULL',
  status VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / processing / ready / failed / disabled',
  created_by BIGINT UNSIGNED NULL,
  deleted_at DATETIME NULL COMMENT '软删除预留；第一版删除直接级联清理',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_document_visibility_owner (visibility, owner_user_id),
  KEY idx_document_status (status),
  KEY idx_document_active_version (active_version_id),
  CONSTRAINT fk_document_owner FOREIGN KEY (owner_user_id) REFERENCES app_user (id) ON DELETE SET NULL,
  CONSTRAINT fk_document_created_by FOREIGN KEY (created_by) REFERENCES app_user (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='逻辑文档';

-- 3. 文档版本
CREATE TABLE IF NOT EXISTS document_version (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  document_id BIGINT UNSIGNED NOT NULL,
  version_no INT UNSIGNED NOT NULL COMMENT '文档内版本号，从 1 递增',
  original_filename VARCHAR(255) NOT NULL COMMENT '上传原始文件名',
  file_type VARCHAR(16) NOT NULL COMMENT 'md / txt / docx（后续可扩展 ocr / asr）',
  relative_path VARCHAR(512) NOT NULL COMMENT '相对部署目录 source/ 的路径',
  file_hash CHAR(64) NOT NULL COMMENT '原文件 SHA-256',
  file_size BIGINT UNSIGNED NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / parsing / chunking / indexing / ready / archived / failed',
  chunk_count INT UNSIGNED NOT NULL DEFAULT 0,
  char_count INT UNSIGNED NOT NULL DEFAULT 0,
  token_count INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '切片 token 总数（统计用）',
  error_message VARCHAR(1000) NULL,
  created_by BIGINT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  indexed_at DATETIME NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_document_version_no (document_id, version_no),
  UNIQUE KEY uk_document_version_hash (document_id, file_hash),
  KEY idx_document_version_status (status),
  CONSTRAINT fk_document_version_document FOREIGN KEY (document_id) REFERENCES document (id) ON DELETE CASCADE,
  CONSTRAINT fk_document_version_created_by FOREIGN KEY (created_by) REFERENCES app_user (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='文档版本';

-- 4. 文档切片（仅 active 版本参与在线检索；评测期望切片引用 chunk.id）
CREATE TABLE IF NOT EXISTS document_chunk (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  document_id BIGINT UNSIGNED NOT NULL COMMENT '冗余文档 id，便于权限过滤/按文档查询',
  version_id BIGINT UNSIGNED NOT NULL,
  chunk_index INT UNSIGNED NOT NULL COMMENT '版本内切片顺序号，从 1 开始',
  text MEDIUMTEXT NOT NULL COMMENT '送 embedding / rerank / 大模型的切片文本',
  token_count INT UNSIGNED NOT NULL DEFAULT 0,
  heading_path VARCHAR(512) NULL COMMENT '章节路径，如 第2章 > 安装；txt 可为空',
  block_start INT UNSIGNED NULL COMMENT '来源解析块起始序号',
  block_end INT UNSIGNED NULL COMMENT '来源解析块结束序号',
  metadata JSON NULL COMMENT '扩展元数据：source_type(text/ocr/asr)、page_no、time_start_ms 等',
  content_hash CHAR(64) NOT NULL COMMENT '切片内容 SHA-256',
  qdrant_point_id CHAR(36) NULL COMMENT 'Qdrant point id（UUID）',
  embedding_status VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / indexed / failed / archived',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_chunk_version_index (version_id, chunk_index),
  KEY idx_chunk_document (document_id),
  KEY idx_chunk_embedding_status (version_id, embedding_status),
  KEY idx_chunk_qdrant_point (qdrant_point_id),
  FULLTEXT KEY ft_chunk_text (text) WITH PARSER ngram,
  CONSTRAINT fk_chunk_version FOREIGN KEY (version_id) REFERENCES document_version (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='文档切片';

-- 5. 聊天会话
CREATE TABLE IF NOT EXISTS conversation (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id BIGINT UNSIGNED NOT NULL,
  title VARCHAR(128) NULL,
  debug_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否开启会话级调试模式（1=开启，仅管理员可切换）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_conversation_user (user_id, updated_at),
  CONSTRAINT fk_conversation_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天会话';

-- 6. 聊天记录与 token 用量
CREATE TABLE IF NOT EXISTS chat_message (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  conversation_id BIGINT UNSIGNED NOT NULL,
  role VARCHAR(16) NOT NULL COMMENT 'user / assistant',
  content MEDIUMTEXT NOT NULL,
  citations JSON NULL COMMENT '引用快照（文档/版本/切片/章节/原文/分数）',
  prompt_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  completion_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  total_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  model VARCHAR(64) NULL,
  latency_ms INT UNSIGNED NULL,
  debug_trace LONGTEXT NULL COMMENT '调试模式下的完整数据链路 JSON',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_chat_message_conversation (conversation_id, id),
  CONSTRAINT fk_chat_message_conversation FOREIGN KEY (conversation_id) REFERENCES conversation (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天记录';

-- 7. 参数配置（global 用 scope_id=0，conversation 用会话 id）
CREATE TABLE IF NOT EXISTS runtime_config (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  scope VARCHAR(16) NOT NULL COMMENT 'global / conversation',
  scope_id BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT 'global 时为 0，conversation 时为 conversation.id',
  config_type VARCHAR(16) NOT NULL COMMENT 'index / retrieval / rerank / context / quota',
  config_key VARCHAR(64) NOT NULL,
  config_value VARCHAR(512) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_runtime_config_scope_key (scope, scope_id, config_key),
  KEY idx_runtime_config_type (config_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='RAG 与配额参数配置';
