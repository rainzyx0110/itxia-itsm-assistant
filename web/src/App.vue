<script setup>
import { defineAsyncComponent, computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { api, setToken, setUnauthorizedHandler } from './api'
import { ROLE_LABELS, dateTime, timeAgo } from './format'
import LoginView from './views/LoginView.vue'
import AssistantView from './views/AssistantView.vue'
import TicketsView from './views/TicketsView.vue'
import KnowledgeView from './views/KnowledgeView.vue'
import AssetsView from './views/AssetsView.vue'
import { PhSparkle, PhTicket, PhBookOpenText, PhDesktop, PhChartLineUp, PhTreeStructure,
  PhFiles, PhShieldCheck, PhSlidersHorizontal, PhList, PhX, PhSignOut, PhBell } from '@phosphor-icons/vue'

const DashboardView = defineAsyncComponent(() => import('./views/DashboardView.vue'))
const ReviewView = defineAsyncComponent(() => import('./views/ReviewView.vue'))
const DispatchView = defineAsyncComponent(() => import('./views/DispatchView.vue'))
const AuditView = defineAsyncComponent(() => import('./views/AuditView.vue'))
const SettingsView = defineAsyncComponent(() => import('./views/SettingsView.vue'))

const session = ref(null)
const active = ref('assistant')
const booting = ref(true)
const showNotifications = ref(false)
const notifications = ref({ unread: 0, items: [] })
const toast = ref('')
let notificationTimer = null
let toastTimer = null

const icons = { assistant: PhSparkle, tickets: PhTicket, knowledge: PhBookOpenText, assets: PhDesktop,
  dashboard: PhChartLineUp, dispatch: PhTreeStructure, review: PhFiles, audit: PhShieldCheck, settings: PhSlidersHorizontal }
const menu = ref(false)
const status = ref('')
const statusLabels = { MODEL: '最近排障 · 模型应答', WIKI: '最近排障 · 知识库', DISABLED: '本地知识库模式', UNTESTED: '排障模型待验证' }
async function refreshStatus() {
  if (!session.value) return
  try { status.value = (await api('/ai/model-status')).lastTroubleshoot }
  catch { status.value = '' }
}
provide('refreshStatus', refreshStatus)
provide('closeMenu', () => { menu.value = false })

const navCatalog = [
  { key: 'assistant', label: '智能排障', roles: ['EMPLOYEE'] },
  { key: 'tickets', label: '工单工作台', roles: ['EMPLOYEE', 'ENGINEER', 'SUPERVISOR'] },
  { key: 'knowledge', label: '自助知识库', roles: ['EMPLOYEE', 'ENGINEER', 'SUPERVISOR'] },
  { key: 'assets', label: '设备台账', roles: ['EMPLOYEE'] },
  { key: 'dashboard', label: '效能大屏', roles: ['SUPERVISOR'] },
  { key: 'dispatch', label: '派单调度台', roles: ['SUPERVISOR'] },
  { key: 'review', label: 'Wiki 审核台', roles: ['SUPERVISOR'] },
  { key: 'assets', label: '设备台账', roles: ['SUPERVISOR'] },
  { key: 'audit', label: 'AI / MCP 审计', roles: ['SUPERVISOR'] },
  { key: 'settings', label: '服务配置', roles: ['SUPERVISOR'] }
]

const viewMap = {
  tickets: TicketsView,
  knowledge: KnowledgeView,
  dashboard: DashboardView,
  review: ReviewView,
  assets: AssetsView,
  dispatch: DispatchView,
  audit: AuditView,
  settings: SettingsView
}

const navItems = computed(() => {
  if (!session.value) return []
  return navCatalog
    .filter((item) => item.roles.includes(session.value.role))
    .filter((item, index, array) => array.findIndex((other) => other.key === item.key) === index)
})

const activeMeta = computed(() => {
  return navItems.value.find((item) => item.key === active.value) ||
    navCatalog.find((item) => item.key === active.value) || navCatalog[0]
})

const showingAssistant = computed(() => active.value === 'assistant')
const roleTone = computed(() => (session.value?.role || 'EMPLOYEE').toLowerCase())

function defaultPage(role) {
  if (role === 'SUPERVISOR') return 'dashboard'
  if (role === 'ENGINEER') return 'tickets'
  return 'assistant'
}

function applySession(value, persist = true) {
  session.value = value
  setToken(value?.accessToken)
  active.value = defaultPage(value?.role)
  if (persist) sessionStorage.setItem('itxia-session', JSON.stringify(value))
  loadNotifications()
  refreshStatus()
}

function logout() {
  menu.value = false
  status.value = ''
  session.value = null
  setToken(null)
  sessionStorage.removeItem('itxia-session')
  showNotifications.value = false
  notifications.value = { unread: 0, items: [] }
}

function navigate(key) {
  if (!navItems.value.some(item => item.key === key)) return
  menu.value = false
  showNotifications.value = false
  if (key !== active.value) {
    active.value = key
    window.scrollTo(0, 0)
  }
}

function flash(message) {
  toast.value = message
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value = '' }, 3200)
}

