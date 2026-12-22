<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import MarkdownIt from 'markdown-it'
import { api } from '../api'
import { CATEGORY_LABELS, categoryLabel, dateTime } from '../format'

const flash = inject('flash', () => {})
const articles = ref([])
const allArticles = ref([])
const article = ref(null)
const keyword = ref('')
const category = ref('')
const loading = ref(false)
const opening = ref(false)
const error = ref('')
const feedback = ref('')
const feedbackBusy = ref(false)
const categories = ['', 'NETWORK', 'SOFTWARE', 'HARDWARE', 'PRINT', 'ACCOUNT', 'SECURITY']
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

const categoryCounts = computed(() => {
  const counts = {}
  allArticles.value.forEach((item) => { counts[item.category] = (counts[item.category] || 0) + 1 })
  return counts
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams()
    if (keyword.value.trim()) params.set('q', keyword.value.trim())
    if (category.value) params.set('category', category.value)
    articles.value = await api('/kb/articles' + (params.toString() ? '?' + params.toString() : ''))
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

async function openArticle(code) {
  opening.value = true
  error.value = ''
  feedback.value = ''
  try {
    article.value = await api('/kb/articles/' + encodeURIComponent(code))
  } catch (failure) {
    error.value = failure.message
  } finally {
    opening.value = false
  }
}

async function sendFeedback(helpful) {
  if (!article.value || feedbackBusy.value) return
  feedbackBusy.value = true
  try {
    await api(`/kb/articles/${encodeURIComponent(article.value.articleCode)}/feedback`, {
      method: 'POST',
      body: { helpful }
    })
    feedback.value = helpful ? '感谢反馈，已记录为有帮助。' : '已记录反馈，推荐你联系服务台进一步排查。'
    flash(helpful ? '反馈已提交' : '反馈已记录')
  } catch (failure) {
    error.value = failure.message
  } finally {
    feedbackBusy.value = false
  }
}

function render(text) {
  return md.render(text || '')
}

onMounted(async () => {
  await load()
  allArticles.value = await api('/kb/articles')
})
</script>

<template>
  <div class="knowledge-page fade-up">
    <div class="knowledge-hero">
      <div>
        <p class="eyebrow">LLM-WIKI · HYBRID RETRIEVAL</p>
        <h2>企业 IT 自助知识库</h2>
        <p>以完整 SOP 词条为最小单元：MySQL 全文检索与 Qdrant 语义召回通过 RRF 融合，每篇词条带版本号与审核记录。</p>
      </div>
      <div class="hero-stats">
        <strong>{{ allArticles.length }}</strong>
        <span>已发布词条</span>
      </div>
    </div>

    <div class="knowledge-grid">
      <aside class="kb-sidebar card flat">
        <form class="kb-search" @submit.prevent="load">
          <input v-model.trim="keyword" placeholder="搜索错误码、症状或关键词" maxlength="200">
          <button class="btn small" type="submit" :disabled="loading">搜索</button>
        </form>

        <div class="category-list">
          <button
            v-for="item in categories"
            :key="item"
            type="button"
            :class="{ active: category === item }"
            @click="category = item; load()"
          >
            <span>{{ item ? categoryLabel(item) : '全部分类' }}</span>
            <small>{{ item ? (categoryCounts[item] || 0) : allArticles.length }}</small>
          </button>
        </div>

        <div class="kb-tip">
          <strong>找不到答案？</strong>
          <p>回到 IT侠助手描述问题，或上传报错截图，系统会优先匹配已发布 SOP 再生成报修确认卡片。</p>
        </div>
      </aside>

      <section class="kb-results">
        <p v-if="error" class="error-banner">{{ error }}</p>
        <div class="result-head">
          <div>
            <h3>{{ keyword ? `“${keyword}” 的检索结果` : '全部已发布词条' }}</h3>
            <span class="muted">{{ articles.length }} 篇</span>
          </div>
          <div class="mode-pill"><span></span> 全文 + 语义融合排序</div>
        </div>

        <div v-if="loading" class="loading-row"><span class="spinner dark"></span>正在检索知识库…</div>
        <div v-else-if="!articles.length" class="empty-state card">
          <span>◫</span>
          <p>没有找到匹配的已发布词条</p>
          <small>尝试减少关键词，或直接向 IT侠助手描述故障现象。</small>
        </div>
        <div v-else class="article-grid">
          <button
            v-for="item in articles"
            :key="item.articleCode"
            type="button"
            class="article-card"
            :class="{ selected: article?.articleCode === item.articleCode }"
            @click="openArticle(item.articleCode)"
          >
            <div class="article-top">
              <span class="chip teal">{{ item.articleCode }}</span>
              <span class="chip slate">{{ categoryLabel(item.category) }}</span>
              <span class="version">v{{ item.currentVersion }}</span>
            </div>
            <h3>{{ item.title }}</h3>
            <p>{{ item.symptomSummary }}</p>
            <span class="read-link">打开 SOP <span>→</span></span>
          </button>
        </div>
      </section>
    </div>

    <transition name="fade">
      <div v-if="article || opening" class="modal-backdrop" @click.self="article = null">
        <article class="modal-panel kb-drawer">
          <header class="modal-head">
            <div>
              <p class="eyebrow">KNOWLEDGE ARTICLE</p>
              <h2>{{ article?.title || '正在加载…' }}</h2>
              <p v-if="article" class="mono">{{ article.articleCode }} · v{{ article.currentVersion }} · {{ categoryLabel(article.category) }}</p>
            </div>
            <button class="close-btn" type="button" @click="article = null">×</button>
          </header>
          <div v-if="opening && !article" class="loading-row"><span class="spinner dark"></span>读取词条…</div>
          <div v-else-if="article" class="modal-body">
            <div class="article-summary">
              <span class="summary-label">适用症状</span>
              <p>{{ article.symptomSummary }}</p>
            </div>
            <div class="markdown" v-html="render(article.contentMd)"></div>
            <div class="article-footer">
              <div>
                <strong>这篇指引解决你的问题了吗？</strong>
                <p>你的反馈会沉淀为词条的有用率，帮助持续优化知识库。</p>
              </div>
              <div class="row">
                <button class="btn secondary small" type="button" :disabled="feedbackBusy" @click="sendFeedback(false)">未解决</button>
                <button class="btn small" type="button" :disabled="feedbackBusy" @click="sendFeedback(true)">有帮助</button>
              </div>
            </div>
            <p v-if="feedback" class="success-banner">{{ feedback }}</p>
            <p class="article-note">SOP 内容由主管审核后发布；正文中的命令和路径请在本人设备上谨慎执行。</p>
          </div>
        </article>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.knowledge-hero { display: flex; justify-content: space-between; align-items: center; gap: 20px; padding: 24px 26px; border-radius: 18px; background: radial-gradient(circle at 88% 20%, rgba(52, 185, 157, .2), transparent 34%), linear-gradient(135deg, #0b2d31, #0e4b46); color: #d9f0ea; margin-bottom: 16px; }
.knowledge-hero h2 { margin: 0 0 7px; color: #fff; font-size: 23px; }
.knowledge-hero p:last-child { margin: 0; color: #a7ccc4; font-size: 12px; max-width: 640px; line-height: 1.75; }
.hero-stats { text-align: right; padding-left: 22px; border-left: 1px solid rgba(255,255,255,.14); }
.hero-stats strong { display: block; font-size: 38px; line-height: 1; color: #6fe2c6; letter-spacing: -.04em; }
.hero-stats span { font-size: 10px; color: #9cc1b9; }
.knowledge-grid { display: grid; grid-template-columns: 230px minmax(0, 1fr); gap: 16px; align-items: start; }
.kb-sidebar { padding: 15px; position: sticky; top: 102px; }
.kb-search { display: flex; gap: 6px; margin-bottom: 13px; }
.kb-search input { padding: 9px 10px; font-size: 11px; }
.kb-search .btn { padding: 8px 11px; }
.category-list { display: grid; gap: 3px; }
.category-list button { display: flex; justify-content: space-between; align-items: center; border: 0; background: transparent; border-radius: 8px; padding: 8px 9px; font-size: 11px; color: #56736e; cursor: pointer; text-align: left; }
.category-list button:hover { background: #f2f9f7; }
.category-list button.active { background: #e7f5f1; color: #0e665a; font-weight: 800; }
.category-list small { font-size: 9px; color: #8fa5a1; }
.kb-tip { margin-top: 15px; padding-top: 13px; border-top: 1px solid var(--line-soft); }
.kb-tip strong { font-size: 11px; }
.kb-tip p { margin: 5px 0 0; font-size: 10px; color: var(--muted); line-height: 1.65; }
.result-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.result-head h3 { margin: 0 0 2px; font-size: 16px; }
.result-head .muted { font-size: 10px; }
.mode-pill { display: flex; align-items: center; gap: 5px; padding: 5px 9px; border-radius: 999px; background: #e7f4f1; color: #2a766b; font-size: 9px; font-weight: 700; }
.mode-pill span { width: 5px; height: 5px; border-radius: 50%; background: #22aa91; }
.article-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
.article-card { display: grid; gap: 8px; text-align: left; background: #fff; border: 1px solid var(--line); border-radius: 14px; padding: 15px; cursor: pointer; transition: .18s; font: inherit; color: inherit; box-shadow: 0 3px 12px rgba(17, 61, 56, .025); }
.article-card:hover, .article-card.selected { border-color: #7cc7b8; transform: translateY(-2px); box-shadow: 0 12px 24px rgba(15, 83, 73, .08); }
.article-top { display: flex; align-items: center; gap: 5px; }
.article-top .chip { font-size: 8px; padding: 2px 6px; }
.version { margin-left: auto; font-size: 9px; color: #8da39f; }
.article-card h3 { margin: 0; font-size: 14px; line-height: 1.5; }
.article-card p { margin: 0; font-size: 10px; color: #6d8782; line-height: 1.65; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.read-link { display: flex; justify-content: space-between; align-items: center; margin-top: 4px; padding-top: 9px; border-top: 1px dashed #e1ece9; color: #26796d; font-size: 10px; font-weight: 800; }
.read-link span { font-size: 12px; }
.kb-drawer { width: min(800px, 100vw); }
.article-summary { background: #f3faf8; border: 1px solid #d9ece7; border-radius: 12px; padding: 13px 15px; }
.summary-label { display: block; font-size: 9px; font-weight: 800; color: #1b8a7a; letter-spacing: .1em; margin-bottom: 4px; }
.article-summary p { margin: 0; font-size: 12px; line-height: 1.75; color: #365955; }
.article-footer { display: flex; justify-content: space-between; align-items: center; gap: 14px; margin-top: 8px; padding: 14px; border-radius: 12px; background: #0d3a3c; color: #c6e6df; }
.article-footer strong { display: block; font-size: 11px; color: #f0fcf9; margin-bottom: 2px; }
.article-footer p { margin: 0; font-size: 10px; color: #9ac3bb; }
.article-footer .btn.secondary { background: rgba(255,255,255,.1); color: #d9f2ec; border-color: rgba(255,255,255,.13); }
.article-note { margin: 0; font-size: 9px; color: #90a5a1; line-height: 1.6; }
.fade-enter-active, .fade-leave-active { transition: opacity .18s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
@media (max-width: 900px) {
  .knowledge-grid { grid-template-columns: 1fr; }
  .kb-sidebar { position: static; }
  .category-list { grid-auto-flow: column; grid-auto-columns: max-content; overflow-x: auto; }
  .kb-tip { display: none; }
  .article-grid { grid-template-columns: 1fr; }
}
@media (max-width: 600px) {
  .knowledge-hero { padding: 18px; }
  .hero-stats { display: none; }
  .article-footer { flex-direction: column; align-items: stretch; }
  .article-footer .row { justify-content: flex-end; }
}
</style>
