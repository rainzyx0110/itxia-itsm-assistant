<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { api } from '../api'
import { dateTime, categoryLabel } from '../format'

const flash = inject('flash', () => {})
const notifyRefresh = inject('notifyRefresh', () => {})
const tab = ref('review')
const drafts = ref([])
const articles = ref([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const comments = ref({})
const newArticle = ref({ articleCode: '', title: '', category: 'NETWORK', symptomSummary: '', contentMd: '' })
const editArticle = ref(null)
const editContent = ref('')
const editBusy = ref(false)
const categories = ['NETWORK', 'SOFTWARE', 'HARDWARE', 'PRINT', 'ACCOUNT', 'SECURITY', 'GENERAL']
const statusLabels = { PUBLISHED: '已发布', PENDING_REVIEW: '待审核', ARCHIVED: '已归档' }
const statusTones = { PUBLISHED: 'teal', PENDING_REVIEW: 'amber', ARCHIVED: 'slate' }

const counts = computed(() => ({
  pending: drafts.value.length,
  published: articles.value.filter((item) => item.status === 'PUBLISHED').length,
  kcs: articles.value.filter((item) => item.sourceType === 'TICKET_KCS').length,
  archived: articles.value.filter((item) => item.status === 'ARCHIVED').length
}))

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [pending, all] = await Promise.all([api('/kb/review'), api('/kb/admin/articles')])
    drafts.value = pending
    articles.value = all
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

function lines(text) {
  return (text || '').split('\n')
}
function draftLines(draft) {
  return lines(draft.draftContent)
}
function publishedLines(draft) {
  return lines(draft.publishedContent)
}
function lineChanged(line, other) {
  if (!line.trim()) return false
  const otherSet = new Set(lines(other).map((item) => item.trim()))
  return !otherSet.has(line.trim())
}

async function decide(draft, publish) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const key = `${draft.articleCode}:${draft.versionNo}`
    await api(`/kb/review/${encodeURIComponent(draft.articleCode)}/drafts/${draft.versionNo}/decision`, {
      method: 'POST',
      body: { publish, comment: (comments.value[key] || '').trim() }
    })
    flash(publish ? '词条已发布，Qdrant 向量将在下一轮同步' : '草稿已驳回')
    delete comments.value[key]
    await load()
    await notifyRefresh()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function createArticle() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await api('/kb/articles', {
      method: 'POST',
      body: {
        articleCode: newArticle.value.articleCode.trim() || null,
        title: newArticle.value.title.trim(),
        category: newArticle.value.category,
        symptomSummary: newArticle.value.symptomSummary.trim(),
        contentMd: newArticle.value.contentMd.trim()
      }
    })
    newArticle.value = { articleCode: '', title: '', category: 'NETWORK', symptomSummary: '', contentMd: '' }
    flash('新词条草稿已创建，请审核发布')
    tab.value = 'review'
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function openEdit(article) {
  if (article.status !== 'PUBLISHED') return
  editBusy.value = true
  error.value = ''
  try {
    const full = await api('/kb/articles/' + encodeURIComponent(article.articleCode))
    editArticle.value = full
    editContent.value = full.contentMd
  } catch (failure) {
    error.value = failure.message
  } finally {
    editBusy.value = false
  }
}

async function submitRevision() {
  if (!editArticle.value || editBusy.value) return
  editBusy.value = true
  error.value = ''
  try {
    await api(`/kb/review/${encodeURIComponent(editArticle.value.articleCode)}/drafts`, {
      method: 'POST',
      body: { contentMd: editContent.value.trim() }
    })
    editArticle.value = null
    flash('修订草稿已提交，请在审核台发布')
    tab.value = 'review'
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    editBusy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="review-page fade-up">
    <div class="review-top">
      <div>
        <p class="eyebrow">LLM-WIKI GOVERNANCE</p>
        <h2>知识审核与 KCS 沉淀</h2>
        <p>结单自动生成的修订草稿将在这里以左右分栏对比展示；发布后下一轮同步 Qdrant 向量。</p>
      </div>
      <button class="btn secondary small" type="button" :disabled="loading" @click="load">刷新</button>
    </div>

    <div class="review-stats">
      <div class="review-stat"><strong>{{ counts.pending }}</strong><span>待审核草稿</span></div>
      <div class="review-stat"><strong>{{ counts.published }}</strong><span>已发布词条</span></div>
      <div class="review-stat"><strong>{{ counts.kcs }}</strong><span>KCS 来源词条</span></div>
      <div class="review-stat"><strong>{{ counts.archived }}</strong><span>已归档</span></div>
    </div>

    <div class="tabs">
      <button type="button" :class="{ active: tab === 'review' }" @click="tab = 'review'">待审核（{{ drafts.length }}）</button>
      <button type="button" :class="{ active: tab === 'library' }" @click="tab = 'library'">词条管理（{{ articles.length }}）</button>
      <button type="button" :class="{ active: tab === 'new' }" @click="tab = 'new'">新建词条</button>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>
    <div v-if="loading" class="loading-row"><span class="spinner dark"></span>加载审核队列…</div>

    <template v-if="!loading && tab === 'review'">
      <div v-if="!drafts.length" class="card empty-state">
        <span>✓</span>
        <p>审核队列已清空</p>
        <small>工单结单并勾选 KCS 后，新的草稿会自动出现在这里。</small>
      </div>
      <div v-for="draft in drafts" :key="draft.articleCode + ':' + draft.versionNo" class="draft-card card">
        <div class="draft-head">
          <div>
            <div class="row wrap">
              <span class="chip teal">{{ draft.articleCode }}</span>
              <span v-if="draft.isNew" class="chip violet">全新词条</span>
              <span v-else class="chip amber">修订 v{{ draft.versionNo }}</span>
              <span class="chip slate">{{ categoryLabel(draft.category) }}</span>
              <span v-if="draft.sourceTicketNo" class="chip blue">来源工单 {{ draft.sourceTicketNo }}</span>
            </div>
            <h2>{{ draft.title }}</h2>
            <p class="muted">
              {{ draft.isNew ? '首次发布' : `已发布 v${draft.versionNo - 1} → 待审核 v${draft.versionNo}` }}
              · 提交人 {{ draft.submitterName || 'KCS 编译器' }}
              · {{ dateTime(draft.createdAt) }}
            </p>
          </div>
          <div class="draft-actions">
            <button class="btn secondary small" type="button" :disabled="busy" @click="decide(draft, false)">驳回</button>
            <button class="btn small" type="button" :disabled="busy" @click="decide(draft, true)">批准发布</button>
          </div>
        </div>

        <div v-if="draft.aiDiffSummary" class="ai-diff">
          <span class="diff-icon">✦</span>
          <div>
            <strong>AI 变更说明</strong>
            <p>{{ draft.aiDiffSummary }}</p>
          </div>
        </div>

        <div class="diff-grid">
          <section class="diff-pane">
            <header>
              <span>已发布版本</span>
              <small>{{ draft.isNew ? '无 · 全新词条' : `${publishedLines(draft).length} 行` }}</small>
            </header>
            <div v-if="draft.isNew" class="diff-empty">该词条尚未发布过，右侧为完整草稿。</div>
            <div v-else class="diff-lines">
              <div
                v-for="(line, index) in publishedLines(draft)"
                :key="index"
                class="diff-line"
                :class="{ removed: lineChanged(line, draft.draftContent) }"
              >
                <span class="line-no">{{ index + 1 }}</span>
                <code>{{ line || ' ' }}</code>
              </div>
            </div>
          </section>
          <section class="diff-pane draft">
            <header>
              <span>待审核版本 v{{ draft.versionNo }}</span>
              <small>{{ draftLines(draft).length }} 行</small>
            </header>
            <div class="diff-lines">
              <div
                v-for="(line, index) in draftLines(draft)"
                :key="index"
                class="diff-line"
                :class="{ added: lineChanged(line, draft.publishedContent) }"
              >
                <span class="line-no">{{ index + 1 }}</span>
                <code>{{ line || ' ' }}</code>
              </div>
            </div>
          </section>
        </div>

        <div class="review-input-row">
          <input
            v-model="comments[draft.articleCode + ':' + draft.versionNo]"
            maxlength="500"
            placeholder="审核意见（可选，驳回时建议说明原因）"
          >
          <span class="muted small">批准后将立即生效；向量同步最多延迟 5 秒。</span>
        </div>
      </div>
    </template>

    <template v-if="!loading && tab === 'library'">
      <div class="card list-card">
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>词条</th>
                <th>分类</th>
                <th>状态</th>
                <th>版本</th>
                <th>来源</th>
                <th>有用率</th>
                <th>更新</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="article in articles" :key="article.id">
                <td>
                  <div class="cell-main">
                    <strong>{{ article.title }}</strong>
                    <small class="mono">{{ article.articleCode }}</small>
                  </div>
                </td>
                <td><span class="chip slate">{{ categoryLabel(article.category) }}</span></td>
                <td><span class="chip" :class="statusTones[article.status] || 'slate'">{{ statusLabels[article.status] || article.status }}</span></td>
                <td>v{{ article.currentVersion }}</td>
                <td>
                  <span class="chip" :class="article.sourceType === 'TICKET_KCS' ? 'violet' : article.sourceType === 'MANUAL' ? 'blue' : 'slate'">
                    {{ article.sourceType }}
                  </span>
                </td>
                <td>{{ article.hitCount ? Math.round((article.resolvedCount / article.hitCount) * 100) + '%' : '—' }}</td>
                <td class="muted nowrap">{{ dateTime(article.updatedAt) }}</td>
                <td>
                  <button v-if="article.status === 'PUBLISHED'" class="table-link" type="button" :disabled="editBusy" @click="openEdit(article)">修订</button>
                  <span v-else class="muted small">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </template>

    <template v-if="tab === 'new'">
      <form class="card new-article" @submit.prevent="createArticle">
        <div class="card-head">
          <div>
            <p class="eyebrow">MANUAL AUTHORING</p>
            <h3>新建 SOP 词条</h3>
            <p>手工录入的词条先进入待审核状态，不会立即暴露给员工检索。</p>
          </div>
        </div>
        <div class="form-grid">
          <label class="field">
            <span>词条编号 <small>留空自动生成，如 KB-NET-006</small></span>
            <input v-model.trim="newArticle.articleCode" maxlength="40" placeholder="KB-NET-006">
          </label>
          <label class="field">
            <span>分类</span>
            <select v-model="newArticle.category">
              <option v-for="item in categories" :key="item" :value="item">{{ categoryLabel(item) }}</option>
            </select>
          </label>
          <label class="field span-2">
            <span>标题</span>
            <input v-model.trim="newArticle.title" maxlength="160" required placeholder="例如：企业 VPN 证书过期排查">
          </label>
          <label class="field span-2">
            <span>症状摘要</span>
            <textarea v-model.trim="newArticle.symptomSummary" rows="2" maxlength="2000" required placeholder="员工会遇到什么现象？用于检索召回与摘要向量"></textarea>
          </label>
          <label class="field span-2">
            <span>SOP 正文（Markdown）</span>
            <textarea v-model="newArticle.contentMd" rows="12" maxlength="12000" required placeholder="## 前置检查&#10;...&#10;&#10;## 排查步骤&#10;1. ..."></textarea>
          </label>
        </div>
        <div class="form-actions">
          <button class="btn" :disabled="busy || !newArticle.title.trim() || !newArticle.symptomSummary.trim() || !newArticle.contentMd.trim()">
            {{ busy ? '创建中…' : '保存到审核队列' }}
          </button>
        </div>
      </form>
    </template>

    <transition name="fade">
      <div v-if="editArticle" class="modal-backdrop center" @click.self="editArticle = null">
        <section class="modal-panel">
          <header class="modal-head">
            <div>
              <p class="eyebrow">REVISE ARTICLE</p>
              <h2>修订 {{ editArticle.articleCode }}</h2>
              <p>{{ editArticle.title }} · 当前 v{{ editArticle.currentVersion }}</p>
            </div>
            <button class="close-btn" type="button" @click="editArticle = null">×</button>
          </header>
          <div class="modal-body">
            <label class="field">
              <span>修订后的 Markdown 正文</span>
              <textarea v-model="editContent" rows="18" maxlength="12000"></textarea>
            </label>
            <div class="form-actions">
              <button class="btn secondary" type="button" @click="editArticle = null">取消</button>
              <button class="btn" :disabled="editBusy || !editContent.trim() || editContent.trim() === editArticle.contentMd" @click="submitRevision">
                {{ editBusy ? '提交中…' : '提交修订草稿' }}
              </button>
            </div>
          </div>
        </section>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.review-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 16px; }
.review-top h2 { margin: 0 0 5px; font-size: 24px; }
.review-top p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.review-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin-bottom: 16px; }
.review-stat { background: #fff; border: 1px solid var(--line); border-radius: 13px; padding: 12px 14px; display: grid; gap: 2px; }
.review-stat strong { font-size: 23px; line-height: 1.1; letter-spacing: -.03em; color: #1c4a45; }
.review-stat span { font-size: 10px; color: var(--muted); }
.draft-card { padding: 18px; }
.draft-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 15px; margin-bottom: 12px; }
.draft-head h2 { margin: 8px 0 4px; font-size: 18px; }
.draft-head p { margin: 0; font-size: 10px; }
.draft-actions { display: flex; gap: 7px; flex-shrink: 0; }
.ai-diff { display: flex; gap: 9px; padding: 11px 13px; border-radius: 11px; background: #f2efff; border: 1px solid #ded8fa; margin-bottom: 12px; }
.diff-icon { flex: 0 0 25px; width: 25px; height: 25px; display: grid; place-items: center; border-radius: 8px; background: #e3dcff; color: #6d4fc1; }
.ai-diff strong { display: block; margin-bottom: 2px; font-size: 10px; color: #5e44a1; }
.ai-diff p { margin: 0; font-size: 11px; color: #584b7d; line-height: 1.65; }
.diff-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; margin-bottom: 11px; }
.diff-pane { border: 1px solid var(--line); border-radius: 11px; overflow: hidden; background: #fff; min-width: 0; }
.diff-pane > header { display: flex; justify-content: space-between; align-items: center; padding: 8px 11px; background: #f4f8f7; border-bottom: 1px solid var(--line); font-size: 10px; font-weight: 800; color: #49645f; }
.diff-pane.draft > header { background: #eefaf7; color: #16675b; }
.diff-pane header small { font-size: 9px; font-weight: 400; color: #829994; }
.diff-lines { max-height: 370px; overflow: auto; padding: 6px 0; }
.diff-line { display: flex; gap: 9px; padding: 2px 10px; font-size: 10px; line-height: 1.65; color: #4b6661; }
.diff-line .line-no { flex: 0 0 22px; text-align: right; color: #a0b3af; font-size: 8px; padding-top: 2px; user-select: none; }
.diff-line code { white-space: pre-wrap; overflow-wrap: anywhere; font-family: "SFMono-Regular", Consolas, monospace; font-size: 10px; }
.diff-line.added { background: #e5f8f1; color: #125d50; }
.diff-line.removed { background: #fff0ee; color: #983029; }
.diff-empty { padding: 30px 15px; text-align: center; color: #94a7a3; font-size: 11px; }
.review-input-row { display: flex; align-items: center; gap: 10px; }
.review-input-row input { flex: 1; padding: 9px 11px; font-size: 11px; }
.review-input-row span { white-space: nowrap; }
.list-card { padding: 0; overflow: hidden; }
.new-article { padding: 20px; }
@media (max-width: 900px) {
  .review-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .diff-grid { grid-template-columns: 1fr; }
  .draft-head { flex-direction: column; }
  .review-input-row { flex-direction: column; align-items: stretch; }
  .review-input-row span { white-space: normal; }
}
@media (max-width: 560px) {
  .review-top { flex-direction: column; }
}
</style>
