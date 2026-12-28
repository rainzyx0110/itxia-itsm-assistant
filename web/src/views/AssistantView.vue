<script setup>
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { api, uploadScreenshot } from '../api'
import {
  CATEGORY_LABELS, INTENT_LABELS, OUTCOME_LABELS, PRIORITY_LABELS, STATUS_COLORS, STATUS_LABELS,
  categoryLabel, compact, dateTime, timeAgo
} from '../format'

import CoreArt from '../CoreArt.vue'
import MarkdownIt from 'markdown-it'
import { PhWifiHigh, PhPrinter, PhAppWindow, PhTicket, PhArrowUpRight, PhArrowUp, PhImage,
  PhShieldCheck, PhPlus, PhChatCircle, PhX, PhSidebarSimple, PhTrash, PhMonitor } from '@phosphor-icons/vue'
const info = ref(null)
const refreshStatus = inject('refreshStatus')
const closeMenu = inject('closeMenu')
const markdown = new MarkdownIt({ html: false, breaks: true })
markdown.disable(['image','link','autolink'])
const props = defineProps({
  session: { type: Object, required: true },
  visible: { type: Boolean, required: true }
})
const notifyRefresh = inject('notifyRefresh', () => {})
const flash = inject('flash', () => {})
const navigate = inject('navigate', () => {})

const conversations = ref([])
const activeConversationId = ref(null)
const activeConversation = ref(null)
const messages = ref([])
const input = ref('')
const loadingConversations = ref(false)
const sending = ref(false)
const uploading = ref(false)
const upload = ref(null)
const fileInput = ref(null)
const messageList = ref(null)
const dragging = ref(false)
const assets = ref([])
const tickets = ref([])
const error = ref('')
let previewUrl = null

const quickActions = [
  { label: '网络连接', icon: PhWifiHigh, hint: 'VPN 无法连接' },
  { label: '软件安装', icon: PhAppWindow, hint: '提示 0x80070005' },
  { label: '打印故障', icon: PhPrinter, hint: '共享打印机脱机' },
  { label: '工单进度', icon: PhTicket, hint: '查询最近的报修' }
]
const quickPrompts = [
  '公司 VPN 连不上，怎么排查？',
  '软件安装报错 0x80070005，怎么处理？',
  '共享打印机显示脱机了',
  '查一下我最近的工单进度'
]
const reviewTags = ['响应神速', '一次根治', '沟通耐心', '定位精准', '讲解清楚', '需要更及时']
const assetCategories = ['GENERAL', 'NETWORK', 'SOFTWARE', 'HARDWARE', 'PRINT', 'ACCOUNT', 'SECURITY']
const priorities = ['P1', 'P2', 'P3', 'P4']

const activeTickets = computed(() => tickets.value.filter((ticket) => !['CLOSED', 'CANCELLED'].includes(ticket.status)).slice(0, 4))
const ready = computed(() => !sending.value && !uploading.value && (input.value.trim() || upload.value?.errorCodes?.length))
function clearPreviews() {
  for (const message of messages.value) {
    if (message.attachment?.preview) URL.revokeObjectURL(message.attachment.preview)
  }
}

async function loadConversations() {
  loadingConversations.value = true
  try {
    conversations.value = await api('/ai/conversations')
  } catch (failure) {
    error.value = failure.message
  } finally {
    loadingConversations.value = false
  }
}

async function loadSideInfo() {
  try {
    assets.value = await api('/assets')
  } catch { assets.value = [] }
  try {
    tickets.value = await api('/tickets')
  } catch { tickets.value = [] }
}

function resetChat() {
  if (sending.value || uploading.value) return
  closeMenu()
  clearPreviews()
  activeConversationId.value = null
  activeConversation.value = null
  messages.value = []
  error.value = ''
  input.value = ''
  removeUpload()
  nextTick(scrollToBottom)
}

async function openConversation(conversation) {
  if (sending.value || uploading.value) return
  error.value = ''
  try {
    const detail = await api('/ai/conversations/' + conversation.conversationId)
    resetChat()
    activeConversationId.value = conversation.conversationId
    activeConversation.value = conversation
    messages.value = detail.messages.map((message) => ({
      role: message.type === 'USER' ? 'user' : 'assistant',
      text: message.content,
      time: message.timestamp,
      meta: null
    }))
    await nextTick()
    scrollToBottom()
  } catch (failure) {
    error.value = failure.message
  }
}

async function deleteConversation(conversation, event) {
  event.stopPropagation()
  if (sending.value || uploading.value) return
  try {
    await api('/ai/conversations/' + conversation.conversationId, { method: 'DELETE' })
    if (activeConversationId.value === conversation.conversationId) resetChat()
    await loadConversations()
    flash('会话已删除')
  } catch (failure) {
    error.value = failure.message
  }
}

function scrollToBottom() {
  const node = messageList.value
  if (node) node.scrollTop = node.scrollHeight
}

function chooseFile() {
  fileInput.value?.click()
}

async function handleFile(file) {
  if (!file || uploading.value || sending.value) return
  if (!['image/png', 'image/jpeg'].includes(file.type)) {
    error.value = '请选择 PNG 或 JPEG 格式的故障截图'
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    error.value = '截图不能超过 5 MB'
    return
  }
  error.value = ''
  uploading.value = true
  const temporaryPreview = URL.createObjectURL(file)
  try {
    const result = await uploadScreenshot(file)
    removeUpload()
    previewUrl = temporaryPreview
    upload.value = { ...result, filename: file.name, previewUrl: temporaryPreview }
  } catch (failure) {
    URL.revokeObjectURL(temporaryPreview)
    error.value = failure.message
  } finally {
    uploading.value = false
  }
}

function removeUpload(revoke = true) {
  if (revoke && previewUrl) URL.revokeObjectURL(previewUrl)
  if (revoke) previewUrl = null
  upload.value = null
}

function onFileChange(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  handleFile(file)
}