async function loadNotifications() {
  if (!session.value) return
  try {
    notifications.value = await api('/notifications?limit=20')
  } catch {
    // A background poll failure must not interrupt the active workbench.
  }
}

async function readNotification(item) {
  if (!item.isRead) {
    try {
      await api(`/notifications/${item.id}/read`, { method: 'POST' })
      await loadNotifications()
    } catch (failure) {
      flash(failure.message)
    }
  }
  if (item.bizId) {
    navigate('tickets')
  }
}

async function readAll() {
  try {
    await api('/notifications/read-all', { method: 'POST' })
    await loadNotifications()
  } catch (failure) {
    flash(failure.message)
  }
}

onMounted(async () => {
  setUnauthorizedHandler(() => {
    logout()
    flash('登录已过期，请重新登录。')
  })
  const cached = sessionStorage.getItem('itxia-session')
  if (cached) {
    try {
      const value = JSON.parse(cached)
      setToken(value.accessToken)
      await api('/me')
      applySession(value, false)
    } catch {
      logout()
    }
  }
  booting.value = false
  notificationTimer = setInterval(() => { loadNotifications(); refreshStatus() }, 30_000)
})

onBeforeUnmount(() => {
  clearInterval(notificationTimer)
  clearTimeout(toastTimer)
})

provide('notifyRefresh', loadNotifications)
provide('flash', flash)
provide('navigate', navigate)
</script>

