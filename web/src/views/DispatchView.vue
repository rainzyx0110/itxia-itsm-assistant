<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { api } from '../api'
import { PRIORITY_COLORS, PRIORITY_LABELS, categoryLabel, dateTime, timeAgo } from '../format'

const flash = inject('flash', () => {})
const notifyRefresh = inject('notifyRefresh', () => {})
const navigate = inject('navigate', () => {})
const engineers = ref([])
const pending = ref([])
const choices = ref({})
const loading = ref(false)
const busy = ref(false)
const error = ref('')

const totals = computed(() => ({
  active: engineers.value.reduce((sum, item) => sum + item.activeLoad, 0),
  capacity: engineers.value.reduce((sum, item) => sum + item.maxLoad, 0),
  online: engineers.value.filter((item) => item.workStatus === 'ONLINE').length,
  pending: pending.value.length
}))
const overloaded = computed(() => engineers.value.filter((item) => item.activeLoad >= item.maxLoad).length)

function skills(json) {
  try {
    return JSON.parse(json || '[]')
  } catch {
    return []
  }
}

function loadRatio(engineer) {
  return engineer.maxLoad ? Math.min(100, (engineer.activeLoad / engineer.maxLoad) * 100) : 0
}

function loadTone(engineer) {
  if (engineer.workStatus !== 'ONLINE' || engineer.activeLoad >= engineer.maxLoad) return 'danger'
  if (engineer.activeLoad / Math.max(1, engineer.maxLoad) >= 0.7) return 'warn'
  return ''
}

