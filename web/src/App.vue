<script setup>
import { ref } from 'vue'

const session = ref(null)
const username = ref('')
const password = ref('')
const active = ref('assist')
const question = ref('')
const screenshot = ref(null)
const uploading = ref(false)
const keyword = ref('')
const reply = ref(null)
const articles = ref([])
const article = ref(null)
const draftText = ref('')
const drafts = ref([])
const busy = ref(false)
const feedback = ref('')
const error = ref('')
const roles = { EMPLOYEE: '员工', ENGINEER: '运维工程师', SUPERVISOR: '运维主管' }

async function api(path, body) {
  const headers = { Accept: 'application/json' }
  if (session.value) headers.Authorization = 'Bearer ' + session.value.accessToken
  const isForm = body instanceof FormData
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  const response = await fetch('/api' + path, {
    headers,
    method: body === undefined ? 'GET' : 'POST',
    body: isForm || body === undefined ? body : JSON.stringify(body)
  })
  if (response.status === 401 && session.value) logout()
  const data = await response.json()
  if (!response.ok) throw new Error(data.message || '请求失败')
  return data.data
}

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  feedback.value = ''
  try {
    await action()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

function login() {
  return run(async () => {
    session.value = await api('/auth/login', { username: username.value, password: password.value })
    password.value = ''
  })
}

function logout() {
  session.value = null
  active.value = 'assist'
  question.value = ''
  screenshot.value = null
  keyword.value = ''
  reply.value = null
  articles.value = []
  article.value = null
  draftText.value = ''
  drafts.value = []
  feedback.value = ''
  error.value = ''
}

async function listArticles() {
  articles.value = await api('/kb/articles?q=' + encodeURIComponent(keyword.value))
  article.value = null
  draftText.value = ''
}

function navigate(tab) {
  return run(async () => {
    active.value = tab
    if (tab === 'wiki') await listArticles()
    if (tab === 'review') drafts.value = await api('/kb/review')
  })
}

function uploadScreenshot(event) {
  const input = event.target
  const file = input.files[0]
  input.value = ''
  if (!file) return
  return run(async () => {
    uploading.value = true
    screenshot.value = null
    reply.value = null
    try {
      const form = new FormData()
      form.append('file', file)
      const uploaded = await api('/attachments/upload', form)
      screenshot.value = { ...uploaded, filename: file.name }
    } finally {
      uploading.value = false
    }
  })
}

function ask() {
  return run(async () => {
    reply.value = null
    reply.value = await api('/ai/troubleshoot', {
      question: question.value,
      attachmentId: screenshot.value?.attachmentId
    })
  })
}

function openArticle(code) {
  return run(async () => {
    article.value = await api('/kb/articles/' + encodeURIComponent(code))
    draftText.value = article.value.contentMd
  })
}

function saveDraft() {
  return run(async () => {
    await api('/kb/review/' + encodeURIComponent(article.value.articleCode) + '/drafts', {
      contentMd: draftText.value
    })
    feedback.value = '草稿已提交，请在审核台处理。'
  })
}

function decide(draft, publish) {
  return run(async () => {
    const code = encodeURIComponent(draft.articleCode)
    await api('/kb/review/' + code + '/drafts/' + draft.versionNo + '/decision', { publish })
    drafts.value = await api('/kb/review')
    feedback.value = publish ? '词条新版本已发布。' : '已驳回草稿。'
  })
}
</script>

<template>
  <header>
    <strong>IT侠 <span>企业 IT 服务台</span></strong>
    <div v-if="session" class="account">
      {{ session.realName }} · {{ roles[session.role] }}
      <button class="quiet" :disabled="busy" @click="logout">退出</button>
    </div>
  </header>

  <main v-if="!session" class="login">
    <form class="panel" @submit.prevent="login">
      <h1>登录服务台</h1>
      <label>账号<input v-model.trim="username" autocomplete="username" required maxlength="64"></label>
      <label>密码<input v-model="password" type="password" autocomplete="current-password" required></label>
      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <button :disabled="busy">{{ busy ? '登录中…' : '登录' }}</button>
    </form>
  </main>

  <div v-else class="layout">
    <nav aria-label="服务台导航">
      <button :aria-current="active === 'assist' ? 'page' : undefined" :disabled="busy" @click="navigate('assist')">排障助手</button>
      <button :aria-current="active === 'wiki' ? 'page' : undefined" :disabled="busy" @click="navigate('wiki')">自助知识库</button>
      <button v-if="session.role === 'SUPERVISOR'" :aria-current="active === 'review' ? 'page' : undefined"
        :disabled="busy" @click="navigate('review')">Wiki 审核台</button>
    </nav>
    <main class="workspace">
      <p v-if="error" role="alert" class="error">{{ error }}</p>
      <p v-if="feedback" role="status" class="success">{{ feedback }}</p>
      <section v-if="active === 'assist'">
        <h1>IT 排障助手</h1>
        <form class="panel" @submit.prevent="ask">
          <label>描述你的问题<textarea v-model.trim="question" maxlength="200" rows="3"
            placeholder="例如：更换电脑后 VPN 连不上，怎么排查？"></textarea></label>
          <label>报错截图 <span class="field-hint">PNG 或 JPEG，最大 5 MB</span>
            <input type="file" accept="image/png,image/jpeg" :disabled="busy" @change="uploadScreenshot">
          </label>
          <p v-if="uploading" role="status">正在本地识别截图…</p>
          <section v-if="screenshot" class="screenshot">
            <div class="actions">
              <strong>{{ screenshot.filename }}</strong>
              <button type="button" class="quiet" :disabled="busy" @click="screenshot = null">移除</button>
            </div>
            <p v-if="screenshot.errorCodes.length" role="status">
              识别到故障码 <code v-for="code in screenshot.errorCodes" :key="code">{{ code }}</code>
            </p>
            <p v-else role="status">{{ screenshot.status === 'UNAVAILABLE' ? '本地识别暂不可用，请补充故障描述。' : '未识别到故障码，请补充故障描述。' }}</p>
            <details v-if="screenshot.text">
              <summary>查看识别文字</summary>
              <p class="prose">{{ screenshot.text }}</p>
            </details>
          </section>
          <button :disabled="busy || (!question && !screenshot?.errorCodes.length)">
            {{ busy && !uploading ? '查找中…' : '开始排查' }}
          </button>
        </form>
        <section v-if="reply" class="panel">
          <h2>{{ reply.mode === 'MODEL' ? '排查建议' : '知识库检索' }}</h2>
          <p class="prose">{{ reply.answer }}</p>
          <details v-for="source in reply.sources" :key="source.articleCode">
            <summary>{{ source.articleCode }} · {{ source.title }} · v{{ source.currentVersion }}</summary>
            <p class="prose">{{ source.contentMd }}</p>
          </details>
        </section>
      </section>

      <section v-if="active === 'wiki'">
        <h1>自助知识库</h1>
        <form class="search" @submit.prevent="run(listArticles)">
          <input v-model.trim="keyword" aria-label="词条关键词" placeholder="搜索关键词或词条编号" maxlength="200">
          <button :disabled="busy">搜索</button>
        </form>
        <ul v-if="articles.length" class="results">
          <li v-for="item in articles" :key="item.articleCode">
            <button class="quiet" :disabled="busy" @click="openArticle(item.articleCode)">{{ item.title }}</button>
            <small>{{ item.articleCode }} · v{{ item.currentVersion }}</small>
          </li>
        </ul>
        <p v-else-if="!busy">没有匹配的词条。</p>
        <article v-if="article" class="panel">
          <h2>{{ article.title }}</h2>
          <p class="prose">{{ article.contentMd }}</p>
          <form v-if="session.role === 'SUPERVISOR'" @submit.prevent="saveDraft">
            <label>修订草稿<textarea v-model="draftText" required maxlength="12000" rows="6"></textarea></label>
            <button :disabled="busy || !draftText.trim() || draftText.trim() === article.contentMd">提交审核</button>
          </form>
        </article>
      </section>

      <section v-if="active === 'review'">
        <h1>Wiki 审核台</h1>
        <p v-if="!drafts.length && !busy">暂无待审核草稿。</p>
        <article v-for="draft in drafts" :key="draft.articleCode" class="panel">
          <h2>{{ draft.title }} · v{{ draft.versionNo }}</h2>
          <div class="compare">
            <section><h3>已发布</h3><p class="prose">{{ draft.publishedContent }}</p></section>
            <section><h3>待审核</h3><p class="prose">{{ draft.draftContent }}</p></section>
          </div>
          <div class="actions">
            <button :disabled="busy" @click="decide(draft, true)">批准发布</button>
            <button class="quiet" :disabled="busy" @click="decide(draft, false)">驳回</button>
          </div>
        </article>
      </section>
    </main>
  </div>
</template>
