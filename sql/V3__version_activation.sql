-- 阶段 3：版本激活状态扩展
-- 回滚旧版本时先异步重建向量，索引完成后自动切换 active_version_id。
USE normal_assistant;

ALTER TABLE document_version
  ADD COLUMN activate_after_index TINYINT(1) NOT NULL DEFAULT 0
    COMMENT '索引完成后是否自动切换为 active（回滚场景）' AFTER status;