<template>
  <div v-if="booting" class="boot-screen">
    <img class="boot-logo" src="/favicon.svg" alt="">
    <p>正在连接 IT侠 服务台…</p>
  </div>

  <LoginView v-else-if="!session" @login="applySession" />

  <div v-else class="app-shell">
    <div v-if="menu" class="scrim" @click="menu = false"></div>
    <aside class="sidebar" :class="{ open: menu }" @keydown.esc="menu = false">
      <div class="side-brand">
        <img src="/favicon.svg" alt="">IT侠
        <span>服务台</span>
        <button class="mobile" aria-label="收起导航" @click="menu = false"><PhX :size="20"/></button>
      </div>
      <p class="nav-label">工作空间</p>
      <nav class="side-nav" aria-label="主导航">
        <button
          v-for="item in navItems"
          :key="item.key"
          type="button"
          :class="{ active: active === item.key }"
          :aria-current="active === item.key ? 'page' : undefined"
          @click="navigate(item.key)"
        >
          <component :is="icons[item.key]" :size="20" :weight="active === item.key ? 'duotone' : 'regular'"/>
          <span>{{ item.label }}</span>
        </button>
      </nav>

      <div id="history"></div>
      <div class="side-foot">
        <div class="system-health" :class="{ ok: status === 'MODEL' }"><i/>{{ statusLabels[status] || '排障状态未知' }}</div>
        <button class="logout-btn" @click="logout"><PhSignOut :size="18"/>退出登录</button>
      </div>
    </aside>
    <div class="main-shell">
      <header class="topbar">
        <button class="mobile" aria-label="打开导航" @click="menu = true"><PhList :size="22"/></button>
        <h1>{{ activeMeta.label }}</h1>
        <div id="actions"></div>
        <button class="icon-btn" aria-label="消息通知" @click="showNotifications = !showNotifications">
          <PhBell :size="21"/>
          <span v-if="notifications.unread" class="badge">{{ notifications.unread > 99 ? '99+' : notifications.unread }}</span>
        </button>
        <div class="topbar-user">
          <span class="avatar" :class="roleTone">{{ session.realName.slice(0, 1) }}</span>
          <div><strong>{{ session.realName }}</strong><small>{{ ROLE_LABELS[session.role] }}</small></div>
        </div>
      </header>
      <main class="content" :class="{ chat: showingAssistant }">
        <!-- Keep drafts and in-flight replies scoped to this employee session. -->
        <AssistantView v-if="session.role === 'EMPLOYEE'" :key="session.userId"
                       :session="session" :visible="showingAssistant" />
        <component v-if="!showingAssistant" :is="viewMap[active]" :session="session" :key="active" />
      </main>
    </div>

    <transition name="fade">
      <div v-if="showNotifications" class="notif-backdrop" @click.self="showNotifications = false">
        <section class="notif-panel">
          <header>
            <div>
              <p class="eyebrow">NOTIFICATIONS</p>
              <h2>通知中心</h2>
            </div>
            <button v-if="notifications.unread" class="ghost small-btn" type="button" @click="readAll">全部已读</button>
            <button class="icon-btn" aria-label="关闭通知" @click="showNotifications = false"><PhX :size="18"/></button>
          </header>
          <div v-if="!notifications.items.length" class="empty-state compact">
            <span>◎</span>
            <p>暂时没有新通知</p>
          </div>
          <div v-else class="notif-list">
            <button
              v-for="item in notifications.items"
              :key="item.id"
              type="button"
              :class="{ unread: !item.isRead }"
              @click="readNotification(item)"
            >
              <span class="notif-dot"></span>
              <div>
                <strong>{{ item.title }}</strong>
                <p>{{ item.content }}</p>
                <small>{{ timeAgo(item.createdAt) }} · {{ dateTime(item.createdAt) }}</small>
              </div>
            </button>
          </div>
        </section>
      </div>
    </transition>

    <transition name="toast">
      <div v-if="toast" class="toast">{{ toast }}</div>
    </transition>
  </div>
</template>

