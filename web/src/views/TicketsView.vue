<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { api } from '../api'
import {
  CATEGORY_LABELS, PRIORITY_COLORS, PRIORITY_LABELS, SLA_LABELS, STATUS_COLORS, STATUS_LABELS,
  categoryLabel, compact, dateTime, duration, percent
} from '../format'

import { PhTray, PhWrench, PhChecks, PhArchive } from '@phosphor-icons/vue'

const props = defineProps({ session: { type: Object, required: true } })
const notifyRefresh = inject('notifyRefresh', () => {})
const flash = inject('flash', () => {})

const tickets = ref([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const status = ref('')
const priority = ref('')
const query = ref('')
const assets = ref([])
const engineers = ref([])
const showCreate = ref(false)
const createForm = ref({ title: '', description: '', category: 'GENERAL', priority: 'P3', assetId: null })
const selectedNo = ref(null)
const detail = ref(null)
const detailLoading = ref(false)
const panel = ref(null)
const replyText = ref('')
const waitingText = ref('')
const resolveForm = ref({ rootCause: '', steps: '', kcs: true })
const transferForm = ref({ engineerId: null, reason: '' })
const assignForm = ref({ engineerId: null })
const reopenText = ref('')
const reviewForm = ref({ overallScore: 5, speedScore: 5, qualityScore: 5, tags: [], comment: '' })
const reviewTags = ['响应神速', '一次根治', '沟通耐心', '定位精准', '讲解清楚']
const categories = ['GENERAL', 'NETWORK', 'SOFTWARE', 'HARDWARE', 'PRINT', 'ACCOUNT', 'SECURITY']
const priorities = ['P1', 'P2', 'P3', 'P4']
const statusTabs = [
  { key: '', label: '全部' },
  { key: 'PENDING_ASSIGN', label: '抢单池' },
  { key: 'ASSIGNED', label: '已派单' },
  { key: 'IN_PROGRESS', label: '处理中' },
  { key: 'WAITING_USER', label: '待补充' },
  { key: 'RESOLVED', label: '待验收' },
  { key: 'CLOSED', label: '已关闭' }
]
const eventLabels = {
  CREATED: '提交工单', ASSIGNED: '智能派单', REASSIGNED: '主管改派', CLAIMED: '领取工单', STARTED: '开始处理',
  WAITING_USER: '挂起待补充', USER_REPLY: '员工补充信息', RESUMED: '恢复处理', TRANSFERRED: '转派',
  RESOLVED: '提交处理结果', CLOSED: '验收关闭', REOPENED: '重新打开', REVIEWED: '评价关闭', URGED: '催办',
  CANCELLED: '取消工单'
}
const flowSteps = ['PENDING_ASSIGN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED']
const flowLabels = { PENDING_ASSIGN: '待派单', ASSIGNED: '已派单', IN_PROGRESS: '处理中', RESOLVED: '待验收', CLOSED: '已关闭' }

const selectedTicket = computed(() => detail.value?.ticket || null)
const isEmployee = computed(() => props.session.role === 'EMPLOYEE')
const isEngineer = computed(() => props.session.role === 'ENGINEER')
const isSupervisor = computed(() => props.session.role === 'SUPERVISOR')
const isAssignee = computed(() => isEngineer.value && selectedTicket.value?.assigneeId === props.session.userId)
const allTickets = ref([])
const counts = computed(() => ({
  pool: allTickets.value.filter((item) => item.status === 'PENDING_ASSIGN').length,
  active: allTickets.value.filter((item) => ['ASSIGNED', 'IN_PROGRESS', 'WAITING_USER'].includes(item.status)).length,
  resolved: allTickets.value.filter((item) => item.status === 'RESOLVED').length,
  closed: allTickets.value.filter((item) => item.status === 'CLOSED').length
}))
const activeFlowIndex = computed(() => {
  const ticket = selectedTicket.value
  if (!ticket) return -1
  if (ticket.status === 'WAITING_USER') return 2
  if (ticket.status === 'CANCELLED') return -1
  return flowSteps.indexOf(ticket.status)
})
const existingReviewTags = computed(() => {
  try {
    return detail.value?.review?.tagsJson ? JSON.parse(detail.value.review.tagsJson) : []
  } catch {
    return []
  }
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams()
    if (status.value) params.set('status', status.value)
    if (priority.value) params.set('priority', priority.value)
    if (query.value.trim()) params.set('q', query.value.trim())
    const suffix = params.toString()
    const [rows, totals] = await Promise.all([api('/tickets' + (suffix ? '?' + suffix : '')), suffix ? api('/tickets') : null])
    tickets.value = rows
    allTickets.value = totals || rows
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

async function loadDirectory() {
  try {
    engineers.value = await api('/engineers')
  } catch { engineers.value = [] }
  if (isEmployee.value) {
    try { assets.value = await api('/assets') } catch { assets.value = [] }
  }
}

function setStatus(value) {
  status.value = value
  load()
}

async function openTicket(no) {
  selectedNo.value = no
  detailLoading.value = true
  error.value = ''
  panel.value = null
  try {
    detail.value = await api('/tickets/' + encodeURIComponent(no))
    resetForms()
  } catch (failure) {
    error.value = failure.message
  } finally {
    detailLoading.value = false
  }
}

function closeDetail() {
  selectedNo.value = null
  detail.value = null
  panel.value = null
}

function resetForms() {
  replyText.value = ''
  waitingText.value = ''
  resolveForm.value = { rootCause: '', steps: '', kcs: true }
  transferForm.value = { engineerId: null, reason: '' }
  assignForm.value = { engineerId: selectedTicket.value?.assigneeId || null }
  reopenText.value = ''
  reviewForm.value = { overallScore: 5, speedScore: 5, qualityScore: 5, tags: [], comment: '' }
}

function openPanel(name) {
  panel.value = panel.value === name ? null : name
  error.value = ''
}

async function refresh() {
  await Promise.all([load(), selectedNo.value ? openTicket(selectedNo.value).then(() => ({})) : Promise.resolve()])
  await notifyRefresh()
}

async function run(action, message) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await action()
    if (message) flash(message)
    await load()
    if (selectedNo.value) {
      detail.value = await api('/tickets/' + encodeURIComponent(selectedNo.value))
      resetForms()
      panel.value = null
    }
    await notifyRefresh()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

function createTicket() {
  return run(async () => {
    const no = await api('/tickets', {
      method: 'POST',
      body: {
        title: createForm.value.title.trim(),
        description: createForm.value.description.trim(),
        category: createForm.value.category,
        priority: createForm.value.priority,
        assetId: createForm.value.assetId || null
      }
    })
    createForm.value = { title: '', description: '', category: 'GENERAL', priority: 'P3', assetId: null }
    showCreate.value = false
    selectedNo.value = no
    detail.value = await api('/tickets/' + encodeURIComponent(no))
    panel.value = null
  }, '工单已提交')
}

function claim() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/claim`, { method: 'POST' }), '工单已领取，请开始处理')
}
function start() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/start`, { method: 'POST' }), '已开始处理')
}
function urge() {
  return run(async () => {
    const result = await api(`/tickets/${encodeURIComponent(selectedNo.value)}/urge`, { method: 'POST' })
    flash(result.message)
  })
}
function submitWaiting() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/waiting`, { method: 'POST', body: { content: waitingText.value.trim() } }), '工单已挂起，等待员工补充')
}
function submitReply() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/reply`, { method: 'POST', body: { content: replyText.value.trim() } }), '补充信息已发送')
}
function resume() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/resume`, { method: 'POST' }), '已恢复处理')
}
function submitResolve() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/resolve`, {
    method: 'POST',
    body: { rootCause: resolveForm.value.rootCause.trim(), steps: resolveForm.value.steps.trim(), kcs: resolveForm.value.kcs }
  }), resolveForm.value.kcs ? '已提交处理结果，KCS 草稿正在后台生成' : '已提交处理结果')
}
function submitTransfer() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/transfer`, {
    method: 'POST',
    body: { engineerId: transferForm.value.engineerId || null, reason: transferForm.value.reason.trim() }
  }), '转派完成')
}
function submitAssign() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/assign`, {
    method: 'POST',
    body: { engineerId: assignForm.value.engineerId }
  }), '已指派工程师')
}
function closeTicket() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/close`, { method: 'POST' }), '工单已验收关闭')
}
function cancelTicket() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/cancel`, { method: 'POST' }), '工单已取消')
}
function submitReopen() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/reopen`, {
    method: 'POST',
    body: { content: reopenText.value.trim() }
  }), '工单已重新打开并退回工程师')
}
function submitReview() {
  return run(() => api(`/tickets/${encodeURIComponent(selectedNo.value)}/review`, {
    method: 'POST',
    body: {
      overallScore: Number(reviewForm.value.overallScore),
      speedScore: Number(reviewForm.value.speedScore),
      qualityScore: Number(reviewForm.value.qualityScore),
      tags: reviewForm.value.tags,
      comment: reviewForm.value.comment.trim()
    }
  }), '评价已提交，工单已关闭')
}

function toggleReviewTag(tag) {
  if (reviewForm.value.tags.includes(tag)) reviewForm.value.tags = reviewForm.value.tags.filter((item) => item !== tag)
  else if (reviewForm.value.tags.length < 6) reviewForm.value.tags = [...reviewForm.value.tags, tag]
}

function slaText(ticket) {
  if (!ticket) return '—'
  if (['CLOSED', 'CANCELLED'].includes(ticket.status)) return '—'
  if (ticket.status === 'RESOLVED') return '待验收 · SLA 已暂停'
  if (ticket.slaPausedAt || ticket.status === 'WAITING_USER') return 'SLA 已暂停'
  if (ticket.resolveRemainingSeconds !== null && ticket.resolveRemainingSeconds !== undefined) {
    return `解决 ${compact(ticket.resolveRemainingSeconds)}`
  }
  if (ticket.responseRemainingSeconds !== null && ticket.responseRemainingSeconds !== undefined) {
    return `响应 ${compact(ticket.responseRemainingSeconds)}`
  }
  return '—'
}
function slaDanger(ticket) {
  if (!ticket) return false
  const value = ticket.resolveRemainingSeconds ?? ticket.responseRemainingSeconds
  return value !== null && value !== undefined && value <= 900
}
function categoryLabelSafe(value) {
  return CATEGORY_LABELS[value] || value
}
function safePercent(value) {
  return percent(value, 0)
}

onMounted(async () => {
  await Promise.all([load(), loadDirectory()])
})
</script>

<template>
  <div class="tickets-page fade-up">
    <div class="summary-row">
      <div class="summary-card">
        <span class="summary-icon amber"><PhTray :size="24" weight="duotone"/></span>
        <div><strong>{{ counts.pool }}</strong><span>等待派单 / 抢单池</span></div>
      </div>
      <div class="summary-card">
        <span class="summary-icon teal"><PhWrench :size="24" weight="duotone"/></span>
        <div><strong>{{ counts.active }}</strong><span>已派单及处理中</span></div>
      </div>
      <div class="summary-card">
        <span class="summary-icon blue"><PhChecks :size="24" weight="duotone"/></span>
        <div><strong>{{ counts.resolved }}</strong><span>待员工验收</span></div>
      </div>
      <div class="summary-card">
        <span class="summary-icon slate"><PhArchive :size="24" weight="duotone"/></span>
        <div><strong>{{ counts.closed }}</strong><span>历史已关闭</span></div>
      </div>
    </div>

    <div class="card list-card">
      <div class="list-head">
        <div>
          <h2>{{ isSupervisor ? '全部工单' : isEngineer ? '我的工单与抢单池' : '我的报修工单' }}</h2>
          <p>{{ isEmployee ? '提交报修、补充信息、催单与验收评价' : isEngineer ? '领取抢单池工单，或继续处理已派给你的工单' : '查看全部工单状态、SLA 与处理进展' }}</p>
        </div>
        <button v-if="isEmployee" class="btn" type="button" @click="showCreate = true">
          <span>＋</span> 提交报修
        </button>
      </div>

      <div class="filter-row">
        <div class="search-box">
          <input v-model.trim="query" placeholder="搜索工单编号、标题或描述" @keyup.enter="load">
        </div>
        <select v-model="priority" aria-label="优先级筛选" @change="load">
          <option value="">全部优先级</option>
          <option v-for="item in priorities" :key="item" :value="item">{{ PRIORITY_LABELS[item] }}</option>
        </select>
        <button class="btn secondary small" type="button" :disabled="loading" @click="load">搜索</button>
      </div>

      <div class="tabs">
        <button
          v-for="tab in statusTabs"
          :key="tab.key"
          type="button"
          :class="{ active: status === tab.key }"
          @click="setStatus(tab.key)"
        >
          {{ tab.label }} <span>{{ tab.key ? allTickets.filter(t => t.status === tab.key).length : allTickets.length }}</span>
        </button>
      </div>

      <p v-if="error" class="error-banner">{{ error }}</p>
      <div v-if="loading" class="loading-row"><span class="spinner dark"></span>正在加载工单…</div>
      <div v-else-if="!tickets.length" class="empty-state">
        <span>◫</span>
        <p>当前筛选条件下没有工单</p>
        <small>{{ isEmployee ? '点击右上角「提交报修」创建第一张工单。' : '新的报修工单会显示在这里。' }}</small>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>工单</th>
              <th>分类 / 优先级</th>
              <th>状态</th>
              <th>报修人</th>
              <th>处理工程师</th>
              <th>SLA</th>
              <th>更新时间</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="ticket in tickets" :key="ticket.ticketNo" class="clickable-row" @click="openTicket(ticket.ticketNo)">
              <td>
                <div class="cell-main">
                  <button class="table-link" type="button" @click.stop="openTicket(ticket.ticketNo)">{{ ticket.title }}</button>
                  <small class="mono">{{ ticket.ticketNo }} <template v-if="ticket.assetNo"> · {{ ticket.assetNo }}</template></small>
                </div>
              </td>
              <td>
                <div class="row wrap">
                  <span class="chip slate">{{ categoryLabelSafe(ticket.category) }}</span>
                  <span class="chip" :class="PRIORITY_COLORS[ticket.priority]">{{ ticket.priority }}</span>
                </div>
              </td>
              <td>
                <span class="chip" :class="STATUS_COLORS[ticket.status]">{{ STATUS_LABELS[ticket.status] || ticket.status }}</span>
                <div v-if="ticket.escalated" class="escalated">已升级主管</div>
              </td>
              <td>{{ ticket.requesterName }}</td>
              <td>{{ ticket.assigneeName || '—' }}</td>
              <td>
                <span class="sla-text" :class="{ danger: slaDanger(ticket) }">{{ slaText(ticket) }}</span>
                <small v-if="ticket.reopenCount" class="reopen-note">返工 {{ ticket.reopenCount }} 次</small>
              </td>
              <td class="muted nowrap">{{ dateTime(ticket.updatedAt || ticket.createdAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- create modal -->
    <transition name="fade">
      <div v-if="showCreate" class="modal-backdrop center" @click.self="showCreate = false">
        <section class="modal-panel">
          <header class="modal-head">
            <div>
              <p class="eyebrow">NEW TICKET</p>
              <h2>提交报修工单</h2>
              <p>优先在 IT侠助手中描述问题，可获得 AI 预诊与截图带入。</p>
            </div>
            <button class="close-btn" type="button" @click="showCreate = false">×</button>
          </header>
          <form class="modal-body" @submit.prevent="createTicket">
            <label class="field">
              <span>故障标题</span>
              <input v-model.trim="createForm.title" maxlength="160" required placeholder="例如：公司 VPN 无法连接">
            </label>
            <label class="field">
              <span>故障描述</span>
              <textarea v-model.trim="createForm.description" rows="4" maxlength="4000" required placeholder="描述现象、出现时间以及已经尝试过的步骤"></textarea>
            </label>
            <div class="form-grid">
              <label class="field">
                <span>故障分类</span>
                <select v-model="createForm.category">
                  <option v-for="category in categories" :key="category" :value="category">{{ categoryLabel(category) }}</option>
                </select>
              </label>
              <label class="field">
                <span>优先级</span>
                <select v-model="createForm.priority">
                  <option v-for="item in priorities" :key="item" :value="item">{{ PRIORITY_LABELS[item] }}</option>
                </select>
              </label>
              <label class="field span-2">
                <span>关联设备</span>
                <select v-model="createForm.assetId">
                  <option :value="null">暂不关联设备</option>
                  <option v-for="asset in assets" :key="asset.id" :value="asset.id">
                    {{ asset.assetNo }} · {{ asset.brand }} {{ asset.model }}
                  </option>
                </select>
              </label>
            </div>
            <div class="form-actions">
              <button class="btn secondary" type="button" @click="showCreate = false">取消</button>
              <button class="btn" :disabled="busy || !createForm.title.trim() || !createForm.description.trim()">
                {{ busy ? '提交中…' : '提交工单' }}
              </button>
            </div>
          </form>
        </section>
      </div>
    </transition>

    <!-- detail drawer -->
    <transition name="slide">
      <div v-if="selectedNo" class="modal-backdrop" @click.self="closeDetail">
        <section class="modal-panel detail-drawer">
          <header class="modal-head">
            <div>
              <p class="eyebrow">TICKET DETAIL</p>
              <h2>{{ selectedTicket?.title || '工单详情' }}</h2>
              <p class="mono">{{ selectedNo }}</p>
            </div>
            <button class="close-btn" type="button" @click="closeDetail">×</button>
          </header>
          <div class="modal-body">
            <div v-if="detailLoading" class="loading-row"><span class="spinner dark"></span>正在加载工单…</div>
            <template v-else-if="detail">
              <p v-if="error" class="error-banner">{{ error }}</p>

              <section class="detail-hero">
                <div class="detail-hero-top">
                  <div class="row wrap">
                    <span class="chip" :class="STATUS_COLORS[selectedTicket.status]">{{ STATUS_LABELS[selectedTicket.status] || selectedTicket.status }}</span>
                    <span class="chip" :class="PRIORITY_COLORS[selectedTicket.priority]">{{ PRIORITY_LABELS[selectedTicket.priority] }}</span>
                    <span class="chip slate">{{ categoryLabelSafe(selectedTicket.category) }}</span>
                    <span v-if="selectedTicket.escalated" class="chip red">催单升级</span>
                    <span v-if="selectedTicket.reopenCount" class="chip amber">返工 {{ selectedTicket.reopenCount }} 次</span>
                  </div>
                  <span class="detail-created">{{ dateTime(selectedTicket.createdAt) }}</span>
                </div>
                <p class="detail-desc prewrap">{{ detail.description }}</p>
                <div class="detail-meta">
                  <div><span>报修人</span><strong>{{ selectedTicket.requesterName }}</strong></div>
                  <div><span>处理工程师</span><strong>{{ selectedTicket.assigneeName || '等待分配' }}</strong></div>
                  <div><span>来源渠道</span><strong>{{ selectedTicket.sourceChannel }}</strong></div>
                  <div><span>催单 / 返工</span><strong>{{ selectedTicket.urgeCount }} / {{ selectedTicket.reopenCount }}</strong></div>
                </div>
              </section>

              <section v-if="selectedTicket.status !== 'CANCELLED'" class="flow-card">
                <div class="flow">
                  <div v-for="(step, index) in flowSteps" :key="step" class="flow-step" :class="{ done: index <= activeFlowIndex, current: index === activeFlowIndex }">
                    <span class="flow-dot">{{ index < activeFlowIndex ? '✓' : index + 1 }}</span>
                    <span>{{ flowLabels[step] }}</span>
                  </div>
                </div>
                <div v-if="selectedTicket.status === 'WAITING_USER'" class="waiting-banner">
                  当前挂起等待员工补充信息，解决 SLA 已暂停计时。
                </div>
              </section>

              <section class="sla-grid">
                <div class="sla-card" :class="selectedTicket.responseSlaStatus?.toLowerCase()">
                  <div class="sla-head"><span>响应 SLA</span><span class="chip" :class="selectedTicket.responseSlaStatus === 'BREACHED' ? 'red' : selectedTicket.responseSlaStatus === 'MET' ? 'teal' : selectedTicket.responseSlaStatus === 'WARNING' ? 'amber' : 'slate'">{{ SLA_LABELS[selectedTicket.responseSlaStatus] || selectedTicket.responseSlaStatus }}</span></div>
                  <strong>{{ selectedTicket.responseSlaMet === true ? '已达标' : selectedTicket.responseSlaMet === false ? '已违约' : selectedTicket.responseRemainingSeconds !== null ? compact(selectedTicket.responseRemainingSeconds) : '等待响应' }}</strong>
                  <small>截止 {{ dateTime(selectedTicket.responseDeadline) }}</small>
                </div>
                <div class="sla-card" :class="selectedTicket.resolveSlaStatus?.toLowerCase()">
                  <div class="sla-head"><span>解决 SLA</span><span class="chip" :class="selectedTicket.resolveSlaStatus === 'BREACHED' ? 'red' : selectedTicket.resolveSlaStatus === 'MET' ? 'teal' : selectedTicket.resolveSlaStatus === 'WARNING' ? 'amber' : 'slate'">{{ SLA_LABELS[selectedTicket.resolveSlaStatus] || selectedTicket.resolveSlaStatus }}</span></div>
                  <strong>{{ selectedTicket.resolveSlaMet === true ? '已达标' : selectedTicket.resolveSlaMet === false ? '已违约' : selectedTicket.resolveRemainingSeconds !== null ? compact(selectedTicket.resolveRemainingSeconds) : selectedTicket.slaPausedAt ? '已暂停' : '—' }}</strong>
                  <small>截止 {{ dateTime(selectedTicket.resolveDeadline) }} · 累计暂停 {{ duration(selectedTicket.totalPausedSeconds) }}</small>
                </div>
              </section>

              <section v-if="detail.aiContextSummary" class="ai-context">
                <div class="ai-context-title"><span>✦</span> AI 预诊现场摘要</div>
                <p class="prewrap">{{ detail.aiContextSummary }}</p>
              </section>

              <section v-if="selectedTicket.assetNo" class="card flat inner-card">
                <div class="card-head">
                  <div>
                    <p class="eyebrow">RELATED ASSET</p>
                    <h3>{{ selectedTicket.assetNo }} · {{ selectedTicket.assetModel }}</h3>
                  </div>
                  <span v-if="detail.assetWarrantyExpired" class="chip red">维保已过期</span>
                  <span v-else class="chip teal">维保有效</span>
                </div>
                <dl class="kv">
                  <dt>序列号</dt><dd>{{ detail.assetSn || '—' }}</dd>
                  <dt>位置</dt><dd>{{ detail.assetLocation || '—' }}</dd>
                  <dt>设备状态</dt><dd>{{ detail.assetStatus }}</dd>
                  <dt>维保到期</dt><dd>{{ detail.assetWarrantyExpireDate || '—' }}</dd>
                </dl>
              </section>

              <section v-if="detail.attachments?.length" class="card flat inner-card">
                <div class="card-head"><div><p class="eyebrow">ATTACHMENTS</p><h3>随单截图</h3></div></div>
                <div class="attachment-list">
                  <div v-for="attachment in detail.attachments" :key="attachment.id" class="attachment-row">
                    <span class="attachment-icon">▧</span>
                    <div>
                      <strong>{{ attachment.fileName }}</strong>
                      <small>{{ Math.round(attachment.fileSize / 1024) }} KB · {{ dateTime(attachment.createdAt) }}</small>
                      <p v-if="attachment.ocrText" class="prewrap">{{ attachment.ocrText }}</p>
                    </div>
                  </div>
                </div>
              </section>

              <section v-if="detail.resolutionSteps" class="card flat inner-card resolution-card">
                <div class="card-head"><div><p class="eyebrow">RESOLUTION</p><h3>处理结果</h3></div></div>
                <dl class="kv">
                  <dt>根因</dt><dd>{{ detail.resolutionRootCause || '—' }}</dd>
                  <dt>解决步骤</dt><dd class="prewrap">{{ detail.resolutionSteps }}</dd>
                </dl>
              </section>

              <section v-if="detail.review" class="card flat inner-card review-card">
                <div class="card-head">
                  <div><p class="eyebrow">REVIEW</p><h3>员工评价</h3></div>
                  <span class="rating-big">{{ detail.review.overallScore }}.0 <small>/ 5</small></span>
                </div>
                <div class="score-row">
                  <span>响应速度 <strong>{{ detail.review.speedScore }}</strong></span>
                  <span>解决质量 <strong>{{ detail.review.qualityScore }}</strong></span>
                  <span v-for="tag in existingReviewTags" :key="tag" class="chip teal">{{ tag }}</span>
                </div>
                <p v-if="detail.review.comment" class="review-comment prewrap">{{ detail.review.comment }}</p>
              </section>

              <!-- action bar -->
              <section class="action-section">
                <div class="action-title">
                  <h3>可执行操作</h3>
                  <span class="muted small">状态流转与 SLA 由服务端强制校验</span>
                </div>

                <div v-if="isEmployee" class="detail-actions">
                  <template v-if="['PENDING_ASSIGN', 'ASSIGNED', 'IN_PROGRESS'].includes(selectedTicket.status)">
                    <button class="btn secondary small" type="button" :disabled="busy" @click="urge">催单</button>
                    <button v-if="['PENDING_ASSIGN', 'ASSIGNED'].includes(selectedTicket.status)" class="btn danger small" type="button" :disabled="busy" @click="cancelTicket">取消报修</button>
                  </template>
                  <button v-if="selectedTicket.status === 'WAITING_USER'" class="btn small" type="button" @click="openPanel('reply')">补充信息</button>
                  <template v-if="selectedTicket.status === 'RESOLVED'">
                    <button class="btn small" type="button" @click="openPanel('review')">验收并评价</button>
                    <button class="btn secondary small" type="button" :disabled="busy" @click="closeTicket">直接验收关闭</button>
                    <button class="btn secondary small" type="button" @click="openPanel('reopen')">问题未解决 · 重新打开</button>
                  </template>
                  <span v-if="['CLOSED', 'CANCELLED'].includes(selectedTicket.status)" class="muted small">工单已结束，无可用操作。</span>
                </div>

                <div v-if="isEngineer" class="detail-actions">
                  <button v-if="selectedTicket.status === 'PENDING_ASSIGN'" class="btn small" type="button" :disabled="busy" @click="claim">领取工单</button>
                  <button v-if="selectedTicket.status === 'ASSIGNED' && isAssignee" class="btn small" type="button" :disabled="busy" @click="start">开始处理</button>
                  <template v-if="isAssignee && ['ASSIGNED', 'IN_PROGRESS'].includes(selectedTicket.status)">
                    <button class="btn secondary small" type="button" @click="openPanel('waiting')">挂起待补充</button>
                    <button class="btn small" type="button" @click="openPanel('resolve')">提交处理结果</button>
                    <button class="btn secondary small" type="button" @click="openPanel('transfer')">转派</button>
                  </template>
                  <template v-if="isAssignee && selectedTicket.status === 'WAITING_USER'">
                    <button class="btn small" type="button" :disabled="busy" @click="resume">恢复处理</button>
                    <button class="btn secondary small" type="button" @click="openPanel('resolve')">处理并结单</button>
                  </template>
                  <span v-if="!isAssignee && selectedTicket.status !== 'PENDING_ASSIGN'" class="muted small">当前工单由 {{ selectedTicket.assigneeName || '其他工程师' }} 处理。</span>
                </div>

                <div v-if="isSupervisor" class="detail-actions">
                  <button v-if="!['CLOSED', 'CANCELLED', 'RESOLVED'].includes(selectedTicket.status)" class="btn small" type="button" @click="openPanel('assign')">指派 / 改派</button>
                  <span class="muted small">主管可查看完整 SLA、AI 预诊摘要与时间线。</span>
                </div>

                <!-- inline panels -->
                <div v-if="panel === 'reply'" class="inline-panel">
                  <label class="field"><span>补充给工程师的信息</span><textarea v-model.trim="replyText" rows="3" maxlength="4000" placeholder="例如：已确认账号为企业账号，仍提示没有许可证"></textarea></label>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !replyText.trim()" @click="submitReply">发送并恢复处理</button>
                  </div>
                </div>

                <div v-if="panel === 'waiting'" class="inline-panel">
                  <label class="field"><span>需要员工补充什么？</span><textarea v-model.trim="waitingText" rows="3" maxlength="2000" placeholder="说明需要补充的截图、报错码或验证结果"></textarea></label>
                  <p class="muted small">提交后工单进入「待员工补充」，解决 SLA 自动暂停。</p>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !waitingText.trim()" @click="submitWaiting">挂起工单</button>
                  </div>
                </div>

                <div v-if="panel === 'resolve'" class="inline-panel">
                  <label class="field"><span>故障根因</span><textarea v-model.trim="resolveForm.rootCause" rows="2" maxlength="4000" placeholder="例如：VPN 客户端证书过期"></textarea></label>
                  <label class="field"><span>解决步骤</span><textarea v-model.trim="resolveForm.steps" rows="4" maxlength="4000" placeholder="写下可复用的处理步骤，便于结单 KCS 沉淀"></textarea></label>
                  <label class="check-line"><input v-model="resolveForm.kcs" type="checkbox"> 勾选将本次解决过程沉淀为 KCS 知识草稿（送主管审核）</label>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !resolveForm.steps.trim()" @click="submitResolve">提交处理结果</button>
                  </div>
                </div>

                <div v-if="panel === 'transfer'" class="inline-panel">
                  <label class="field">
                    <span>转派给</span>
                    <select v-model="transferForm.engineerId">
                      <option :value="null">退回抢单池</option>
                      <option v-for="engineer in engineers" :key="engineer.id" :value="engineer.id">
                        {{ engineer.realName }} · 在手 {{ engineer.activeLoad }}/{{ engineer.maxLoad }}
                      </option>
                    </select>
                  </label>
                  <label class="field"><span>转派原因</span><textarea v-model.trim="transferForm.reason" rows="2" maxlength="1000" placeholder="例如：需要硬件组现场检测"></textarea></label>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !transferForm.reason.trim()" @click="submitTransfer">确认转派</button>
                  </div>
                </div>

                <div v-if="panel === 'assign'" class="inline-panel">
                  <label class="field">
                    <span>指派工程师</span>
                    <select v-model="assignForm.engineerId" required>
                      <option :value="null" disabled>请选择工程师</option>
                      <option v-for="engineer in engineers" :key="engineer.id" :value="engineer.id">
                        {{ engineer.realName }} · {{ engineer.workStatus }} · 在手 {{ engineer.activeLoad }}/{{ engineer.maxLoad }}
                      </option>
                    </select>
                  </label>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !assignForm.engineerId" @click="submitAssign">确认指派</button>
                  </div>
                </div>

                <div v-if="panel === 'reopen'" class="inline-panel">
                  <label class="field"><span>问题为什么仍未解决？</span><textarea v-model.trim="reopenText" rows="2" maxlength="1000" placeholder="说明复现现象或未解决的步骤"></textarea></label>
                  <p class="muted small">重开后工单退回原工程师，并自动作废尚未审核的 KCS 草稿。</p>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy || !reopenText.trim()" @click="submitReopen">确认重新打开</button>
                  </div>
                </div>

                <div v-if="panel === 'review'" class="inline-panel">
                  <div class="rating-grid">
                    <div v-for="item in [{ key: 'overallScore', label: '总体评价' }, { key: 'speedScore', label: '响应速度' }, { key: 'qualityScore', label: '解决质量' }]" :key="item.key" class="rating-line">
                      <span>{{ item.label }}</span>
                      <div class="stars">
                        <button v-for="star in 5" :key="star" type="button" :class="{ on: star <= reviewForm[item.key] }" @click="reviewForm[item.key] = star">★</button>
                      </div>
                      <strong>{{ reviewForm[item.key] }}.0</strong>
                    </div>
                  </div>
                  <div class="tag-picker">
                    <button v-for="tag in reviewTags" :key="tag" type="button" :class="{ active: reviewForm.tags.includes(tag) }" @click="toggleReviewTag(tag)">{{ tag }}</button>
                  </div>
                  <label class="field"><span>评语（可选）</span><textarea v-model.trim="reviewForm.comment" rows="2" maxlength="1000" placeholder="分享这次报修体验"></textarea></label>
                  <div class="form-actions">
                    <button class="btn secondary small" type="button" @click="panel = null">取消</button>
                    <button class="btn small" :disabled="busy" @click="submitReview">提交评价并关闭工单</button>
                  </div>
                </div>
              </section>

              <section class="card flat inner-card timeline-card">
                <div class="card-head">
                  <div><p class="eyebrow">TIMELINE</p><h3>全链路时间线</h3></div>
                  <span class="chip slate">{{ detail.timeline?.length || 0 }} 条</span>
                </div>
                <div class="timeline">
                  <div v-for="(item, index) in detail.timeline" :key="item.id || index" class="timeline-item">
                    <div class="timeline-marker"><span :class="item.eventType.toLowerCase()"></span></div>
                    <div class="timeline-content">
                      <div class="timeline-head">
                        <strong>{{ eventLabels[item.eventType] || item.eventType }}</strong>
                        <span class="muted">{{ item.operatorName || (item.operatorRole ? item.operatorRole : '系统') }}</span>
                        <span class="spacer"></span>
                        <small>{{ dateTime(item.createdAt) }}</small>
                      </div>
                      <p v-if="item.content" class="prewrap">{{ item.content }}</p>
                      <small v-if="item.fromStatus && item.toStatus && item.fromStatus !== item.toStatus" class="muted">
                        {{ STATUS_LABELS[item.fromStatus] || item.fromStatus }} → {{ STATUS_LABELS[item.toStatus] || item.toStatus }}
                      </small>
                    </div>
                  </div>
                </div>
              </section>
            </template>
          </div>
        </section>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.summary-row { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 16px; }
.summary-card { display: flex; align-items: center; gap: 16px; padding: 20px; background: #fff; border: 1px solid var(--line); border-radius: 14px; box-shadow: var(--shadow); }
.summary-icon { width: 48px; height: 48px; border-radius: 11px; display: grid; place-items: center; font-size: 18px; }
.summary-icon.amber { background: var(--amber-soft); color: var(--amber); }
.summary-icon.teal { background: var(--teal-soft); color: var(--teal-dark); }
.summary-icon.blue { background: var(--blue-soft); color: var(--blue); }
.summary-icon.slate { background: var(--slate-soft); color: var(--slate); }
.summary-card div { display: grid; gap: 1px; }
.tabs button span { background:var(--slate-soft); padding:2px 6px; border-radius:6px; font-size:12px; margin-left:4px }
.tabs button.active span { background:var(--teal-soft) }
.summary-card strong { font-size: 30px; font-weight:600; line-height: 1.1; letter-spacing: -.03em; }
.summary-card span:last-child { font-size: 12px; color: var(--muted); }
.list-card { padding: 20px; }
.list-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 14px; margin-bottom: 16px; }
.list-head h2 { margin: 0 0 4px; font-size: 20px; }
.list-head p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.clickable-row { cursor: pointer; }
.escalated { margin-top: 4px; font-size: 12px; color: var(--red); font-weight: 700; }
.sla-text { font-size: 12px; color: #44635e; font-weight: 700; }
.sla-text.danger { color: var(--red); }
.reopen-note { display: block; font-size: 12px; color: #a67016; margin-top: 2px; }

.detail-drawer .modal-panel { width: min(820px, 100vw); }
.detail-hero { background: linear-gradient(135deg, #fff, #f2faf8); border: 1px solid #d8e9e4; border-radius: 14px; padding: 16px; }
.detail-hero-top { display: flex; justify-content: space-between; gap: 10px; align-items: center; margin-bottom: 10px; }
.detail-created { font-size: 12px; color: var(--muted); white-space: nowrap; }
.detail-desc { font-size: 13px; line-height: 1.8; color: #2e4d49; margin: 0 0 14px; }
.detail-meta { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; border-top: 1px solid #e0eeea; padding-top: 12px; }
.detail-meta div { display: grid; gap: 3px; }
.detail-meta span { font-size: 12px; color: var(--muted); }
.detail-meta strong { font-size: 12px; color: #264844; }
.flow-card { background: #fff; border: 1px solid var(--line); border-radius: 14px; padding: 15px 16px; }
.flow { display: flex; align-items: flex-start; justify-content: space-between; gap: 2px; }
.flow-step { flex: 1; position: relative; display: grid; justify-items: center; gap: 5px; font-size: 12px; color: #91a5a1; text-align: center; }
.flow-step::before { content: ""; position: absolute; height: 2px; background: #e1ece9; left: -50%; right: 50%; top: 11px; z-index: 0; }
.flow-step:first-child::before { display: none; }
.flow-step.done::before { background: #8ed4c5; }
.flow-dot { width: 24px; height: 24px; border-radius: 50%; background: #eef4f2; color: #8ba29d; display: grid; place-items: center; font-size: 12px; font-weight: 600; position: relative; z-index: 1; border: 2px solid #fff; box-shadow: 0 0 0 1px #dfebe8; }
.flow-step.done .flow-dot { background: #d9f3ed; color: #117365; box-shadow: 0 0 0 1px #9bd8cb; }
.flow-step.current .flow-dot { background: #157c6e; color: #fff; box-shadow: 0 0 0 3px rgba(21, 124, 110, .14); }
.flow-step.done { color: #2c6c63; font-weight: 700; }
.waiting-banner { margin-top: 12px; padding: 8px 10px; border-radius: 8px; background: var(--violet-soft); color: #5d3f9c; font-size: 12px; }
.sla-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
.sla-card { background: #fff; border: 1px solid var(--line); border-radius: 13px; padding: 13px; display: grid; gap: 4px; }
.sla-card.breached { border-color: #efc2be; background: #fff9f8; }
.sla-card.warning { border-color: #efdcb8; background: #fffbf3; }
.sla-head { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: var(--muted); font-weight: 700; }
.sla-head .chip { font-size: 12px; padding: 2px 6px; }
.sla-card > strong { font-size: 20px; letter-spacing: -.03em; color: #224541; }
.sla-card > small { font-size: 12px; color: var(--muted); }
.ai-context { background: #f2f0ff; border: 1px solid #ddd8fa; border-radius: 13px; padding: 13px 15px; }
.ai-context-title { display: flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 600; color: #5c419b; margin-bottom: 5px; }
.ai-context-title span { color: #8c6ee0; }
.ai-context p { margin: 0; font-size: 12px; color: #504775; line-height: 1.7; }
.inner-card { padding: 15px; border-radius: 13px; }
.inner-card .card-head { margin-bottom: 10px; }
.inner-card .card-head h3 { font-size: 14px; }
.inner-card .eyebrow { font-size: 12px; margin-bottom: 3px; }
.attachment-list { display: grid; gap: 8px; }
.attachment-row { display: flex; gap: 9px; padding: 9px; border: 1px solid var(--line-soft); border-radius: 9px; }
.attachment-icon { width: 30px; height: 30px; flex: 0 0 30px; border-radius: 8px; display: grid; place-items: center; background: #e7f4f1; color: #2a8a7b; }
.attachment-row div { display: grid; gap: 3px; min-width: 0; }
.attachment-row strong { font-size: 12px; }
.attachment-row small { font-size: 12px; color: var(--muted); }
.attachment-row p { margin: 2px 0 0; font-size: 12px; color: #58766f; line-height: 1.6; }
.resolution-card { border-color: #c9e8dc; background: #f8fdfb; }
.review-card { background: #fffdf7; border-color: #f0e3c3; }
.rating-big { font-size: 24px; font-weight: 600; color: #c1831f; letter-spacing: -.04em; }
.rating-big small { font-size: 12px; color: #a9926b; font-weight: 400; }
.score-row { display: flex; flex-wrap: wrap; gap: 7px; align-items: center; margin-bottom: 8px; font-size: 12px; color: #7f7256; }
.score-row strong { color: #a66e0e; font-size: 12px; }
.score-row .chip { font-size: 12px; }
.review-comment { margin: 0; font-size: 12px; color: #6d604b; line-height: 1.7; }
.action-section { background: #fff; border: 1px solid var(--line); border-radius: 14px; padding: 15px; }
.action-title { display: flex; align-items: baseline; justify-content: space-between; margin-bottom: 10px; }
.action-title h3 { margin: 0; font-size: 14px; }
.detail-actions { display: flex; flex-wrap: wrap; gap: 7px; align-items: center; }
.inline-panel { margin-top: 13px; padding: 13px; background: #f5faf8; border: 1px solid #ddead6; border-radius: 11px; display: grid; gap: 10px; }
.inline-panel .form-actions { margin-top: 0; }
.check-line { display: flex; align-items: flex-start; gap: 7px; font-size: 12px; color: #4c6a64; }
.check-line input { width: auto; margin-top: 2px; accent-color: #178473; }
.rating-grid { display: grid; gap: 6px; }
.rating-line { display: flex; align-items: center; gap: 9px; font-size: 12px; color: #48645f; }
.rating-line > span { width: 62px; }
.rating-line strong { width: 26px; text-align: right; color: #a66d0e; }
.stars { display: flex; gap: 2px; }
.stars button { border: 0; background: transparent; padding: 0 1px; font-size: 20px; line-height: 1; color: #d8e4e1; cursor: pointer; }
.stars button.on { color: #e7a11e; }
.tag-picker { display: flex; flex-wrap: wrap; gap: 5px; }
.tag-picker button { border: 1px solid #cfe2de; background: #fff; color: #56746e; border-radius: 999px; padding: 5px 10px; font-size: 12px; cursor: pointer; }
.tag-picker button.active { border-color: #43aa97; background: #e1f5f0; color: #0e695c; font-weight: 600; }
.timeline-card { margin-bottom: 12px; }
.timeline { display: grid; }
.timeline-item { display: flex; gap: 10px; position: relative; padding-bottom: 16px; }
.timeline-item:last-child { padding-bottom: 0; }
.timeline-marker { flex: 0 0 18px; display: flex; justify-content: center; position: relative; }
.timeline-marker::before { content: ""; position: absolute; top: 13px; bottom: -18px; width: 1px; background: var(--line); }
.timeline-item:last-child .timeline-marker::before { display: none; }
.timeline-marker span { width: 9px; height: 9px; border-radius: 50%; background: #b7cec8; margin-top: 5px; position: relative; z-index: 1; box-shadow: 0 0 0 3px #f7fbfa; }
.timeline-marker span.resolved, .timeline-marker span.closed { background: #2fa98f; }
.timeline-marker span.reopened, .timeline-marker span.cancelled { background: #d56057; }
.timeline-marker span.urged { background: #d89a33; }
.timeline-content { flex: 1; min-width: 0; }
.timeline-head { display: flex; gap: 7px; align-items: baseline; flex-wrap: wrap; }
.timeline-head strong { font-size: 12px; }
.timeline-head span { font-size: 12px; }
.timeline-head small { font-size: 12px; color: var(--muted); }
.timeline-content p { margin: 4px 0 3px; font-size: 12px; line-height: 1.65; color: #46635e; }
.timeline-content > small { font-size: 12px; }
.fade-enter-active, .fade-leave-active { transition: opacity .18s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
.slide-enter-active, .slide-leave-active { transition: opacity .2s; }
.slide-enter-from, .slide-leave-to { opacity: 0; }
@media (max-width: 900px) {
  .summary-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .detail-meta { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .summary-row { grid-template-columns: 1fr 1fr; gap: 8px; }
  .summary-card { padding: 12px; gap:8px }
  .summary-icon { width:32px; height:32px }
  .summary-card strong { font-size: 18px; }
  .sla-grid { grid-template-columns: 1fr; }
  .list-head { flex-direction: column; }
  .flow-step span:last-child { font-size: 12px; }
}
</style>
