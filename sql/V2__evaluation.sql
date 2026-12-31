-- normalAssistant 第二阶段：评测测试集（问题 / 期望切片 / 测试结果）
USE normal_assistant;

CREATE TABLE IF NOT EXISTS evaluation_question (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  question TEXT NOT NULL,
  remark VARCHAR(500) NULL,
  enabled TINYINT(1) NOT NULL DEFAULT 1,
  created_by BIGINT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_eval_question_enabled (enabled, id),
  CONSTRAINT fk_eval_question_user FOREIGN KEY (created_by) REFERENCES app_user (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评测问题';

CREATE TABLE IF NOT EXISTS evaluation_expected_chunk (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  question_id BIGINT UNSIGNED NOT NULL,
  chunk_id BIGINT UNSIGNED NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_eval_expected_question_chunk (question_id, chunk_id),
  KEY idx_eval_expected_chunk (chunk_id),
  CONSTRAINT fk_eval_expected_question FOREIGN KEY (question_id) REFERENCES evaluation_question (id) ON DELETE CASCADE,
  CONSTRAINT fk_eval_expected_chunk FOREIGN KEY (chunk_id) REFERENCES document_chunk (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评测问题期望命中的切片';

CREATE TABLE IF NOT EXISTS evaluation_run (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  batch_id CHAR(36) NOT NULL COMMENT '一次批量评测的批次 id',
  question_id BIGINT UNSIGNED NOT NULL,
  ran_by BIGINT UNSIGNED NULL,
  params_json JSON NOT NULL COMMENT '本次评测使用的检索参数快照',
  metrics_json JSON NOT NULL COMMENT '各 k 的 hit / recall / mrr',
  retrieved_json JSON NOT NULL COMMENT '检索排名结果快照',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_eval_run_question (question_id, created_at),
  KEY idx_eval_run_batch (batch_id),
  CONSTRAINT fk_eval_run_question FOREIGN KEY (question_id) REFERENCES evaluation_question (id) ON DELETE CASCADE,
  CONSTRAINT fk_eval_run_user FOREIGN KEY (ran_by) REFERENCES app_user (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评测运行结果';