<style scoped>
.app-shell { display:grid; min-height:100dvh; grid-template-columns:244px minmax(0,1fr) }
.sidebar { display:flex; flex-direction:column; position:sticky; top:0; height:100dvh; padding:0 16px 16px; background:white; border-right:1px solid var(--line); overflow-y:auto }
.side-brand,.side-nav button,.topbar,.system-health,.logout-btn,.topbar-user { display:flex; align-items:center; gap:12px }
.side-brand { padding:24px 12px; font-size:24px; font-weight:700; letter-spacing:-.04em }
.side-brand img { width:36px }
.side-brand span { font-size:12px; padding:2px 8px; color:var(--teal); background:var(--teal-soft); border-radius:6px; font-weight:600 }
.nav-label { margin:12px; color:var(--muted); font-size:12px }
button { background:transparent; border:0; cursor:pointer }
.side-nav { display:grid; gap:4px }
.side-nav button,.logout-btn { width:100%; font-size:14px; color:var(--ink-2); padding:12px; border-radius:12px; transition:background .3s var(--curve) }
.side-nav button:hover,.logout-btn:hover,.icon-btn:hover { background:var(--bg) }
.side-nav button.active { background:var(--teal-soft); color:var(--teal); font-weight:600 }
#history { min-height:0; flex:1; display:flex }
.side-foot { margin-top:auto; border-top:1px solid var(--line-soft); padding-top:12px }
.system-health { color:var(--muted); font-size:12px; padding:8px 16px }
.system-health i { width:8px; height:8px; border-radius:100%; background:#929bb2; box-shadow:0 0 0 4px #f0f2f8 }
.system-health.ok i { background:#0eb487; box-shadow:0 0 0 4px #dcfaf1 }
.topbar { height:72px; position:sticky; top:0; background:#ffffffed; backdrop-filter:blur(18px); z-index:20; border-bottom:1px solid var(--line); padding:0 32px; gap:16px }
.topbar h1 { margin:0; font-size:18px; font-weight:600 }
#actions { margin-left:auto }
.topbar-user { border-left:1px solid var(--line); padding-left:24px; font-size:14px }
.topbar-user small { display:block; font-size:12px; color:var(--muted) }
.avatar { border-radius:100%; width:36px; height:36px; display:grid; place-items:center; color:var(--teal); background:#e9e6ff; font-weight:600 }
.avatar.supervisor { color:#046f61; background:#d8f8f4 }
.avatar.engineer { background:#e0f1ff; color:#2661bd }
.icon-btn { position:relative; display:grid; place-items:center; width:36px; height:36px; border-radius:50% }
.badge { position:absolute; right:-2px; top:-2px; font-size:12px; color:white; background:#ec4964; padding:0 4px; min-width:18px; border-radius:999px }
.content { padding:24px 32px 48px; max-width:1600px; margin:auto }
.content.chat { padding:0; max-width:none }
.main-shell { min-width:0 }
.mobile { display:none }
.notif-backdrop { position: fixed; inset: 0; background: rgba(7, 23, 26, .1); z-index: 40; display: flex; justify-content: flex-end; }
.notif-panel { width: min(430px, 94vw); height: 100%; background: #fff; box-shadow: -18px 0 50px rgba(8, 33, 36, .14); padding: 24px 20px; overflow-y: auto; animation: slideIn .2s ease; }
.notif-panel > header { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 14px; padding: 0 4px; }
.notif-panel h2 { margin: 0; font-size: 22px; }
.notif-list { display: grid; gap: 6px; }
.notif-list button { display: flex; gap: 10px; width: 100%; text-align: left; border: 1px solid transparent; background: transparent; padding: 11px 8px; border-radius: 11px; cursor: pointer; font: inherit; color: inherit; }
.notif-list button:hover { background: #f4faf8; }
.notif-list button.unread { background: #f1faf7; border-color: #d8eee8; }
.notif-dot { flex: 0 0 7px; width: 7px; height: 7px; border-radius: 50%; background: #c6d8d4; margin-top: 6px; }
.notif-list button.unread .notif-dot { background: #1fa78f; box-shadow: 0 0 0 3px rgba(31, 167, 143, .12); }
.notif-list > button div { display: grid; gap: 4px; }
.notif-list strong { font-size: 13px; color: var(--ink); }
.notif-list p { margin: 0; font-size: 12px; color: var(--ink-2); line-height: 1.55; }
.notif-list small { font-size: 10px; color: var(--muted); }
.ghost.small-btn { padding: 6px 10px; font-size: 11px; border-radius: 8px; background: #edf5f3; color: #245a52; border: 0; cursor: pointer; font-weight: 700; }
.toast { position: fixed; right: 24px; bottom: 24px; z-index: 60; background: #0e3337; color: #e6f7f3; padding: 12px 18px; border-radius: 11px; font-size: 13px; box-shadow: 0 16px 40px rgba(5, 27, 30, .22); }
.boot-screen { min-height: 100vh; display: grid; place-items: center; align-content: center; gap: 16px; background: var(--bg); color: var(--muted); }
.boot-logo { width:48px; height:48px }
.boot-screen p { margin: 0; font-size: 13px; }
.fade-enter-active, .fade-leave-active { transition: opacity .18s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
.toast-enter-active, .toast-leave-active { transition: .2s; }
.toast-enter-from, .toast-leave-to { transform: translateY(8px); opacity: 0; }
@keyframes pulse { 50% { box-shadow: 0 0 0 7px rgba(85, 226, 184, 0); } }
@keyframes slideIn { from { transform: translateX(20px); opacity: .6; } }
@media(max-width:960px) {
  .app-shell { grid-template-columns:minmax(0,1fr) }
  .sidebar { display:none; position:fixed; inset:0 auto 0 0; z-index:51; width:270px }
  .sidebar.open { display:flex; animation:enter .4s var(--curve) }
  @keyframes enter { from { transform:translateX(-100%) } }
  .scrim { position:fixed; inset:0; background:#15193855; z-index:50 }
  .mobile { display:grid; place-items:center; padding:4px }
  .topbar { height:64px; padding:0 16px; gap:8px }
  .topbar-user { padding-left:12px }
  .topbar-user div { display:none }
  .content { padding:16px 12px 40px }
}
</style>