function recommend(ticket) {
  const candidates = engineers.value.filter((engineer) =>
    engineer.workStatus === 'ONLINE' &&
    (ticket.category === 'GENERAL' || skills(engineer.skillTagsJson).includes(ticket.category))
  )
  const pool = candidates.length ? candidates : engineers.value.filter((engineer) => engineer.workStatus === 'ONLINE')
  if (!pool.length) return null
  return [...pool].sort((a, b) => {
    const loadDiff = a.activeLoad / Math.max(1, a.maxLoad) - b.activeLoad / Math.max(1, b.maxLoad)
    if (Math.abs(loadDiff) > 0.01) return loadDiff
    return b.resolveSlaRate - a.resolveSlaRate
  })[0]
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = await api('/dashboard/workload')
    engineers.value = data.engineers || []
    pending.value = data.pendingTickets || []
    const next = {}
    pending.value.forEach((ticket) => {
      next[ticket.ticketNo] = recommend(ticket)?.id || null
    })
    choices.value = next
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

function engineerName(id) {
  return engineers.value.find((item) => item.id === id)?.realName || '未选择'
}

async function assign(ticket) {
  const engineerId = choices.value[ticket.ticketNo]
  if (!engineerId || busy.value) return
  busy.value = true
  error.value = ''
  try {
    await api(`/tickets/${encodeURIComponent(ticket.ticketNo)}/assign`, {
      method: 'POST',
      body: { engineerId: Number(engineerId) }
    })
    flash(`已将 ${ticket.ticketNo} 指派给 ${engineerName(engineerId)}`)
    await load()
    await notifyRefresh()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="dispatch-page fade-up">
    <div class="dispatch-head">
      <div>
        <p class="eyebrow">DISPATCH CENTER</p>
        <h2>派单调度台</h2>
        <p>按技能组、在手负载、SLA 达标率与满意度为待派单工单推荐工程师，也可手动改派。</p>
      </div>
      <div class="row">
        <button class="btn secondary small" type="button" :disabled="loading" @click="load">刷新负载</button>
        <button class="btn small" type="button" @click="navigate('settings')">自动派单配置</button>
      </div>
    </div>

    <div class="dispatch-stats">
      <div class="d-stat"><strong>{{ totals.pending }}</strong><span>抢单池待派单</span></div>
      <div class="d-stat"><strong>{{ totals.active }}</strong><span>工程师在手总量</span></div>
      <div class="d-stat"><strong>{{ totals.capacity }}</strong><span>团队负载上限</span></div>
      <div class="d-stat" :class="{ danger: overloaded }"><strong>{{ overloaded }}</strong><span>满载工程师</span></div>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>
    <div v-if="loading" class="loading-row"><span class="spinner dark"></span>正在汇总工程师负载…</div>

    <template v-if="!loading">
      <section class="card pool-card">
        <div class="card-head">
          <div>
            <p class="eyebrow">WAITING ASSIGNMENT</p>
            <h3>待派单 / 抢单池</h3>
            <p>未派出的工单会实时展示在这里；选择工程师后立即写入时间线并通知对方。</p>
          </div>
          <span class="chip amber">{{ pending.length }} 张待处理</span>
        </div>
        <div v-if="!pending.length" class="empty-state compact">
          <span>✓</span>
          <p>抢单池已清空</p>
          <small>所有新工单均已成功派单。</small>
        </div>
        <div v-else class="pool-list">
          <div v-for="ticket in pending" :key="ticket.ticketNo" class="pool-item">
            <div class="pool-main">
              <div class="row wrap">
                <span class="mono">{{ ticket.ticketNo }}</span>
                <span class="chip" :class="PRIORITY_COLORS[ticket.priority]">{{ PRIORITY_LABELS[ticket.priority] }}</span>
                <span class="chip slate">{{ categoryLabel(ticket.category) }}</span>
                <span v-if="ticket.responseRemainingSeconds !== null && ticket.responseRemainingSeconds <= 0" class="chip red">响应 SLA 已违约</span>
                <span v-else-if="ticket.responseRemainingSeconds !== null && ticket.responseRemainingSeconds < 1800" class="chip amber">响应将在 {{ Math.ceil(ticket.responseRemainingSeconds / 60) }} 分钟内超时</span>
              </div>
              <h3>{{ ticket.title }}</h3>
              <p class="muted small">
                报修人 {{ ticket.requesterName }} · {{ ticket.assetNo || '未关联设备' }} · 创建于 {{ dateTime(ticket.createdAt) }}（{{ timeAgo(ticket.createdAt) }}）
              </p>
            </div>
            <div class="pool-action">
              <label class="field">
                <span>指派给</span>
                <select v-model="choices[ticket.ticketNo]">
                  <option :value="null" disabled>选择工程师</option>
                  <option v-for="engineer in engineers" :key="engineer.id" :value="engineer.id">
                    {{ engineer.realName }} · 在手 {{ engineer.activeLoad }}/{{ engineer.maxLoad }} · {{ engineer.workStatus === 'ONLINE' ? '在岗' : '离线' }}
                  </option>
                </select>
              </label>
              <div class="row">
                <span v-if="recommend(ticket)" class="recommend">推荐：{{ recommend(ticket).realName }}</span>
                <button class="btn small" type="button" :disabled="busy || !choices[ticket.ticketNo]" @click="assign(ticket)">确认派单</button>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section class="engineer-section">
        <div class="section-head">
          <div>
            <p class="eyebrow">ENGINEER CAPACITY</p>
            <h3>工程师技能与实时负载</h3>
          </div>
          <span class="muted small">{{ totals.online }} 人在岗 · 负载按 P1=2.0 / P2=1.5 / P3、P4=1.0 加权</span>
        </div>
        <div class="engineer-grid">
          <article v-for="engineer in engineers" :key="engineer.id" class="engineer-card" :class="{ offline: engineer.workStatus !== 'ONLINE' }">
            <div class="engineer-top">
              <span class="avatar">{{ engineer.realName.slice(0, 1) }}</span>
              <div class="engineer-name">
                <strong>{{ engineer.realName }}</strong>
                <small>{{ engineer.username }}</small>
              </div>
              <span class="chip" :class="engineer.workStatus === 'ONLINE' ? 'teal' : 'muted'">{{ engineer.workStatus === 'ONLINE' ? '在岗' : '离线' }}</span>
            </div>
            <div class="load-block">
              <div class="load-label">
                <span>在手负载</span>
                <strong>{{ engineer.activeLoad }} <small>/ {{ engineer.maxLoad }}</small></strong>
              </div>
              <div class="meter" :class="loadTone(engineer)"><span :style="{ width: loadRatio(engineer) + '%' }"></span></div>
              <small class="muted">加权负载 {{ Number(engineer.weightedLoad || 0).toFixed(1) }}</small>
            </div>
            <div class="skill-row">
              <span v-for="skill in skills(engineer.skillTagsJson)" :key="skill" class="chip slate">{{ categoryLabel(skill) }}</span>
              <span v-if="!skills(engineer.skillTagsJson).length" class="muted small">未配置技能标签</span>
            </div>
            <div class="engineer-stats">
              <div><strong>{{ engineer.resolvedCount }}</strong><span>已解决</span></div>
              <div><strong>{{ Math.round((engineer.resolveSlaRate || 0) * 100) }}%</strong><span>SLA 达标</span></div>
              <div><strong>{{ engineer.avgRating ? Number(engineer.avgRating).toFixed(1) : '—' }}</strong><span>满意度</span></div>
            </div>
          </article>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.dispatch-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 16px; }
.dispatch-head h2 { margin: 0 0 5px; font-size: 24px; }
.dispatch-head p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.dispatch-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin-bottom: 15px; }
.d-stat { background: #fff; border: 1px solid var(--line); border-radius: 13px; padding: 13px 15px; display: grid; gap: 2px; }
.d-stat strong { font-size: 23px; letter-spacing: -.03em; line-height: 1.1; color: #1b4a45; }
.d-stat span { font-size: 10px; color: var(--muted); }
.d-stat.danger strong { color: #b7352e; }
.pool-card { padding: 18px; margin-bottom: 18px; }
.pool-card .card-head { margin-bottom: 8px; }
.pool-list { display: grid; }
.pool-item { display: flex; justify-content: space-between; align-items: center; gap: 16px; padding: 13px 0; border-top: 1px solid var(--line-soft); }
.pool-main { min-width: 0; }
.pool-main .row { margin-bottom: 6px; }
.pool-main .mono { font-size: 10px; color: #78918c; }
.pool-main .chip { font-size: 8px; padding: 2px 6px; }
.pool-main h3 { margin: 0 0 3px; font-size: 14px; }
.pool-main p { margin: 0; font-size: 10px; }
.pool-action { flex: 0 0 260px; display: grid; gap: 7px; }
.pool-action .field { gap: 4px; }
.pool-action .field > span { font-size: 9px; }
.pool-action select { padding: 7px 9px; font-size: 10px; border-radius: 8px; }
.pool-action .row { justify-content: flex-end; }
.recommend { font-size: 9px; color: #2a8778; margin-right: auto; }
.engineer-section { }
.section-head { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 11px; }
.section-head h3 { margin: 0; font-size: 17px; }
.engineer-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.engineer-card { background: #fff; border: 1px solid var(--line); border-radius: 15px; padding: 15px; box-shadow: var(--shadow); display: grid; gap: 12px; }
.engineer-card.offline { opacity: .68; }
.engineer-top { display: flex; align-items: center; gap: 9px; }
.engineer-top .avatar { flex: 0 0 34px; width: 34px; height: 34px; border-radius: 10px; background: #e1f1ed; color: #176d61; font-weight: 900; }
.engineer-name { flex: 1; display: grid; gap: 1px; }
.engineer-name strong { font-size: 13px; }
.engineer-name small { font-size: 9px; color: var(--muted); }
.engineer-top .chip { font-size: 8px; }
.load-block { display: grid; gap: 5px; }
.load-label { display: flex; justify-content: space-between; align-items: baseline; font-size: 10px; color: #6d8782; }
.load-label strong { font-size: 14px; color: #254a45; }
.load-label small { font-size: 9px; font-weight: 400; color: var(--muted); }
.load-block > small { font-size: 9px; }
.skill-row { display: flex; flex-wrap: wrap; gap: 4px; min-height: 20px; }
.skill-row .chip { font-size: 8px; padding: 2px 6px; }
.engineer-stats { display: grid; grid-template-columns: repeat(3, 1fr); border-top: 1px solid var(--line-soft); padding-top: 10px; }
.engineer-stats div { display: grid; gap: 1px; }
.engineer-stats strong { font-size: 14px; color: #1d4d47; }
.engineer-stats span { font-size: 8px; color: var(--muted); }
@media (max-width: 1050px) {
  .engineer-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 800px) {
  .pool-item { flex-direction: column; align-items: stretch; }
  .pool-action { flex-basis: auto; }
  .dispatch-head { flex-direction: column; }
  .dispatch-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .engineer-grid { grid-template-columns: 1fr; }
}
</style>
