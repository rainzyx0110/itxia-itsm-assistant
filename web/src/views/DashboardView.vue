<script setup>
import { inject, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts/core'
import { LineChart, BarChart, PieChart } from 'echarts/charts'
import { TooltipComponent, LegendComponent, GridComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { PhArrowsClockwise, PhArrowUpRight, PhTimer, PhClock, PhArrowUUpLeft, PhStar } from '@phosphor-icons/vue'
import { api } from '../api'
import { CATEGORY_LABELS, PRIORITY_LABELS, duration, percent } from '../format'

echarts.use([LineChart, BarChart, PieChart, TooltipComponent, LegendComponent, GridComponent, CanvasRenderer])
const refreshed = ref('')
const navigate = inject('navigate', () => {})
const data = ref(null)
const loading = ref(true)
const error = ref('')
const trendEl = ref(null)
const categoryEl = ref(null)
const engineerEl = ref(null)
const priorityEl = ref(null)
const charts = []
let resizeHandler = null

async function load() {
  loading.value = true
  error.value = ''
  try {
    data.value = await api('/dashboard')
    await nextTick()
    renderCharts()
    refreshed.value = new Date().toLocaleTimeString('zh-CN', { hour12:false })
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

function renderCharts() {
  if (!data.value) return
  disposeCharts()
  const palette = ['#5a48ee','#10b89c','#f1a23d','#86acff','#ab6ae2','#e85a73','#43b9ee']
  const axis = { axisLine: { lineStyle: { color: 'var(--line)' } }, axisTick: { show: false }, axisLabel: { color: '#777e97', fontSize: 12 }, splitLine: { lineStyle: { color: '#eff0f7' } } }

  if (trendEl.value) {
    const trend = data.value.trends || []
    const chart = echarts.init(trendEl.value)
    chart.setOption({
      animation: !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      color: palette,
      tooltip: { trigger: 'axis', textStyle: { fontSize: 12 } },
      legend: { bottom: 0, icon: 'roundRect', itemWidth: 9, itemHeight: 5, textStyle: { color: '#5c6381', fontSize: 12 } },
      grid: { left: 24, right: 28, top: 24, bottom: 56 },
      xAxis: { type: 'category', data: trend.map((item) => item.date.slice(5)), boundaryGap: false, ...axis },
      yAxis: { type: 'value', minInterval: 1, ...axis },
      series: [
        { name: '新增工单', type: 'line', smooth: true, symbolSize: 5, lineStyle: { width: 2.3 }, areaStyle: { color: 'rgba(95,74,242,.12)' }, data: trend.map((item) => item.created) },
        { name: '解决工单', type: 'line', smooth: true, symbolSize: 4, lineStyle: { width: 2 }, data: trend.map((item) => item.resolved) },
        { name: 'AI 排障会话', type: 'line', smooth: true, symbolSize: 4, lineStyle: { width: 1.8, type: 'dashed' }, data: trend.map((item) => item.aiSessions) },
        { name: '自助解决', type: 'bar', barWidth: 7, itemStyle: { borderRadius: [3, 3, 0, 0] }, data: trend.map((item) => item.selfResolved) }
      ]
    })
    charts.push(chart)
  }

  if (categoryEl.value) {
    const rows = data.value.categories || []
    const chart = echarts.init(categoryEl.value)
    chart.setOption({
      animation: !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      color: palette,
      tooltip: { trigger: 'item', formatter: '{b}<br/>{c} 张（{d}%）' },
      legend: { orient: 'vertical', right: 0, top: 'middle', icon: 'circle', itemWidth: 8, itemHeight: 8, textStyle: { color: '#5c6381', fontSize: 12 }, formatter: (name) => `${CATEGORY_LABELS[name] || name}   ${rows.find(item => item.name === name)?.value || 0}` },
      series: [{
        type: 'pie', radius: ['46%', '66%'], center: ['33%', '50%'], avoidLabelOverlap: true,
        itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 3 },
        label: { show: true, position: 'center', formatter: () => `${rows.reduce((sum, item) => sum + item.value, 0)}\n工单`, color: '#181a32', fontSize: 15, fontWeight: 800, lineHeight: 19 },
        emphasis: { label: { show: true } },
        data: rows.map((item) => ({ name: item.name, value: item.value }))
      }]
    })
    charts.push(chart)
  }

  if (engineerEl.value) {
    const rows = [...(data.value.engineers || [])].sort((a, b) => b.resolvedCount - a.resolvedCount)
    const chart = echarts.init(engineerEl.value)
    chart.setOption({
      animation: !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      color: ['#6353ec','#fab24a','#00a586'],
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { top: 0, right: 0, icon: 'roundRect', itemWidth: 9, itemHeight: 5, textStyle: { color: '#5c6381', fontSize: 12 } },
      grid: { left: 34, right: 16, top: 34, bottom: 28 },
      xAxis: { type: 'category', data: rows.map((item) => item.realName), ...axis },
      yAxis: [
        { type: 'value', minInterval: 1, ...axis, name: '数量', nameTextStyle: { color: '#8ba09c', fontSize: 9 } },
        { type: 'value', min: 0, max: 100, ...axis, name: '达标率 %', nameTextStyle: { color: '#8ba09c', fontSize: 9 }, splitLine: { show: false } }
      ],
      series: [
        { name: '已解决', type: 'bar', barWidth: 16, itemStyle: { borderRadius: [5, 5, 0, 0] }, data: rows.map((item) => item.resolvedCount) },
        { name: '满意度', type: 'bar', barWidth: 16, itemStyle: { borderRadius: [5, 5, 0, 0] }, data: rows.map((item) => item.avgRating) },
        { name: 'SLA 达标率', type: 'line', yAxisIndex: 1, smooth: true, symbolSize: 6, lineStyle: { width: 2.2 }, data: rows.map((item) => Math.round(item.resolveSlaRate * 100)) }
      ]
    })
    charts.push(chart)
  }

  if (priorityEl.value) {
    const rows = data.value.priorities || []
    const chart = echarts.init(priorityEl.value)
    chart.setOption({
      animation: !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      color: ['#d66057', '#d4972e', '#4e6fc7', '#8ba39e'],
      grid: { left: 60, right: 20, top: 10, bottom: 16 },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      xAxis: { type: 'value', minInterval: 1, ...axis },
      yAxis: { type: 'category', inverse: true, data: rows.map((item) => PRIORITY_LABELS[item.name] || item.name), ...axis },
      series: [{
        type: 'bar', barWidth: 13, data: rows.map((item, index) => ({ value: item.value, itemStyle: { color: ['#d66057', '#d4972e', '#4e6fc7', '#8ba39e'][index % 4], borderRadius: [0, 5, 5, 0] } })),
        label: { show: true, position: 'right', fontSize: 12, color: '#5b7772' }
      }]
    })
    charts.push(chart)
  }
}

function disposeCharts() {
  while (charts.length) charts.pop().dispose()
}

function kpiCards() {
  if (!data.value) return []
  const o = data.value.overview
  return [
    { label: '工单总量', value: o.totalTickets, unit: '张', hint: `今日新增 ${o.todayTickets} 张`, tone: 'teal', rate: null },
    { label: '进行中工单', value: o.openTickets, unit: '张', hint: `${o.pendingAssign} 待派单 · ${o.waitingUser} 待补充`, tone: 'blue', rate: o.totalTickets ? o.openTickets / o.totalTickets * 100 : 0 },
    { label: 'AI 自助解决率', value: percent(o.selfServiceRate, 1), unit: '', hint: `${o.selfResolvedSessions}/${o.troubleshootSessions} 个排障会话`, tone: 'violet', rate: o.selfServiceRate },
    { label: '解决 SLA 达标率', value: percent(o.resolveSlaRate, 1), unit: '', hint: `响应达标率 ${percent(o.responseSlaRate, 1)}`, tone: 'amber', rate: o.resolveSlaRate },
    { label: '平均首次响应 MTTA', value: duration(Math.round(o.mttaSeconds)), unit: '', hint: '从创建到首次开始处理', tone: 'cyan', icon: PhTimer },
    { label: '平均解决 MTTR', value: duration(Math.round(o.mttrSeconds)), unit: '', hint: '已扣除挂起暂停时长', tone: 'teal', icon: PhClock },
    { label: '工单返工率', value: percent(o.reopenRate, 1), unit: '', hint: `催单升级 ${o.escalatedTickets} 张`, tone: 'red', icon: PhArrowUUpLeft },
    { label: '平均满意度', value: o.avgRating ? Number(o.avgRating).toFixed(2) : '—', unit: '/ 5', hint: `${o.reviewCount} 条员工评价`, tone: 'amber', icon: PhStar }
  ]
}

onMounted(async () => {
  resizeHandler = () => charts.forEach((chart) => chart.resize())
  window.addEventListener('resize', resizeHandler)
  await load()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeHandler)
  disposeCharts()
})
</script>

<template>
  <div class="dashboard fade-up">
    <div class="dash-head">
      <div>
        <h2>服务效能概览</h2>
        <p>{{ refreshed ? `上次更新 ${refreshed}` : '正在汇总服务数据' }}</p>
      </div>
      <div class="row">
        <button class="btn secondary small" type="button" :disabled="loading" @click="load"><PhArrowsClockwise :size="16"/>{{ loading ? '刷新中…' : '刷新数据' }}</button>
        <button class="btn small" type="button" @click="navigate('dispatch')">派单调度 <PhArrowUpRight :size="16"/></button>
      </div>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>
    <div v-if="loading && !data" class="card loading-row"><span class="spinner dark"></span>正在汇总服务数据…</div>

    <template v-if="data">
      <div class="kpi-grid">
        <div v-for="card in kpiCards().slice(0,4)" :key="card.label" class="kpi-card" :class="card.tone">
          <div class="kpi-top">
            <span class="kpi-label">{{ card.label }}</span>
            <svg v-if="card.rate != null" class="gauge" viewBox="0 0 44 44" aria-hidden="true">
              <circle cx="22" cy="22" r="18" stroke="#f0f1f7"/>
              <circle cx="22" cy="22" r="18" pathLength="100" stroke="currentColor" :stroke-dasharray="card.rate + ' 100'" stroke-linecap="round" transform="rotate(-90 22 22)"/>
            </svg>
            <svg v-else class="waves" viewBox="0 0 200 110" aria-hidden="true">
              <path v-for="i in 25" :key="i" :d="`M 0 ${140-i} Q 80 ${40-i*4} 125 ${75-i*2} T 210 ${30-i*3}`" />
            </svg>
          </div>
          <div class="kpi-value">{{ card.value }}<small v-if="card.unit">{{ card.unit }}</small></div>
          <span class="kpi-hint">{{ card.hint }}</span>
        </div>
      </div>

      <div class="dash-grid">
        <section class="card chart-card wide">
          <div class="card-head">
            <div>
              <h3>工单吞吐与 AI 排障趋势</h3>
              <p>新增 / 解决工单、AI 排障会话与自助解决数量</p>
            </div>
            <span class="chip teal">近 14 天</span>
          </div>
          <div ref="trendEl" class="chart tall"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <h3>故障分类分布</h3>
              <p>按工单分类统计</p>
            </div>
          </div>
          <div ref="categoryEl" class="chart tall"></div>
        </section>

        <section class="secondary-kpis card">
          <div v-for="card in kpiCards().slice(4)" :key="card.label">
            <span><component :is="card.icon" :size="18" weight="duotone"/> {{ card.label }}</span>
            <strong>{{ card.value }} {{ card.unit }}</strong>
            <small>{{ card.hint }}</small>
          </div>
        </section>
        <section class="card chart-card">
          <div class="card-head">
            <div>
              <h3>工程师处理效能</h3>
              <p>解决量、满意度与解决 SLA 达标率</p>
            </div>
          </div>
          <div ref="engineerEl" class="chart"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <h3>优先级分布</h3>
              <p>P1–P4 工单数量</p>
            </div>
          </div>
          <div ref="priorityEl" class="chart short"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <h3>当前在手负载</h3>
              <p>按在手工单 / 最大负载展示</p>
            </div>
            <button class="btn ghost small" type="button" @click="navigate('dispatch')">调度台 →</button>
          </div>
          <div class="load-list">
            <div v-for="engineer in data.engineers" :key="engineer.id" class="load-row">
              <span class="avatar">{{ engineer.realName.slice(0, 1) }}</span>
              <div class="load-meta">
                <div><strong>{{ engineer.realName }}</strong><small>{{ engineer.workStatus === 'ONLINE' ? '在岗' : '离线' }} · 已解决 {{ engineer.resolvedCount }} 张</small></div>
                <div class="meter" :class="{ warn: engineer.activeLoad >= engineer.maxLoad, danger: engineer.activeLoad > engineer.maxLoad }">
                  <span :style="{ width: Math.min(100, engineer.maxLoad ? (engineer.activeLoad / engineer.maxLoad) * 100 : 0) + '%' }"></span>
                </div>
              </div>
              <strong class="load-count">{{ engineer.activeLoad }}<small>/{{ engineer.maxLoad }}</small></strong>
            </div>
          </div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <h3>高频故障设备 TOP 5</h3>
              <p>用于识别老旧、频修设备</p>
            </div>
          </div>
          <div v-if="!data.topDevices?.length" class="empty-state compact"><span>▤</span><p>暂无关联设备的工单</p></div>
          <div v-else class="device-list">
            <div v-for="(device, index) in data.topDevices" :key="device.assetNo" class="device-row">
              <span class="device-rank">{{ index + 1 }}</span>
              <div>
                <strong>{{ device.brand }} {{ device.model }}</strong>
                <small class="mono">{{ device.assetNo }}</small>
              </div>
              <span class="chip amber">{{ device.ticketCount }} 次报修</span>
            </div>
          </div>
        </section>
      </div>

      <section class="insight-strip">
        <div class="insight-mark">✦</div>
        <div>
          <strong>自助解决率统计口径</strong>
          <p>共 {{ data.overview.troubleshootSessions }} 次排障，其中 {{ data.overview.selfResolvedSessions }} 次由员工确认解决。另有 {{ data.overview.silentSessions }} 次超过 30 分钟未反馈、未转工单，仅计入排障总数。</p>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.dash-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 18px; }
.dash-head h2 { margin: 0 0 5px; font-size: 25px; }
.dash-head p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 11px; margin-bottom: 16px; }
.kpi-card { background: #fff; border: 1px solid var(--line); border-radius: 15px; box-shadow: var(--shadow); padding: 15px 16px; position: relative; overflow: hidden; }
.kpi-card { padding:20px 24px }
.kpi-top { font-size:14px; color:var(--ink-2) }
.kpi-value { font-size:clamp(24px,2vw,30px); font-weight:600; line-height:1.3; margin:8px 0; letter-spacing:-.04em }
.kpi-value small { margin-left:8px; font-size:12px; font-weight:400 }
.kpi-hint,.secondary-kpis small { font-size:12px; color:var(--muted) }
.kpi-card:first-child { background:#5340e6; color:white; border-color:transparent }
.kpi-card:first-child span { color:#f1eeff }
.gauge { position:absolute; right:8%; top:24%; width:20%; max-width:60px; fill:none; stroke-width:5; color:#3c8aff }
.violet .gauge { color:#8861fb }
.amber .gauge { color:#0eb69b }
.waves { position:absolute; right:-10%; bottom:-10%; height:100%; stroke:#ffffff4a; fill:none }
.dash-grid { display:grid; grid-template-columns:minmax(0,1.55fr) minmax(0,1fr); gap:16px }
.secondary-kpis { grid-column:1/-1; display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:16px }
.secondary-kpis div { display:grid; gap:4px; padding-left:8px }
.secondary-kpis span { display:flex; align-items:center; gap:8px; color:var(--ink-2); font-size:14px }
.secondary-kpis svg { color:var(--teal) }
.secondary-kpis strong { font-size:20px; font-weight:600 }
.chart-card { padding: 16px 18px; min-width: 0; }
.chart-card .card-head { margin-bottom: 6px; }
.chart-card .card-head h3 { font-size: 16px; }
.chart-card .card-head p:last-child { font-size: 12px; }
.chart { width: 100%; height: 260px; }
.chart.tall { height: 254px; }
.chart.short { height: 210px; }
.load-list { display: grid; gap: 12px; padding-top: 4px; }
.load-row { display: flex; align-items: center; gap: 9px; }
.load-row .avatar { flex: 0 0 31px; width: 31px; height: 31px; border-radius: 9px; font-size: 12px; background: #e1f0ec; color: #166e62; }
.load-meta { flex: 1; display: grid; gap: 5px; }
.load-meta > div:first-child { display: flex; justify-content: space-between; align-items: baseline; }
.load-meta strong { font-size: 12px; }
.load-meta small { font-size: 12px; color: var(--muted); }
.load-count { font-size: 16px; color: #1d5d55; white-space: nowrap; }
.load-count small { font-size: 12px; color: var(--muted); font-weight: 400; }
.device-list { display: grid; gap: 3px; }
.device-row { display: flex; align-items: center; gap: 10px; padding: 9px 0; border-bottom: 1px solid var(--line-soft); }
.device-row:last-child { border-bottom: 0; }
.device-rank { width: 22px; height: 22px; display: grid; place-items: center; border-radius: 7px; background: #f0f5f4; color: #6e8a85; font-size: 12px; font-weight: 600; }
.device-row:first-child .device-rank { background: #fff1d7; color: #b17617; }
.device-row div { flex: 1; display: grid; gap: 2px; }
.device-row strong { font-size: 12px; }
.device-row small { font-size: 12px; color: var(--muted); }
.device-row .chip { font-size: 12px; }
.insight-strip { display: flex; gap: 11px; margin-top: 14px; background: #272949; border-radius: 14px; padding: 14px 17px; color: #c5e5dd; }
.insight-mark { flex: 0 0 28px; width: 28px; height: 28px; display: grid; place-items: center; border-radius: 9px; background: rgba(97, 225, 196, .16); color: #76e3c8; }
.insight-strip strong { display: block; margin-bottom: 3px; font-size: 12px; color: #f0fcf8; }
.insight-strip p { margin: 0; font-size: 12px; line-height: 1.65; color: #a6cbc3; }
.insight-strip code { background: rgba(255,255,255,.1); border-radius: 4px; padding: 1px 4px; }
@media (max-width: 1160px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .dash-grid { grid-template-columns: 1fr; }
  .secondary-kpis { grid-template-columns:1fr 1fr }
}
@media (max-width: 560px) {
  .dash-head { flex-direction: column; }
  .kpi-grid { grid-template-columns: 1fr 1fr; gap: 8px; }
  .kpi-card { padding: 12px; }
  .gauge { display:none }
  .kpi-value { font-size: 21px; }
  .chart-card { padding: 13px; }
}
</style>
