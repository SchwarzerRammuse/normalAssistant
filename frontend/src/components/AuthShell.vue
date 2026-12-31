<script setup>
import AppIcon from './AppIcon.vue'
</script>

<template>
  <div class="auth-page">
    <section class="auth-hero">
      <div class="hero-badge">
        <span class="hero-logo">N</span>
        <span>normalAssistant</span>
      </div>
      <h1>让每一份私有文档<br />都能被准确问答</h1>
      <p class="hero-sub">
        文档解析 · 混合检索 · 精准重排 · 带引用流式回答。把本地资料变成可追溯、可验证的知识库。
      </p>
      <div class="hero-points">
        <div class="hero-point">
          <span class="hero-point-icon"><AppIcon name="book" :size="18" /></span>
          <div>
            <strong>结构化文档入库</strong>
            <p>支持 Markdown、TXT、DOCX，保留章节与版本历史。</p>
          </div>
        </div>
        <div class="hero-point">
          <span class="hero-point-icon"><AppIcon name="search" :size="18" /></span>
          <div>
            <strong>混合检索 + Rerank</strong>
            <p>向量召回与关键词召回融合，再经 rerank 精排与阈值过滤。</p>
          </div>
        </div>
        <div class="hero-point">
          <span class="hero-point-icon"><AppIcon name="sparkles" :size="18" /></span>
          <div>
            <strong>回答可追溯</strong>
            <p>回答中的 [1]、[2] 可展开查看文档、版本、章节与原文片段。</p>
          </div>
        </div>
      </div>
      <div class="hero-foot">私有知识问答助手 · RAG 学习实战项目</div>
    </section>

    <section class="auth-panel">
      <div class="auth-card">
        <slot />
      </div>
    </section>
  </div>
</template>

<style scoped>
.auth-page {
  min-height: 100%;
  display: grid;
  grid-template-columns: minmax(0, 1.08fr) minmax(420px, 0.92fr);
  background: var(--surface);
}
.auth-hero {
  position: relative;
  padding: 58px 64px;
  background:
    radial-gradient(circle at 15% 15%, rgba(45, 212, 191, 0.22), transparent 38%),
    radial-gradient(circle at 90% 85%, rgba(59, 130, 246, 0.18), transparent 42%),
    linear-gradient(150deg, #0b1424 0%, #0f1b2d 55%, #102a35 100%);
  color: #f1f5f9;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.auth-hero::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image: radial-gradient(rgba(148, 163, 184, 0.12) 1px, transparent 1px);
  background-size: 26px 26px;
  mask-image: linear-gradient(180deg, rgba(0, 0, 0, 0.55), transparent 80%);
  pointer-events: none;
}
.hero-badge {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  gap: 10px;
  font-weight: 700;
  font-size: 15px;
  letter-spacing: 0.02em;
  color: #ccfbf1;
  margin-bottom: 56px;
}
.hero-logo {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: linear-gradient(135deg, #2dd4bf, #0d9488);
  color: #042f2e;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-weight: 800;
  font-size: 18px;
}
.auth-hero h1 {
  position: relative;
  z-index: 1;
  font-size: clamp(30px, 3.1vw, 44px);
  line-height: 1.22;
  font-weight: 750;
  letter-spacing: -0.025em;
  margin-bottom: 18px;
}
.hero-sub {
  position: relative;
  z-index: 1;
  max-width: 520px;
  color: #a8b8cc;
  font-size: 15px;
  line-height: 1.75;
  margin-bottom: 48px;
}
.hero-points {
  position: relative;
  z-index: 1;
  display: grid;
  gap: 18px;
  max-width: 520px;
}
.hero-point {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.hero-point-icon {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: rgba(45, 212, 191, 0.12);
  border: 1px solid rgba(45, 212, 191, 0.22);
  color: #5eead4;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}
.hero-point strong {
  display: block;
  font-size: 14px;
  color: #e2e8f0;
  margin-bottom: 3px;
}
.hero-point p {
  font-size: 13px;
  color: #8fa1b8;
  line-height: 1.6;
}
.hero-foot {
  position: relative;
  z-index: 1;
  margin-top: auto;
  padding-top: 40px;
  font-size: 12px;
  color: #64748b;
  letter-spacing: 0.03em;
}
.auth-panel {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 36px 32px;
  background: #fbfcfe;
}
.auth-card {
  width: min(420px, 100%);
}
@media (max-width: 920px) {
  .auth-page {
    grid-template-columns: 1fr;
  }
  .auth-hero {
    padding: 30px 26px;
  }
  .hero-badge {
    margin-bottom: 22px;
  }
  .hero-points,
  .hero-foot {
    display: none;
  }
  .hero-sub {
    margin-bottom: 4px;
  }
}
</style>