function onDrop(event) {
  dragging.value = false
  const file = event.dataTransfer?.files?.[0]
  handleFile(file)
}

function onPaste(event) {
  const items = event.clipboardData?.items || []
  for (const item of items) {
    if (item.type.startsWith('image/')) {
      event.preventDefault()
      handleFile(item.getAsFile())
      break
    }
  }
}

function onKeydown(event) {
  if (!event.isComposing && event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    sendMessage()
  }
}

function normalizeCards(cards) {
  return (cards || []).map((card) => {
    const edit = { ...card.data }
    if (card.type === 'REVIEW_TICKET') edit.tags = [...(card.data.tags || [])]
    return { ...card, edit, busy: false, done: false, cancelled: false, error: '', result: null }
  })
}

async function sendMessage(override) {
  const content = (override ?? input.value).trim()
  if (uploading.value || sending.value || (!content && !upload.value?.errorCodes?.length)) return
  error.value = ''
  const currentUpload = upload.value
  messages.value.push({
    role: 'user',
    text: content || '上传故障截图并请求排查',
    time: new Date().toISOString(),
    attachment: currentUpload ? {
      filename: currentUpload.filename,
      preview: currentUpload.previewUrl,
      status: currentUpload.status,
      errorCodes: currentUpload.errorCodes
    } : null
  })
  input.value = ''
  upload.value = null
  previewUrl = null
  sending.value = true
  await nextTick()
  scrollToBottom()
  try {
    const response = await api('/ai/chat', {
      method: 'POST',
      body: {
        message: content,
        attachmentId: currentUpload?.attachmentId,
        conversationId: activeConversationId.value
      }
    })
    refreshStatus()
    if (!activeConversationId.value) activeConversationId.value = response.conversationId
    activeConversation.value = { conversationId: response.conversationId, title: content || '截图排障', hasTroubleshoot: response.hasTroubleshoot }
    messages.value.push({
      role: 'assistant',
      text: response.answer,
      time: new Date().toISOString(),
      meta: {
        ...response,
        actionCards: normalizeCards(response.actionCards),
        resolvedMarked: false
      }
    })
    await Promise.all([loadConversations(), loadSideInfo(), notifyRefresh()])
  } catch (failure) {
    error.value = failure.message
    messages.value.push({
      role: 'assistant',
      text: '这次请求没有完成：' + failure.message,
      time: new Date().toISOString(),
      meta: { mode: 'ERROR', intent: 'OUT_OF_SCOPE', actionCards: [], toolCalls: [], sources: [] }
    })
  } finally {
    sending.value = false
    await nextTick()
    const list = messageList.value
    const reply = list?.querySelector('.assistant-message:last-child')
    if (reply) list.scrollTop += reply.getBoundingClientRect().top - list.getBoundingClientRect().top - 24
  }
}

async function markResolved(message) {
  if (!activeConversationId.value || message.meta.resolvedMarked) return
  try {
    await api(`/ai/conversations/${activeConversationId.value}/outcome`, {
      method: 'POST',
      body: { outcome: 'SELF_RESOLVED' }
    })
    message.meta.resolvedMarked = true
    await loadConversations()
    flash('已记录为自助解决')
  } catch (failure) {
    error.value = failure.message
  }
}

async function confirmCard(message, card) {
  if (card.busy || card.done || card.cancelled) return
  card.busy = true
  card.error = ''
  try {
    const overrides = {}
    if (card.type === 'SUBMIT_TICKET') {
      Object.assign(overrides, {
        title: card.edit.title,
        description: card.edit.description,
        category: card.edit.category,
        priority: card.edit.priority,
        assetId: card.edit.assetId || null,
        attachmentIds: card.data.attachmentIds || []
      })
    } else if (card.type === 'REVIEW_TICKET') {
      Object.assign(overrides, {
        overallScore: Number(card.edit.overallScore),
        speedScore: Number(card.edit.speedScore),
        qualityScore: Number(card.edit.qualityScore),
        tags: card.edit.tags,
        comment: card.edit.comment
      })
    }
    const result = await api(`/ai/actions/${card.token}/confirm`, { method: 'POST', body: overrides })
    card.done = true
    card.result = result.data
    flash(result.data?.message || '操作已确认')
    await Promise.all([loadConversations(), loadSideInfo(), notifyRefresh()])
  } catch (failure) {
    card.error = failure.message
  } finally {
    card.busy = false
  }
}

async function cancelCard(card) {
  if (card.busy || card.done) return
  card.busy = true
  card.error = ''
  try {
    await api(`/ai/actions/${card.token}/cancel`, { method: 'POST' })
    card.cancelled = true
  } catch (failure) {
    card.error = failure.message
  } finally {
    card.busy = false
  }
}

function toggleReviewTag(card, tag) {
  const tags = card.edit.tags || []
  if (tags.includes(tag)) card.edit.tags = tags.filter((item) => item !== tag)
  else if (tags.length < 6) card.edit.tags = [...tags, tag]
}

function intentTone(intent) {
  return { TROUBLESHOOT: 'teal', TICKET_OPS: 'blue', HYBRID: 'violet', OUT_OF_SCOPE: 'slate' }[intent] || 'slate'
}

function ticketTone(status) {
  return STATUS_COLORS[status] || 'slate'
}

onMounted(async () => {
  await Promise.all([loadConversations(), loadSideInfo()])
})

watch(() => props.visible, visible => {
  if (visible) {
    loadSideInfo()
  } else {
    info.value?.close()
    dragging.value = false
  }
})

onBeforeUnmount(() => {
  clearPreviews()
  if (previewUrl) URL.revokeObjectURL(previewUrl)
})
</script>

