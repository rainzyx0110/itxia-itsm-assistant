<script setup>
import { computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { api, setToken, setUnauthorizedHandler } from './api'
import { ROLE_LABELS, dateTime, timeAgo } from './format'
import LoginView from './views/LoginView.vue'
import AssistantView from './views/AssistantView.vue'
import TicketsView from './views/TicketsView.vue'
import DashboardView from './views/DashboardView.vue'
import KnowledgeView from './views/KnowledgeView.vue'
import ReviewView from './views/ReviewView.vue'
import AssetsView from './views/AssetsView.vue'
import DispatchView from './views/DispatchView.vue'
import AuditView from './views/AuditView.vue'
import SettingsView from './views/SettingsView.vue'

const session = ref(null)
const active = ref('assistant')
const booting = ref(true)
const showNotifications = ref(false)
const notifications = ref({ unread: 0, items: [] })
const toast = ref('')
let notificationTimer = null
let toastTimer = null

const icons = {
  assistant: 'M12 2l1.8 5.2L19 9l-5.2 1.8L12 16l-1.8-5.2L5 9l5.2-1.8L12 2zM19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8L19 16z',
  tickets: 'M5 3h14a1 1 0 011 1v16a1 1 0 01-1 1H5a1 1 0 01-1-1V4a1 1 0 011-1zM8 8h8M8 12h8M8 16h5',
  knowledge: 'M6 4h9a3 3 0 013 3v13H9a3 3 0 01-3-3V4zM6 17a3 3 0 013-3h9',
  assets: 'M4 7h16v10H4zM8 7V5h8v2M9 12h6',
  dashboard: 'M3 20h18M5 20V10M11 20V4M17 20v-7',
  dispatch: 'M4 6h9M4 12h16M4 18h7M18 4l2 2-4 4',
  review: 'M5 4h14v16H5zM8 9h8M8 13h5M14 16l2 2 3-4',
  audit: 'M12 3l8 3v6c0 5-3.5 7.5-8 9-4.5-1.5-8-4-8-9V6l8-3zM9 12l2 2 4-4',
  settings: 'M12 8a4 4 0 100 8 4 4 0 000-8zM12 2v3M12 19v3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M2 12h3M19 12h3M4.9 19.1L7 17M17 7l2.1-2.1'
}

const navCatalog = [
  { key: 'assistant', label: 'IT侠助手', desc: '截图识图 · 多 Agent 排障 · 一键转报修', roles: ['EMPLOYEE'] },
  { key: 'tickets', label: '工单工作台', desc: '全生命周期状态、SLA 与协同处理', roles: ['EMPLOYEE', 'ENGINEER', 'SUPERVISOR'] },
  { key: 'knowledge', label: '自助知识库', desc: '已发布 SOP 与向量 / 全文融合检索', roles: ['EMPLOYEE', 'ENGINEER', 'SUPERVISOR'] },
  { key: 'assets', label: '设备台账', desc: '个人设备与维保状态', roles: ['EMPLOYEE'] },
  { key: 'dashboard', label: '效能大屏', desc: 'SLA、MTTA / MTTR、自助拦截率与工程师绩效', roles: ['SUPERVISOR'] },
  { key: 'dispatch', label: '派单调度台', desc: '技能组负载、抢单池与人工改派', roles: ['SUPERVISOR'] },
  { key: 'review', label: 'Wiki 审核台', desc: 'KCS 草稿、Diff 对比与知识发布', roles: ['SUPERVISOR'] },
  { key: 'assets', label: '设备台账', desc: '资产台账、维保告警与报修历史', roles: ['SUPERVISOR'] },
  { key: 'audit', label: 'AI / MCP 审计', desc: '工具调用流水与 MCP 接入令牌', roles: ['SUPERVISOR'] },
  { key: 'settings', label: '服务配置', desc: 'SLA 策略、自动派单与 KCS 开关', roles: ['SUPERVISOR'] }
]

const viewMap = {
  assistant: AssistantView,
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

const activeComponent = computed(() => viewMap[active.value] || AssistantView)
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
}

function logout() {
  session.value = null
  setToken(null)
  sessionStorage.removeItem('itxia-session')
  showNotifications.value = false
  notifications.value = { unread: 0, items: [] }
}

function navigate(key) {
  active.value = key
  showNotifications.value = false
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
  notificationTimer = setInterval(loadNotifications, 20_000)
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
    <span class="boot-logo">IT</span>
    <p>正在连接 IT侠 服务台…</p>
  </div>

  <LoginView v-else-if="!session" @login="applySession" />

  <div v-else class="app-shell">
    <aside class="sidebar">
      <div class="side-brand">
        <span class="brand-mark">IT</span>
        <div>
          <strong>IT侠</strong>
          <small>企业运维服务台</small>
        </div>
      </div>

      <div class="side-role">
        <span class="avatar" :class="roleTone">{{ session.realName.slice(0, 1) }}</span>
        <div>
          <strong>{{ session.realName }}</strong>
          <small>{{ ROLE_LABELS[session.role] }} · {{ session.username }}</small>
        </div>
      </div>

      <nav class="side-nav" aria-label="主导航">
        <button
          v-for="item in navItems"
          :key="item.key"
          type="button"
          :class="{ active: active === item.key }"
          :aria-current="active === item.key ? 'page' : undefined"
          @click="navigate(item.key)"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="icons[item.key]" /></svg>
          <span>{{ item.label }}</span>
        </button>
      </nav>

      <div class="side-foot">
        <div class="system-health">
          <span class="pulse"></span>
          <div>
            <strong>服务运行中</strong>
            <small>ITXia ITSM · v0.2</small>
          </div>
        </div>
        <button class="logout-btn" type="button" @click="logout">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10 4H5a1 1 0 00-1 1v14a1 1 0 001 1h5M14 8l4 4-4 4M18 12H9" /></svg>
          退出登录
        </button>
      </div>
    </aside>

    <div class="main-shell">
      <header class="topbar">
        <div class="topbar-title">
          <p>{{ activeMeta.desc }}</p>
          <h1>{{ activeMeta.label }}</h1>
        </div>
        <div class="topbar-actions">
          <button class="icon-btn" type="button" aria-label="消息通知" @click="showNotifications = !showNotifications">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M18 8a6 6 0 10-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9zM10 21h4" /></svg>
            <span v-if="notifications.unread" class="badge">{{ notifications.unread > 99 ? '99+' : notifications.unread }}</span>
          </button>
          <div class="topbar-user">
            <span class="avatar small" :class="roleTone">{{ session.realName.slice(0, 1) }}</span>
            <div>
              <strong>{{ session.realName }}</strong>
              <small>{{ ROLE_LABELS[session.role] }}</small>
            </div>
          </div>
        </div>
      </header>

      <main class="content">
        <component :is="activeComponent" :session="session" :key="active" />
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
.app-shell { min-height: 100vh; display: grid; grid-template-columns: 248px minmax(0, 1fr); background: var(--bg); }
.sidebar { position: sticky; top: 0; height: 100vh; display: flex; flex-direction: column; background: #0a262c; color: #d6ebe6; padding: 22px 16px 18px; border-right: 1px solid rgba(255,255,255,.06); }
.side-brand { display: flex; align-items: center; gap: 11px; padding: 0 8px 18px; }
.brand-mark { width: 40px; height: 40px; border-radius: 12px; display: grid; place-items: center; background: linear-gradient(135deg, #5ee3c0, #198a7c); color: #05201c; font-weight: 900; font-size: 15px; box-shadow: 0 8px 20px rgba(36, 170, 145, .25); }
.side-brand div, .side-role div { display: grid; gap: 2px; }
.side-brand strong { font-size: 18px; letter-spacing: -.02em; color: #fff; }
.side-brand small { font-size: 11px; color: #7da39c; }
.side-role { display: flex; align-items: center; gap: 10px; background: rgba(255,255,255,.055); border: 1px solid rgba(255,255,255,.07); border-radius: 13px; padding: 11px; margin-bottom: 18px; }
.side-role strong { font-size: 13px; color: #effbf8; }
.side-role small { font-size: 11px; color: #8cb0a9; }
.avatar { flex: 0 0 36px; width: 36px; height: 36px; border-radius: 11px; display: grid; place-items: center; background: #d6ece6; color: #0e675a; font-weight: 900; font-size: 14px; }
.avatar.engineer { background: #dfe8ff; color: #2e55ab; }
.avatar.supervisor { background: #f4e3c9; color: #7d4b0a; }
.avatar.small { width: 34px; height: 34px; flex-basis: 34px; border-radius: 10px; }
.side-nav { display: flex; flex-direction: column; gap: 4px; overflow-y: auto; padding-right: 2px; }
.side-nav button { display: flex; align-items: center; gap: 10px; width: 100%; padding: 10px 11px; background: transparent; border: 0; border-radius: 10px; color: #a8c3bd; font: inherit; font-size: 13px; cursor: pointer; text-align: left; transition: .16s; }
.side-nav button:hover { background: rgba(255,255,255,.06); color: #e8f8f4; }
.side-nav button.active { background: linear-gradient(135deg, rgba(45, 178, 153, .26), rgba(33, 123, 113, .8)); color: #fff; box-shadow: inset 0 0 0 1px rgba(110, 228, 203, .12); }
.side-nav svg { width: 18px; height: 18px; flex: 0 0 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.side-foot { margin-top: auto; padding-top: 16px; }
.system-health { display: flex; align-items: center; gap: 9px; padding: 11px; border-radius: 11px; background: rgba(255,255,255,.04); margin-bottom: 8px; }
.system-health div { display: grid; gap: 2px; }
.system-health strong { font-size: 11px; color: #cfe8e2; }
.system-health small { font-size: 10px; color: #718f89; }
.pulse { width: 8px; height: 8px; border-radius: 50%; background: #55e2b8; box-shadow: 0 0 0 4px rgba(85, 226, 184, .11); animation: pulse 2s infinite; }
.logout-btn { display: flex; align-items: center; gap: 8px; width: 100%; border: 0; background: transparent; color: #83a49e; font: inherit; font-size: 12px; padding: 9px 10px; border-radius: 9px; cursor: pointer; }
.logout-btn:hover { background: rgba(255,255,255,.06); color: #d8ece7; }
.logout-btn svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.main-shell { min-width: 0; }
.topbar { height: 84px; padding: 0 clamp(22px, 3vw, 38px); display: flex; justify-content: space-between; align-items: center; background: rgba(255,255,255,.85); backdrop-filter: blur(10px); border-bottom: 1px solid var(--line); position: sticky; top: 0; z-index: 20; }
.topbar-title p { margin: 0 0 3px; font-size: 11px; color: var(--muted); }
.topbar-title h1 { margin: 0; font-size: 21px; letter-spacing: -.02em; color: var(--ink); }
.topbar-actions { display: flex; align-items: center; gap: 16px; }
.icon-btn { position: relative; width: 38px; height: 38px; display: grid; place-items: center; border-radius: 11px; border: 1px solid var(--line); background: #fff; color: var(--ink-2); cursor: pointer; }
.icon-btn:hover { border-color: #b9d4ce; background: #f4faf8; }
.icon-btn svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.badge { position: absolute; top: -6px; right: -6px; min-width: 18px; height: 18px; padding: 0 5px; border-radius: 9px; background: #e1504a; color: white; font-size: 10px; font-weight: 800; display: grid; place-items: center; box-shadow: 0 0 0 2px #fff; }
.topbar-user { display: flex; align-items: center; gap: 9px; padding-left: 16px; border-left: 1px solid var(--line); }
.topbar-user div { display: grid; gap: 1px; }
.topbar-user strong { font-size: 12px; }
.topbar-user small { font-size: 10px; color: var(--muted); }
.content { padding: clamp(20px, 2.5vw, 34px) clamp(18px, 3vw, 38px) 60px; max-width: 1600px; margin: 0 auto; }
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
.boot-screen { min-height: 100vh; display: grid; place-items: center; align-content: center; gap: 16px; background: #0a262c; color: #c7e5de; }
.boot-logo { width: 48px; height: 48px; display: grid; place-items: center; border-radius: 14px; background: linear-gradient(135deg, #5ee3c0, #198a7c); color: #05201c; font-weight: 900; }
.boot-screen p { margin: 0; font-size: 13px; }
.fade-enter-active, .fade-leave-active { transition: opacity .18s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
.toast-enter-active, .toast-leave-active { transition: .2s; }
.toast-enter-from, .toast-leave-to { transform: translateY(8px); opacity: 0; }
@keyframes pulse { 50% { box-shadow: 0 0 0 7px rgba(85, 226, 184, 0); } }
@keyframes slideIn { from { transform: translateX(20px); opacity: .6; } }
@media (max-width: 960px) {
  .app-shell { grid-template-columns: 1fr; }
  .sidebar { position: static; height: auto; padding: 14px 16px; }
  .side-brand { padding-bottom: 10px; }
  .side-role, .side-foot { display: none; }
  .side-nav { flex-direction: row; overflow-x: auto; gap: 6px; padding-bottom: 2px; }
  .side-nav button { width: auto; white-space: nowrap; padding: 8px 12px; }
  .side-nav svg { display: none; }
  .topbar { height: 70px; }
  .topbar-title p { display: none; }
  .topbar-user div { display: none; }
  .topbar-user { padding-left: 12px; }
}
@media (max-width: 560px) {
  .content { padding: 16px 12px 40px; }
  .topbar { padding: 0 14px; }
}
</style>
