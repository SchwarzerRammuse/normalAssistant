<script setup>
import AppIcon from '../../components/AppIcon.vue'
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1 class="page-title">测试评测</h1>
        <p class="page-sub">对 RAG 检索效果做可重复的离线评测：人工标记期望切片，计算 Hit、Recall 与 MRR</p>
      </div>
      <span class="badge badge-amber planning-badge">阶段 6 规划中</span>
    </div>

    <section class="card card-pad hero-card">
      <div class="hero-icon"><AppIcon name="activity" :size="26" /></div>
      <div class="hero-main">
        <h2>评测功能尚未开发</h2>
        <p>
          当前阶段聚焦于文档入库、混合检索、rerank 与流式问答。评测相关的数据库表与后端接口将在下一阶段实现，
          本页先作为功能入口与设计说明占位。
        </p>
        <div class="hero-actions">
          <router-link :to="{ name: 'manage-retrieval' }" class="btn btn-primary">
            <AppIcon name="search" :size="16" /> 先用「检索调试」手动验证
          </router-link>
          <router-link :to="{ name: 'manage-documents' }" class="btn">
            <AppIcon name="file" :size="16" /> 管理文档
          </router-link>
        </div>
      </div>
    </section>

    <div class="eval-grid">
      <section class="card card-pad">
        <h3 class="card-title"><span class="step-no">1</span> 问题与期望切片</h3>
        <p class="card-desc">问题单独建表；每个问题可人工标记多个期望命中的切片（期望切片单独建表），作为计算 Hit / Recall / MRR 的金标准。</p>
        <ul class="feature-list">
          <li>按测试集组织问题，支持启用/停用</li>
          <li>人工从文档版本中勾选期望切片，可标记多个</li>
          <li>记录问题创建人、更新时间与备注</li>
        </ul>
      </section>

      <section class="card card-pad">
        <h3 class="card-title"><span class="step-no">2</span> 运行评测任务</h3>
        <p class="card-desc">使用当前 global 生效参数，对每个问题执行与线上聊天相同的混合检索 + rerank 链路，不做 LLM 生成，记录实际命中的切片排名。</p>
        <ul class="feature-list">
          <li>记录测试 ID、测试参数快照与执行时间</li>
          <li>保存每个问题的命中切片、排名、分数与耗时</li>
          <li>可按测试批次对比不同参数（topK、阈值、rerankTopN 等）</li>
        </ul>
      </section>

      <section class="card card-pad">
        <h3 class="card-title"><span class="step-no">3</span> 评测指标</h3>
        <p class="card-desc">测试结果单独建表，按问题与批次汇总以下指标：</p>
        <div class="metric-list">
          <div class="metric-row">
            <code>Hit@K</code>
            <div>
              <strong>命中率</strong>
              <span>Top-K 结果中至少命中 1 个期望切片的问题占比</span>
            </div>
          </div>
          <div class="metric-row">
            <code>Recall@K</code>
            <div>
              <strong>召回率</strong>
              <span>Top-K 命中的期望切片数 / 该问题全部期望切片数</span>
            </div>
          </div>
          <div class="metric-row">
            <code>MRR@K</code>
            <div>
              <strong>平均倒数排名</strong>
              <span>第一个期望切片出现位置倒数的平均值，越接近 1 越靠前</span>
            </div>
          </div>
        </div>
      </section>
    </div>

    <section class="card card-pad preview-card">
      <div class="section-head">
        <h3 class="card-title"><AppIcon name="sparkles" :size="17" /> 规划中的页面预览</h3>
        <span class="badge badge-gray">仅示意，暂不可操作</span>
      </div>
      <div class="table-wrap">
        <table class="data-table preview-table">
          <thead>
            <tr>
              <th>测试 ID</th>
              <th>测试集</th>
              <th>问题数</th>
              <th>Hit@5</th>
              <th>Recall@5</th>
              <th>MRR@5</th>
              <th>创建时间</th>
              <th>状态</th>
            </tr>
          </thead>
          <tbody>
            <tr class="placeholder-row">
              <td class="mono">—</td>
              <td>等待评测功能上线</td>
              <td>—</td>
              <td>—</td>
              <td>—</td>
              <td>—</td>
              <td>—</td>
              <td><span class="badge badge-gray">规划中</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="hint preview-hint">当前阶段如需验证召回与精排效果，请使用「检索调试」直接输入问题，查看各阶段候选、分数与最终切片。</p>
    </section>
  </div>
</template>

<style scoped>
.planning-badge {
  font-size: 12.5px;
  padding: 4px 12px;
}
.hero-card {
  display: flex;
  align-items: flex-start;
  gap: 18px;
  margin-bottom: 16px;
  background: linear-gradient(135deg, #ffffff, #f7fefe);
  border-color: #d5f5ef;
}
.hero-icon {
  width: 54px;
  height: 54px;
  border-radius: 16px;
  background: var(--primary-soft);
  color: var(--primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.hero-main h2 {
  font-size: 19px;
  font-weight: 750;
  letter-spacing: -0.01em;
  margin-bottom: 6px;
}
.hero-main p {
  color: var(--text-soft);
  font-size: 13.5px;
  line-height: 1.75;
  max-width: 780px;
}
.hero-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 14px;
}
.eval-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}
.card-title {
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.step-no {
  width: 23px;
  height: 23px;
  border-radius: 7px;
  background: var(--primary-soft);
  color: var(--primary-ink);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 800;
  flex: none;
}
.card-desc {
  font-size: 13px;
  color: var(--text-soft);
  line-height: 1.7;
  margin-bottom: 10px;
}
.feature-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--text-muted);
  line-height: 1.9;
}
.metric-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.metric-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 9px;
  background: var(--surface-muted);
  border: 1px solid var(--border);
}
.metric-row code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--primary-ink);
  background: var(--primary-soft);
  padding: 2px 6px;
  border-radius: 5px;
  flex: none;
  margin-top: 1px;
}
.metric-row strong {
  display: block;
  font-size: 12.5px;
  font-weight: 700;
}
.metric-row span {
  display: block;
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.55;
  margin-top: 1px;
}
.preview-card {
  margin-bottom: 10px;
}
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.section-head .card-title {
  margin-bottom: 0;
}
.preview-table {
  min-width: 760px;
}
.placeholder-row {
  background: repeating-linear-gradient(-45deg, #fbfcfd, #fbfcfd 8px, #f6f8fa 8px, #f6f8fa 16px);
  color: var(--text-muted);
}
.preview-hint {
  margin-top: 12px;
  line-height: 1.65;
}
@media (max-width: 980px) {
  .eval-grid {
    grid-template-columns: 1fr;
  }
}
</style>