<template>
  <div v-show="visible" class="assistant-layout fade-up">
    <Teleport defer to="#history">
      <aside v-show="visible" class="conversation-rail">
      <button class="new-session-btn" :disabled="sending || uploading" @click="resetChat"><PhPlus :size="18"/>新建会话</button>
      <div class="rail-head">历史会话</div>
      <div v-if="loadingConversations" class="loading-row"><span class="spinner dark"></span>加载中</div>
      <div v-else-if="!conversations.length" class="empty-state compact">
        <span>◫</span>
        <p>还没有历史会话</p>
      </div>
      <div v-else class="conversation-list">
        <div v-for="item in conversations" :key="item.conversationId" class="history-item">
          <button class="conversation-item" :class="{ active: item.conversationId === activeConversationId }"
                  :title="[item.title, OUTCOME_LABELS[item.troubleshootOutcome], timeAgo(item.lastActiveAt)].filter(Boolean).join(' · ')"
                  @click="openConversation(item)">
            <PhChatCircle :size="16"/><span>{{ item.title }}</span>
          </button>
          <button class="delete-chat" aria-label="删除会话" @click="deleteConversation(item, $event)"><PhTrash :size="16"/></button>
        </div>
      </div>
    </aside>
    </Teleport>
    <Teleport defer to="#actions">
      <button v-show="visible" class="context-button" aria-label="查看我的设备和工单" @click="info.showModal()"><PhSidebarSimple :size="19"/><span>设备与工单</span></button>
    </Teleport>
    <section class="chat-panel" :class="{ fresh: !messages.length }" @dragover.prevent="dragging = true"
             @dragleave.prevent="!$event.currentTarget.contains($event.relatedTarget) && (dragging = false)" @drop.prevent="onDrop">
      <div
        ref="messageList"
        class="message-list"
        aria-live="polite">
        <div v-if="!messages.length" class="welcome">
          <CoreArt/>
          <h2>你好，{{ session.realName }}<span>。</span>今天需要什么帮助？</h2>
          <p>描述故障或上传截图，我会查找企业知识库，给出排查步骤。</p>
        </div>

        <template v-for="(message, index) in messages" :key="index">
          <div v-if="message.role === 'user'" class="message user-message fade-up">
            <div class="bubble">
              <p class="prewrap">{{ message.text }}</p>
              <div v-if="message.attachment" class="user-attachment">
                <img v-if="message.attachment.preview" :src="message.attachment.preview" alt="上传的故障截图">
                <div>
                  <strong>{{ message.attachment.filename }}</strong>
                  <span v-if="message.attachment.errorCodes?.length">
                    识别到 <code v-for="code in message.attachment.errorCodes" :key="code">{{ code }}</code>
                  </span>
                  <small v-else>{{ message.attachment.status === 'UNAVAILABLE' ? '本地 OCR 暂不可用' : '未识别到错误码' }}</small>
                </div>
              </div>
              <small>{{ timeAgo(message.time) }}</small>
            </div>
            <span class="msg-avatar user">{{ session.realName.slice(0, 1) }}</span>
          </div>

          <div v-else class="message assistant-message fade-up">
            <span class="msg-avatar ai">✦</span>
            <div class="assistant-content">
              <div v-if="message.meta?.intent" class="agent-route">
                <span class="chip" :class="intentTone(message.meta.intent)">
                  {{ INTENT_LABELS[message.meta.intent] || message.meta.intent }}
                </span>
                <span v-if="message.meta.reason" class="route-reason">{{ message.meta.reason }}</span>
                <span v-if="message.meta.mode === 'MODEL'" class="mode-tag">模型推理</span>
                <span v-else-if="message.meta.mode === 'WIKI'" class="mode-tag">知识库降级</span>
                <span v-else-if="message.meta.mode === 'LOCAL'" class="mode-tag">本地工具编排</span>
                <span v-else-if="message.meta.mode === 'BLOCKED'" class="mode-tag danger">安全护栏</span>
              </div>

              <div class="bubble">
                <div class="answer" v-html="markdown.render(message.text)"></div>

                <div v-if="message.meta?.sources?.length" class="sources">
                  <p class="section-label">引用词条</p>
                  <details v-for="source in message.meta.sources" :key="source.articleCode" class="source-card">
                    <summary>
                      <span class="chip teal">{{ source.articleCode }}</span>
                      <strong>{{ source.title }}</strong>
                      <small>v{{ source.currentVersion }}</small>
                    </summary>
                    <div class="source-body prewrap">{{ source.contentMd }}</div>
                  </details>
                </div>

                <details v-if="message.meta?.toolCalls?.length" class="tool-details">
                  <summary>查看 Agent 路由与工具调用明细（{{ message.meta.toolCalls.length }}）</summary>
                  <div class="tool-list">
                    <div v-for="(trace, traceIndex) in message.meta.toolCalls" :key="traceIndex" class="tool-row">
                      <span class="tool-dot" :class="{ failed: !trace.success }"></span>
                      <span class="mono">{{ trace.toolName }}</span>
                      <span class="muted">{{ trace.agentType }}</span>
                      <span class="spacer"></span>
                      <span class="muted">{{ trace.latencyMs }} ms</span>
                      <small>{{ trace.summary }}</small>
                    </div>
                  </div>
                </details>

                <div v-if="message.meta?.actionCards?.length" class="action-cards">
                  <div v-for="card in message.meta.actionCards" :key="card.token" class="action-card" :class="{ done: card.done, cancelled: card.cancelled }">
                    <div class="action-head">
                      <div>
                        <p class="eyebrow">HUMAN-IN-THE-LOOP</p>
                        <h3>{{ card.title }}</h3>
                        <p>{{ card.summary }}</p>
                      </div>
                      <span class="chip" :class="card.done ? 'teal' : 'amber'">{{ card.done ? '已执行' : card.cancelled ? '已取消' : '等待确认' }}</span>
                    </div>

                    <template v-if="card.type === 'SUBMIT_TICKET'">
                      <div class="form-grid compact">
                        <label class="field span-2">
                          <span>报修标题</span>
                          <input v-model.trim="card.edit.title" maxlength="160" :disabled="card.done || card.cancelled">
                        </label>
                        <label class="field span-2">
                          <span>故障描述</span>
                          <textarea v-model.trim="card.edit.description" rows="3" maxlength="4000" :disabled="card.done || card.cancelled"></textarea>
                        </label>
                        <label class="field">
                          <span>故障分类</span>
                          <select v-model="card.edit.category" :disabled="card.done || card.cancelled">
                            <option v-for="category in assetCategories" :key="category" :value="category">{{ categoryLabel(category) }}</option>
                          </select>
                        </label>
                        <label class="field">
                          <span>优先级</span>
                          <select v-model="card.edit.priority" :disabled="card.done || card.cancelled">
                            <option v-for="priority in priorities" :key="priority" :value="priority">{{ PRIORITY_LABELS[priority] }}</option>
                          </select>
                        </label>
                        <label class="field span-2">
                          <span>关联设备</span>
                          <select v-model="card.edit.assetId" :disabled="card.done || card.cancelled">
                            <option :value="null">暂不关联设备</option>
                            <option v-for="asset in card.data.assetOptions || []" :key="asset.id" :value="asset.id">
                              {{ asset.assetNo }} · {{ asset.category }} · {{ asset.model }}
                            </option>
                          </select>
                        </label>
                      </div>
                      <div class="card-context">
                        <span v-if="card.data.attachmentIds?.length" class="chip cyan">自动带入 {{ card.data.attachmentIds.length }} 张截图</span>
                        <span v-if="card.data.aiContextSummary" class="context-note">{{ card.data.aiContextSummary }}</span>
                      </div>
                    </template>

                    <template v-else-if="card.type === 'URGE_TICKET'">
                      <div class="action-summary">
                        <div><span>工单</span><strong>{{ card.data.ticketNo }}</strong></div>
                        <div><span>标题</span><strong>{{ card.data.title }}</strong></div>
                        <div><span>当前状态</span><strong>{{ STATUS_LABELS[card.data.status] || card.data.status }}</strong></div>
                        <div><span>处理人</span><strong>{{ card.data.assigneeName }}</strong></div>
                        <div><span>已催次数</span><strong>{{ card.data.urgeCount }}</strong></div>
                      </div>
                    </template>

                    <template v-else-if="card.type === 'REVIEW_TICKET'">
                      <div class="action-summary">
                        <div><span>工单</span><strong>{{ card.data.ticketNo }}</strong></div>
                        <div><span>标题</span><strong>{{ card.data.title }}</strong></div>
                        <div><span>处理工程师</span><strong>{{ card.data.engineerName }}</strong></div>
                      </div>
                      <div class="rating-grid">
                        <label v-for="item in [{ key: 'overallScore', label: '总体评价' }, { key: 'speedScore', label: '响应速度' }, { key: 'qualityScore', label: '解决质量' }]" :key="item.key" class="rating-row">
                          <span>{{ item.label }}</span>
                          <div class="stars">
                            <button
                              v-for="star in 5"
                              :key="star"
                              type="button"
                              :class="{ on: star <= Number(card.edit[item.key]) }"
                              :disabled="card.done || card.cancelled"
                              @click="card.edit[item.key] = star"
                            >★</button>
                          </div>
                          <strong>{{ card.edit[item.key] }}.0</strong>
                        </label>
                      </div>
                      <div class="tag-picker">
                        <button
                          v-for="tag in reviewTags"
                          :key="tag"
                          type="button"
                          :class="{ active: card.edit.tags?.includes(tag) }"
                          :disabled="card.done || card.cancelled"
                          @click="toggleReviewTag(card, tag)"
                        >{{ tag }}</button>
                      </div>
                      <label class="field">
                        <span>文字评语</span>
                        <textarea v-model.trim="card.edit.comment" rows="2" maxlength="1000" :disabled="card.done || card.cancelled" placeholder="可以补充处理过程中的体验"></textarea>
                      </label>
                    </template>

                    <p v-if="card.error" class="error-banner">{{ card.error }}</p>

                    <div v-if="card.done" class="card-result success-banner">
                      <strong>已执行成功</strong>
                      <span>{{ card.result?.message }}</span>
                      <button v-if="card.result?.ticketNo" class="table-link" type="button" @click="navigate('tickets')">
                        查看工单 {{ card.result.ticketNo }} →
                      </button>
                    </div>
                    <div v-else-if="card.cancelled" class="card-result cancelled-note">已取消，本次不会写入任何业务数据。</div>
                    <div v-else class="action-footer">
                      <span>确认后才执行 · 5 分钟内有效 · 幂等防重</span>
                      <div class="row">
                        <button class="btn secondary small" type="button" :disabled="card.busy" @click="cancelCard(card)">取消</button>
                        <button class="btn small" type="button" :disabled="card.busy" @click="confirmCard(message, card)">
                          {{ card.busy ? '执行中…' : card.type === 'SUBMIT_TICKET' ? '确认提交工单' : card.type === 'URGE_TICKET' ? '确认催单' : '提交评价并关闭' }}
                        </button>
                      </div>
                    </div>
                  </div>
                </div>

                <div v-if="message.meta?.hasTroubleshoot && !message.meta?.actionCards?.length" class="outcome-actions">
                  <button class="btn secondary small" type="button" :disabled="message.meta.resolvedMarked" @click="markResolved(message)">
                    {{ message.meta.resolvedMarked ? '已记录为解决' : '已解决' }}
                  </button>
                  <button class="btn small" type="button" @click="sendMessage('按步骤处理后还是不行，请帮我转报修')">
                    未解决 · 一键转报修
                  </button>
                </div>
              </div>
              <small class="message-time">{{ timeAgo(message.time) }}</small>
            </div>
          </div>
        </template>

        <div v-if="sending" class="message assistant-message">
          <span class="msg-avatar ai">✦</span>
          <div class="typing-bubble"><span></span><span></span><span></span> 正在路由并检索知识库…</div>
        </div>
      </div>

      <div class="composer-wrap">
        <div v-if="upload" class="attachment-preview">
          <div class="image-wrap">
            <img :src="upload.previewUrl" alt="截图预览">
          </div>
          <div class="attachment-info">
            <strong>{{ upload.filename }}</strong>
            <div v-if="upload.errorCodes?.length" class="code-list">
              <span v-for="code in upload.errorCodes" :key="code" class="chip amber">{{ code }}</span>
            </div>
            <span v-else class="muted small">
              {{ upload.status === 'UNAVAILABLE' ? '本地 OCR 暂不可用，请补充文字描述后提交。' : '未识别到错误码，请手动补充故障描述。' }}
            </span>
            <details v-if="upload.text">
              <summary>查看 OCR 识别文字</summary>
              <p class="prewrap small">{{ upload.text }}</p>
            </details>
          </div>
          <button class="close-btn" type="button" :disabled="uploading || sending" @click="removeUpload()">×</button>
        </div>
        <p v-if="uploading" class="uploading-note"><span class="spinner dark"></span>正在本地识别截图…</p>
        <div class="composer">
          <textarea
            v-model="input"
            rows="2"
            maxlength="2000"
            placeholder="描述故障现象，或拖入 / 粘贴报错截图…"
            :disabled="sending"
            @keydown="onKeydown"
            @paste="onPaste"
          ></textarea>
          <div class="composer-actions">
            <button class="attach-btn" type="button" :disabled="uploading || sending" title="上传 PNG / JPEG 截图" @click="chooseFile">
              <PhImage :size="20" /> 上传截图
            </button>
            <input ref="fileInput" class="visually-hidden" type="file" accept="image/png,image/jpeg" @change="onFileChange">
            <span class="composer-hint">Enter 发送 · Shift + Enter 换行</span>
            <button class="btn" aria-label="发送" type="button" :disabled="!ready" @click="sendMessage()">
              <PhArrowUp :size="20" weight="bold"/>
            </button>
          </div>
        </div>
        <p v-if="error" class="error-banner">{{ error }}</p>
        <p class="privacy-note"><PhShieldCheck :size="15"/>本地识别截图，仅将错误码提供给模型</p>
      </div>
      <div v-if="!messages.length" class="quick-prompts">
        <button v-for="(a,i) in quickActions" :key="a.label" :disabled="uploading" @click="sendMessage(quickPrompts[i])">
          <component :is="a.icon" :size="24" weight="duotone" /><PhArrowUpRight :size="16"/>
          <strong>{{ a.label }}</strong><small>{{ a.hint }}</small>
        </button>
      </div>

      <div v-if="dragging" class="drop-overlay">
        <div><strong>松开以上传故障截图</strong><span>PNG / JPEG · 最大 5 MB · 本地 RapidOCR</span></div>
      </div>
    </section>

    <dialog class="info-rail" ref="info" @click.self="info.close()">
      <header><strong>设备与工单</strong><button class="btn ghost" aria-label="关闭" @click="info.close()"><PhX :size="20"/></button></header>
      <section class="card flat mini-card">
        <div class="mini-head">
          <div>
            <p class="eyebrow">MY ASSETS</p>
            <h3>我的设备</h3>
          </div>
          <span class="chip slate">{{ assets.length }}</span>
        </div>
        <div v-if="!assets.length" class="muted small">暂无登记设备</div>
        <div v-for="asset in assets" :key="asset.id" class="asset-mini">
          <div class="asset-avatar"><PhMonitor :size="20"/></div>
          <div class="asset-mini-info">
            <strong>{{ asset.brand }} {{ asset.model }}</strong>
            <small>{{ asset.assetNo }}</small>
            <span v-if="asset.warrantyExpired" class="chip red">维保已过</span>
            <span v-else class="chip teal">在用</span>
          </div>
        </div>
      </section>

      <section class="card flat mini-card">
        <div class="mini-head">
          <div>
            <p class="eyebrow">MY TICKETS</p>
            <h3>进行中的工单</h3>
          </div>
          <span class="chip teal">{{ activeTickets.length }}</span>
        </div>
        <div v-if="!activeTickets.length" class="muted small">当前没有进行中的工单</div>
        <div v-for="ticket in activeTickets" :key="ticket.ticketNo" class="ticket-mini">
          <div class="ticket-mini-top">
            <span class="mono">{{ ticket.ticketNo }}</span>
            <span class="chip" :class="ticketTone(ticket.status)">{{ STATUS_LABELS[ticket.status] || ticket.status }}</span>
          </div>
          <strong>{{ ticket.title }}</strong>
          <small>{{ ticket.assigneeName || '等待分配工程师' }} · {{ PRIORITY_LABELS[ticket.priority] }}</small>
          <div v-if="ticket.resolveRemainingSeconds !== null && ticket.resolveRemainingSeconds !== undefined" class="sla-mini">
            <div class="meter" :class="{ warn: ticket.resolveRemainingSeconds < 3600, danger: ticket.resolveRemainingSeconds <= 0 }">
              <span :style="{ width: Math.max(4, Math.min(100, (ticket.resolveRemainingSeconds / 14400) * 100)) + '%' }"></span>
            </div>
            <span>剩余 {{ compact(ticket.resolveRemainingSeconds) }}</span>
          </div>
          <div v-else class="muted small">SLA 已暂停</div>
        </div>
        <button class="btn secondary small block" type="button" @click="navigate('tickets')">查看全部工单</button>
      </section>

      <section class="ai-note">
        <span>✦</span>
        <div>
          <strong>安全边界</strong>
          <p>写操作均需确认卡片；AI 永不读取他人设备或工单；所有工具调用写入审计。</p>
        </div>
      </section>
    </dialog>
  </div>
