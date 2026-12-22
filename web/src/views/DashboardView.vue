<script setup>
import { inject, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { api } from '../api'
import { CATEGORY_LABELS, PRIORITY_LABELS, duration, percent } from '../format'

const flash = inject('flash', () => {})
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
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

function renderCharts() {
  if (!data.value) return
  disposeCharts()
  const palette = ['#178a79', '#4e6fc7', '#d4972e', '#8b68cb', '#49a7bc', '#d66057']
  const axis = { axisLine: { lineStyle: { color: '#dce9e5' } }, axisTick: { show: false }, axisLabel: { color: '#7e9792', fontSize: 10 }, splitLine: { lineStyle: { color: '#edf3f1' } } }

  if (trendEl.value) {
    const trend = data.value.trends || []
    const chart = echarts.init(trendEl.value)
    chart.setOption({
      color: palette,
      tooltip: { trigger: 'axis', textStyle: { fontSize: 11 } },
      legend: { bottom: 0, icon: 'roundRect', itemWidth: 9, itemHeight: 5, textStyle: { color: '#617c77', fontSize: 10 } },
      grid: { left: 34, right: 16, top: 16, bottom: 44 },
      xAxis: { type: 'category', data: trend.map((item) => item.date.slice(5)), boundaryGap: false, ...axis },
      yAxis: { type: 'value', minInterval: 1, ...axis },
      series: [
        { name: '新增工单', type: 'line', smooth: true, symbolSize: 5, lineStyle: { width: 2.3 }, areaStyle: { color: 'rgba(23,138,121,.09)' }, data: trend.map((item) => item.created) },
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
      color: palette,
      tooltip: { trigger: 'item', formatter: '{b}<br/>{c} 张（{d}%）' },
      legend: { orient: 'vertical', right: 0, top: 'middle', icon: 'circle', itemWidth: 8, itemHeight: 8, textStyle: { color: '#617c77', fontSize: 10 }, formatter: (name) => `${CATEGORY_LABELS[name] || name}` },
      series: [{
        type: 'pie', radius: ['52%', '72%'], center: ['36%', '50%'], avoidLabelOverlap: true,
        itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 3 },
        label: { show: true, position: 'center', formatter: () => `${rows.reduce((sum, item) => sum + item.value, 0)}\n工单`, color: '#284946', fontSize: 15, fontWeight: 800, lineHeight: 19 },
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
      color: ['#178a79', '#d4972e', '#4e6fc7'],
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { top: 0, right: 0, icon: 'roundRect', itemWidth: 9, itemHeight: 5, textStyle: { color: '#617c77', fontSize: 10 } },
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
      color: ['#d66057', '#d4972e', '#4e6fc7', '#8ba39e'],
      grid: { left: 60, right: 20, top: 10, bottom: 16 },
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      xAxis: { type: 'value', minInterval: 1, ...axis },
      yAxis: { type: 'category', inverse: true, data: rows.map((item) => PRIORITY_LABELS[item.name] || item.name), ...axis },
      series: [{
        type: 'bar', barWidth: 13, data: rows.map((item, index) => ({ value: item.value, itemStyle: { color: ['#d66057', '#d4972e', '#4e6fc7', '#8ba39e'][index % 4], borderRadius: [0, 5, 5, 0] } })),
        label: { show: true, position: 'right', fontSize: 10, color: '#5b7772' }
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
    { label: '工单总量', value: o.totalTickets, unit: '张', hint: `今日新增 ${o.todayTickets} 张`, tone: 'teal', icon: '◫' },
    { label: '进行中工单', value: o.openTickets, unit: '张', hint: `${o.pendingAssign} 待派单 · ${o.waitingUser} 待补充`, tone: 'blue', icon: '◈' },
    { label: 'AI 自助拦截率', value: percent(o.selfServiceRate, 1), unit: '', hint: `${o.selfResolvedSessions}/${o.troubleshootSessions} 个排障会话`, tone: 'violet', icon: '✦', raw: true },
    { label: '解决 SLA 达标率', value: percent(o.resolveSlaRate, 1), unit: '', hint: `响应达标率 ${percent(o.responseSlaRate, 1)}`, tone: 'amber', icon: '✓', raw: true },
    { label: '平均首次响应 MTTA', value: duration(Math.round(o.mttaSeconds)), unit: '', hint: '从创建到首次开始处理', tone: 'cyan', icon: '◷' },
    { label: '平均解决 MTTR', value: duration(Math.round(o.mttrSeconds)), unit: '', hint: '已扣除挂起暂停时长', tone: 'teal', icon: '◴' },
    { label: '工单返工率', value: percent(o.reopenRate, 1), unit: '', hint: `催单升级 ${o.escalatedTickets} 张`, tone: 'red', icon: '↺' },
    { label: '平均满意度', value: o.avgRating ? Number(o.avgRating).toFixed(2) : '—', unit: '/ 5', hint: `${o.reviewCount} 条员工评价`, tone: 'amber', icon: '★' }
  ]
}

function toneClass(tone) {
  return tone || 'teal'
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
        <p class="eyebrow">OPERATIONS COMMAND CENTER</p>
        <h2>服务时效与效能大屏</h2>
        <p>实时观察报修吞吐、SLA 达标、AI 自助拦截与工程师负载。历史演示数据覆盖近 14 天。</p>
      </div>
      <div class="row">
        <button class="btn secondary small" type="button" :disabled="loading" @click="load">{{ loading ? '刷新中…' : '刷新数据' }}</button>
        <button class="btn small" type="button" @click="navigate('dispatch')">进入派单调度</button>
      </div>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>
    <div v-if="loading && !data" class="card loading-row"><span class="spinner dark"></span>正在汇总服务数据…</div>

    <template v-if="data">
      <div class="kpi-grid">
        <div v-for="card in kpiCards()" :key="card.label" class="kpi-card" :class="toneClass(card.tone)">
          <div class="kpi-top">
            <span class="kpi-label">{{ card.label }}</span>
            <span class="kpi-icon">{{ card.icon }}</span>
          </div>
          <div class="kpi-value">{{ card.value }}<small v-if="card.unit">{{ card.unit }}</small></div>
          <span class="kpi-hint">{{ card.hint }}</span>
        </div>
      </div>

      <div class="dash-grid">
        <section class="card chart-card wide">
          <div class="card-head">
            <div>
              <p class="eyebrow">14-DAY TREND</p>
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
              <p class="eyebrow">CATEGORY MIX</p>
              <h3>故障分类分布</h3>
              <p>按工单分类统计</p>
            </div>
          </div>
          <div ref="categoryEl" class="chart tall"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <p class="eyebrow">ENGINEER PERFORMANCE</p>
              <h3>工程师处理效能</h3>
              <p>解决量、满意度与解决 SLA 达标率</p>
            </div>
          </div>
          <div ref="engineerEl" class="chart"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <p class="eyebrow">PRIORITY MIX</p>
              <h3>优先级分布</h3>
              <p>P1–P4 工单数量</p>
            </div>
          </div>
          <div ref="priorityEl" class="chart short"></div>
        </section>

        <section class="card chart-card">
          <div class="card-head">
            <div>
              <p class="eyebrow">ENGINEER LOAD</p>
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
              <p class="eyebrow">TOP DEVICES</p>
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
          <strong>答辩演示提示</strong>
          <p>自助拦截率口径：<code>has_troubleshoot=1</code> 的会话中，员工点击“已解决”或 30 分钟未转报修自动结算为 <code>SELF_RESOLVED</code> 的占比；当前为 {{ data.overview.selfResolvedSessions }} / {{ data.overview.troubleshootSessions }}。</p>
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
.kpi-card::before { content: ""; position: absolute; left: 0; top: 0; bottom: 0; width: 3px; background: #2aa18d; }
.kpi-card.blue::before { background: #4e6fc7; }
.kpi-card.violet::before { background: #8b68cb; }
.kpi-card.amber::before { background: #d4972e; }
.kpi-card.cyan::before { background: #49a7bc; }
.kpi-card.red::before { background: #d66057; }
.kpi-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.kpi-label { font-size: 11px; color: #6e8883; font-weight: 700; }
.kpi-icon { width: 26px; height: 26px; display: grid; place-items: center; border-radius: 8px; background: #edf7f4; color: #1b8577; font-size: 12px; }
.kpi-card.blue .kpi-icon { background: #edf1ff; color: #4665b8; }
.kpi-card.violet .kpi-icon { background: #f1edff; color: #7452b8; }
.kpi-card.amber .kpi-icon { background: #fff5e4; color: #b47a18; }
.kpi-card.cyan .kpi-icon { background: #eaf7fb; color: #2a8da4; }
.kpi-card.red .kpi-icon { background: #fff0ee; color: #c34b43; }
.kpi-value { font-size: 27px; line-height: 1.15; letter-spacing: -.04em; font-weight: 900; color: #183936; }
.kpi-value small { margin-left: 4px; font-size: 11px; color: #819893; font-weight: 400; letter-spacing: 0; }
.kpi-hint { display: block; margin-top: 5px; font-size: 10px; color: #8aa09c; }
.dash-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.chart-card { padding: 16px 18px; min-width: 0; }
.chart-card.wide { grid-column: span 2; }
.chart-card .card-head { margin-bottom: 6px; }
.chart-card .card-head h3 { font-size: 15px; }
.chart-card .card-head p:last-child { font-size: 10px; }
.chart { width: 100%; height: 260px; }
.chart.tall { height: 290px; }
.chart.short { height: 210px; }
.load-list { display: grid; gap: 12px; padding-top: 4px; }
.load-row { display: flex; align-items: center; gap: 9px; }
.load-row .avatar { flex: 0 0 31px; width: 31px; height: 31px; border-radius: 9px; font-size: 12px; background: #e1f0ec; color: #166e62; }
.load-meta { flex: 1; display: grid; gap: 5px; }
.load-meta > div:first-child { display: flex; justify-content: space-between; align-items: baseline; }
.load-meta strong { font-size: 11px; }
.load-meta small { font-size: 9px; color: var(--muted); }
.load-count { font-size: 15px; color: #1d5d55; white-space: nowrap; }
.load-count small { font-size: 9px; color: var(--muted); font-weight: 400; }
.device-list { display: grid; gap: 3px; }
.device-row { display: flex; align-items: center; gap: 10px; padding: 9px 0; border-bottom: 1px solid var(--line-soft); }
.device-row:last-child { border-bottom: 0; }
.device-rank { width: 22px; height: 22px; display: grid; place-items: center; border-radius: 7px; background: #f0f5f4; color: #6e8a85; font-size: 10px; font-weight: 800; }
.device-row:first-child .device-rank { background: #fff1d7; color: #b17617; }
.device-row div { flex: 1; display: grid; gap: 2px; }
.device-row strong { font-size: 11px; }
.device-row small { font-size: 9px; color: var(--muted); }
.device-row .chip { font-size: 8px; }
.insight-strip { display: flex; gap: 11px; margin-top: 14px; background: linear-gradient(135deg, #0d3538, #0d4d46); border-radius: 14px; padding: 14px 17px; color: #c5e5dd; }
.insight-mark { flex: 0 0 28px; width: 28px; height: 28px; display: grid; place-items: center; border-radius: 9px; background: rgba(97, 225, 196, .16); color: #76e3c8; }
.insight-strip strong { display: block; margin-bottom: 3px; font-size: 11px; color: #f0fcf8; }
.insight-strip p { margin: 0; font-size: 10px; line-height: 1.65; color: #a6cbc3; }
.insight-strip code { background: rgba(255,255,255,.1); border-radius: 4px; padding: 1px 4px; }
@media (max-width: 1100px) {
  .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .dash-grid { grid-template-columns: 1fr; }
  .chart-card.wide { grid-column: auto; }
}
@media (max-width: 560px) {
  .dash-head { flex-direction: column; }
  .kpi-grid { grid-template-columns: 1fr 1fr; gap: 8px; }
  .kpi-card { padding: 12px; }
  .kpi-value { font-size: 21px; }
  .chart-card { padding: 13px; }
}
</style>