</template>

<style scoped>
.assistant-layout { background:#f8f9fe; position:relative; isolation:isolate }
.assistant-layout:before { content:""; z-index:-1; position:absolute; left:25%; right:25%; top:10%; height:32%; background:#e3e5ff; filter:blur(96px); border-radius:50% }
.conversation-rail { width:100%; display:flex; flex-direction:column; margin:24px 0 12px; padding-top:16px; border-top:1px solid var(--line-soft) }
.conversation-rail button,.context-button,.quick-prompts button,.attach-btn { cursor:pointer; border:0; background:transparent; display:flex; align-items:center; gap:8px; font-size:14px; border-radius:10px; color:var(--ink-2) }
.conversation-rail .new-session-btn { background:var(--teal); color:white; padding:12px; justify-content:center; font-weight:600 }
.new-session-btn:hover { background:var(--teal-dark) }
.rail-head { padding:24px 12px 8px; color:var(--muted); font-size:12px }
.conversation-list { overflow-y:auto; scrollbar-width:thin; scrollbar-color:#d9dcec transparent }
.history-item { position:relative }
.conversation-item { width:100%; padding:8px 32px 8px 12px }
.conversation-item span { white-space:nowrap; text-overflow:ellipsis; overflow:hidden; flex:1; text-align:left }
.conversation-item.active,.conversation-item:hover,.context-button:hover,.attach-btn:hover { background:var(--bg); color:var(--teal) }
.conversation-rail .delete-chat { position:absolute; right:4px; top:8px; padding:4px; opacity:0 }
.history-item:hover .delete-chat,.delete-chat:focus-visible { opacity:1 }
.delete-chat:hover { color:var(--red) }
.context-button { font-size:14px; padding:8px 12px }
.chat-panel { height:calc(100dvh - 72px); display:flex; flex-direction:column; padding:0 32px 16px; position:relative }
.chat-panel.fresh { overflow-y:auto; padding:24px 32px 48px }
.message-list { flex:1; padding:24px max(0px, (100% - 840px)/2); overflow-y:auto; scrollbar-width:thin }
.fresh .message-list { margin:auto auto 0; flex:none; overflow:visible; padding:0; width:100% }
.welcome { text-align:center; margin:0 auto 32px }
.welcome svg { margin:auto; max-height:clamp(140px,23vh,256px); width:auto; max-width:100% }
.welcome h2 { font-size:clamp(24px,2.6vw,36px); margin:0 0 8px; font-weight:600; letter-spacing:-.04em }
.welcome h2 span { color:var(--teal) }
.welcome p { font-size:14px; color:var(--muted); margin:0 }
.quick-prompts,.composer-wrap { width:min(100%,840px); margin:0 auto }
.quick-prompts { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:16px; margin:32px auto auto }
.quick-prompts button { position:relative; display:grid; gap:4px; padding:16px; text-align:left; background:#ffffffdb; border:1px solid var(--line); border-radius:16px; transition:transform .5s var(--curve), box-shadow .3s var(--curve) }
.quick-prompts button:hover { transform:translateY(-4px); box-shadow:0 12px 24px #25255b10; border-color:#bdb9ff }
.quick-prompts button svg:first-child { color:var(--teal); margin-bottom:12px }
.quick-prompts button:nth-child(2) svg:first-child { color:#197ce6 }
.quick-prompts button:nth-child(3) svg:first-child { color:#009d8d }
.quick-prompts button:nth-child(4) svg:first-child { color:#db801e }
.quick-prompts button svg:nth-child(2) { position:absolute; right:16px; top:16px; color:#98a0b7 }
.quick-prompts strong { color:var(--ink); font-weight:600 }
.quick-prompts small { color:var(--muted); font-size:12px }
.message { display: flex; gap: 9px; margin-bottom: 18px; align-items: flex-start; }
.message.user-message { justify-content: flex-end; }
.msg-avatar { flex: 0 0 28px; width: 28px; height: 28px; border-radius: 9px; display: grid; place-items: center; font-size: 12px; font-weight: 600; margin-top: 2px; }
.msg-avatar.ai { background: linear-gradient(135deg, #3bc4a5, #11766a); color: #fff; }
.msg-avatar.user { background: #e5efec; color: #315752; }
.bubble { max-width: min(640px, 86%); background: #fff; border: 1px solid var(--line); border-radius: 4px 14px 14px 14px; padding: 12px 14px; box-shadow: 0 5px 16px rgba(16, 63, 58, .035); }
.user-message .bubble { background: #0f6157; color: #f1fcf8; border-color: #0f6157; border-radius: 14px 4px 14px 14px; max-width: min(560px, 84%); }
.bubble p { margin: 0 0 4px; font-size: 12px; line-height: 1.75; }
.bubble > small { display: block; margin-top: 5px; font-size: 12px; color: #91a39f; }
.user-message .bubble > small { color: #a9d3c9; text-align: right; }
.user-attachment { display: flex; align-items: center; gap: 9px; margin-top: 8px; padding: 7px; background: rgba(255,255,255,.12); border-radius: 9px; }
.user-attachment img { width: 68px; height: 50px; object-fit: cover; border-radius: 6px; background: #fff; }
.user-attachment div { display: grid; gap: 2px; min-width: 0; }
.user-attachment strong { font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.user-attachment span, .user-attachment small { font-size: 12px; color: #bfe5dc; }
.user-attachment code { background: rgba(0,0,0,.16); color: #fff; border-radius: 4px; padding: 1px 4px; margin-right: 3px; }
.assistant-content { min-width: 0; max-width: calc(100% - 38px); }
.agent-route { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin: 0 0 6px 2px; }
.route-reason { font-size: 12px; color: var(--muted); }
.mode-tag { font-size: 12px; font-weight: 600; color: #83a19b; border: 1px solid #d3e4e0; border-radius: 5px; padding: 2px 5px; }
.mode-tag.danger { color: #ae3a33; border-color: #efc6c2; background: #fff4f2; }
.sources { margin-top: 12px; display: grid; gap: 5px; }
.section-label { margin: 0 0 4px; font-size: 12px; color: #8ca19d; font-weight: 600; letter-spacing: .1em; text-transform: uppercase; }
.source-card { border: 1px solid #dcebe7; border-radius: 8px; background: #fbfefd; padding: 7px 9px; }
.source-card summary { display: flex; align-items: center; gap: 7px; cursor: pointer; list-style: none; }
.source-card summary::-webkit-details-marker { display: none; }
.source-card summary strong { font-size: 12px; flex: 1; }
.source-card summary small { font-size: 12px; color: var(--muted); }
.source-card .chip { font-size: 12px; padding: 3px 6px; }
.source-body { margin-top: 7px; padding-top: 7px; border-top: 1px dashed #d7e7e2; font-size: 12px; line-height: 1.75; color: var(--ink-2); }
.tool-details { margin-top: 10px; border-top: 1px dashed #d9e8e4; padding-top: 8px; }
.tool-details summary { font-size: 12px; color: var(--muted); cursor: pointer; }
.tool-list { display: grid; gap: 5px; margin-top: 7px; }
.tool-row { display: flex; align-items: center; gap: 6px; padding: 5px 7px; background: var(--bg); border-radius: 6px; font-size: 12px; }
.tool-dot { width: 5px; height: 5px; border-radius: 50%; background: #2fba97; }
.tool-dot.failed { background: #d45b53; }
.tool-row .mono { color: #1d665e; font-size: 12px; }
.tool-row small { color: #7e9792; flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 160px; }

.action-cards { display: grid; gap: 10px; margin-top: 12px; }
.action-card { border: 1px solid var(--line); border-radius: 12px; background: #fafaff; padding: 13px; }
.action-card.done { border-color: #c2e5d5; background: #f2fbf6; }
.action-card.cancelled { opacity: .7; }
.action-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; margin-bottom: 11px; }
.action-head h3 { margin: 0 0 4px; font-size: 14px; }
.action-head p:last-child { margin: 0; font-size: 12px; color: #6a8781; line-height: 1.55; }
.action-head .eyebrow { margin-bottom: 4px; }
.action-head .chip { font-size: 12px; }
.form-grid.compact { gap: 8px; }
.form-grid.compact .field > span { font-size: 12px; }
.form-grid.compact input, .form-grid.compact select, .form-grid.compact textarea { padding: 7px 9px; font-size: 12px; border-radius: 8px; }
.card-context { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; margin-top: 8px; }
.context-note { font-size: 12px; color: #7a9590; line-height: 1.5; flex: 1; min-width: 180px; }
.action-summary { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 7px; margin-bottom: 8px; }
.action-summary div { display: grid; gap: 2px; background: #fff; border: 1px solid #e1eeea; border-radius: 8px; padding: 7px 9px; }
.action-summary span { font-size: 12px; color: #8ba09c; }
.action-summary strong { font-size: 12px; color: #254845; }
.rating-grid { display: grid; gap: 5px; margin-bottom: 8px; }
.rating-row { display: flex; align-items: center; gap: 9px; font-size: 12px; color: #47645f; }
.rating-row > span { width: 58px; }
.rating-row strong { width: 26px; text-align: right; color: #a66d0e; }
.stars { display: flex; gap: 2px; }
.stars button { border: 0; background: transparent; padding: 0 1px; font-size: 17px; color: #d7e3e0; cursor: pointer; line-height: 1; }
.stars button.on { color: #eba623; }
.tag-picker { display: flex; flex-wrap: wrap; gap: 5px; margin-bottom: 9px; }
.tag-picker button { border: 1px solid #cfe3de; background: #fff; color: #54736e; border-radius: 999px; padding: 4px 9px; font-size: 12px; cursor: pointer; }
.tag-picker button.active { border-color: #3aaa95; background: #dff6f0; color: #0e6b5e; font-weight: 600; }
.card-result { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-top: 10px; margin-bottom: 0; padding: 9px 10px; font-size: 12px; }
.card-result strong { font-size: 12px; }
.cancelled-note { margin-top: 10px; padding: 8px 10px; border-radius: 8px; background: #eef3f2; color: #718984; font-size: 12px; }
.action-footer { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-top: 11px; padding-top: 9px; border-top: 1px dashed #d3e6e1; }
.action-footer > span { font-size: 12px; color: #8da39f; }
.outcome-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 12px; padding-top: 10px; border-top: 1px dashed #dbe9e5; }
.outcome-actions .btn { font-size: 12px; padding: 6px 9px; }
.message-time { display: block; margin: 4px 0 0 2px; font-size: 12px; color: #9aada9; }
.typing-bubble { display: flex; align-items: center; gap: 4px; padding: 10px 12px; background: #fff; border: 1px solid var(--line); border-radius: 4px 12px 12px 12px; color: #75928d; font-size: 12px; }
.typing-bubble span { width: 5px; height: 5px; border-radius: 50%; background: #62bca9; animation: blink 1.2s infinite; }
.typing-bubble span:nth-child(2) { animation-delay: .15s; }
.typing-bubble span:nth-child(3) { animation-delay: .3s; }
@keyframes blink { 0%, 70%, 100% { opacity: .25; } 35% { opacity: 1; } }

.composer { background:white; border:1px solid #c3c2fe; padding:16px; border-radius:20px; box-shadow:0 0 0 4px #e4e4ff75,0 16px 40px #5340b912; transition:box-shadow .3s var(--curve) }
.composer:focus-within { border-color:#7c70ff; box-shadow:0 0 0 4px #dcd9ffad,0 16px 40px #5340b920 }
.composer textarea { padding:4px; border:0; box-shadow:none; resize:none; font-size:16px; height:64px }
.composer-actions { display:flex; align-items:center; gap:16px }
.attach-btn { padding:8px 12px; background:#f5f6fa; font-size:14px }
.composer .btn { width:40px; height:40px; border-radius:12px; padding:0 }
.composer .btn:disabled { opacity:.6 }
.composer-hint { margin-left:auto; color:var(--muted); font-size:12px }
.privacy-note { margin:16px 0 0; display:flex; justify-content:center; align-items:center; gap:4px; font-size:12px; color:var(--muted) }
.attachment-preview { margin:8px 0; max-height:28vh; overflow:auto }
.visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
.attachment-preview { display: flex; align-items: flex-start; gap: 10px; padding: 9px; border-radius: 11px; background: #f2faf8; border: 1px solid #d5ebe5; margin-bottom: 9px; }
.image-wrap { flex: 0 0 80px; }
.attachment-preview img { display: block; width: 80px; height: 58px; object-fit: cover; border-radius: 7px; background: #fff; border: 1px solid #d8e7e3; }
.attachment-info { display: grid; gap: 5px; min-width: 0; flex: 1; }
.attachment-info strong { font-size: 12px; overflow-wrap: anywhere; }
.attachment-info details { font-size: 12px; color: #5e7e78; }
.attachment-info details summary { cursor: pointer; }
.attachment-info details p { margin: 6px 0 0; }
.code-list { display: flex; flex-wrap: wrap; gap: 4px; }
.uploading-note { display: flex; align-items: center; gap: 7px; margin: 0 0 8px; font-size: 12px; color: #5f7f79; }
.drop-overlay { position: absolute; inset: 0; z-index: 5; border-radius: inherit; background: rgba(9, 53, 50, .76); backdrop-filter: blur(3px); display: grid; place-items: center; color: #dff8f2; text-align: center; pointer-events: none; }
.drop-overlay div { display: grid; gap: 6px; }
.drop-overlay strong { font-size: 20px; }
.drop-overlay span { font-size: 12px; color: #a6d9cf; }

.info-rail { width:min(380px,100%); margin:0 0 0 auto; height:100dvh; max-height:none; border:none; padding:16px; background:var(--bg); color:var(--ink) }
.info-rail::backdrop { background:#171b3638 }
.info-rail header { display:flex; justify-content:space-between; align-items:center; padding:8px }
.info-rail section { margin-bottom:16px }
.mini-card { padding: 15px; }
.mini-head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 11px; }
.mini-head h3 { margin: 0; font-size: 14px; }
.mini-head .eyebrow { margin-bottom: 3px; font-size: 12px; }
.mini-card > .muted { font-size: 12px; }
.asset-mini { display: flex; align-items: flex-start; gap: 9px; padding: 9px 0; border-top: 1px solid var(--line-soft); }
.asset-avatar { width: 31px; height: 31px; display: grid; place-items: center; border-radius: 9px; background: #e7f4f1; color: #2d8d7e; font-size: 15px; }
.asset-mini-info { display: grid; gap: 2px; min-width: 0; }
.asset-mini-info strong { font-size: 12px; }
.asset-mini-info small { font-size: 12px; color: var(--muted); }
.asset-mini-info .chip { width: fit-content; font-size: 12px; padding: 2px 6px; margin-top: 2px; }
.ticket-mini { display: grid; gap: 4px; padding: 10px 0; border-top: 1px solid var(--line-soft); }
.ticket-mini-top { display: flex; justify-content: space-between; align-items: center; gap: 6px; }
.ticket-mini-top .mono { color: #76908b; font-size: 12px; }
.ticket-mini-top .chip { font-size: 12px; padding: 2px 6px; }
.ticket-mini strong { font-size: 12px; line-height: 1.5; }
.ticket-mini small { font-size: 12px; color: #829994; }
.sla-mini { display: grid; gap: 4px; font-size: 12px; color: #75918c; }
.sla-mini .meter { height: 4px; }
.mini-card .btn.block { margin-top: 9px; }
.ai-note { display: flex; gap: 9px; padding: 13px; border-radius: 13px; background: linear-gradient(135deg, #0d3b3e, #0e514a); color: #cfeae4; }
.ai-note > span { color: #74e1c8; font-size: 17px; }
.ai-note strong { display: block; margin-bottom: 3px; font-size: 12px; color: #effcf9; }
.ai-note p { margin: 0; font-size: 12px; line-height: 1.6; color: #9fc7c0; }

.msg-avatar.ai,.user-message .bubble { background:var(--teal); border-color:var(--teal) }
.user-message .bubble > small { color:#dddfff }
.assistant-message .bubble { max-width:100%; overflow-wrap:anywhere; padding:16px; border-color:var(--line) }
.answer { font-size:14px; line-height:1.8 }
.answer :deep(pre) { white-space:pre-wrap; background:#f5f5fb; padding:12px; border-radius:8px }
.answer :deep(p:last-child) { margin-bottom:0 }
.answer :deep(table) { display:block; overflow-x:auto }
.mode-tag { color:var(--teal); background:var(--teal-soft); border:none; font-size:12px }
@media(max-width:960px) {
  .chat-panel { height:calc(100dvh - 64px) }
  .conversation-rail .delete-chat { opacity:1 }
}
@media(max-width:700px) {
  .chat-panel,.chat-panel.fresh { padding:12px 16px 24px }
  .quick-prompts { grid-template-columns:1fr 1fr; gap:8px; margin-top:24px }
  .quick-prompts button { padding:12px }
  .quick-prompts button svg:first-child { margin-bottom:4px }
  .context-button span,.composer-hint { display:none }
  .composer .btn { margin-left:auto }
  .welcome { margin-bottom:24px }
  .welcome h2 { font-size:20px }
  .welcome p { font-size:12px; text-wrap:balance }
  .welcome svg { max-height:140px }
  .action-footer,.tool-row { flex-wrap:wrap }
  .msg-avatar,.route-reason { display:none }
  .assistant-content { max-width:100%; width:100% }
  .tool-row small { flex-basis:100% }
}
</style>
