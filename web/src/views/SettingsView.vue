<script setup>
import { inject, onMounted, ref } from 'vue'
import { api } from '../api'
import { PRIORITY_COLORS, PRIORITY_LABELS } from '../format'

const flash = inject('flash', () => {})
const policies = ref([])
const settings = ref({ autoAssignEnabled: true, kcsAutoDraftEnabled: true })
const loading = ref(false)
const busyKey = ref('')
const error = ref('')
const priorityHints = {
  P1: '部门级断网 / 核心业务瘫痪',
  P2: '影响单人核心办公，如蓝屏、VPN 无法连接',
  P3: '一般软件安装 / 局部外设故障',
  P4: '日常咨询 / 非紧急配置调整'
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [rows, config] = await Promise.all([api('/sla/policies'), api('/settings')])
    policies.value = rows
    settings.value = config
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

async function savePolicy(policy) {
  busyKey.value = 'policy-' + policy.priority
  error.value = ''
  try {
    await api('/sla/policies/' + policy.priority, {
      method: 'PUT',
      body: {
        responseMinutes: Number(policy.responseMinutes),
        resolveMinutes: Number(policy.resolveMinutes),
        warningThresholdPct: Number(policy.warningThresholdPct),
        enabled: policy.enabled
      }
    })
    flash(`${POLICY_NAME(policy.priority)} 时效策略已保存`)
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busyKey.value = ''
  }
}

async function toggleSetting(key) {
  busyKey.value = key
  error.value = ''
  try {
    const path = key === 'autoAssignEnabled' ? '/settings/auto-assign' : '/settings/kcs-auto-draft'
    const next = { ...settings.value, [key]: !settings.value[key] }
    settings.value = await api(path, { method: 'PUT', body: { enabled: next[key] } })
    flash((key === 'autoAssignEnabled' ? '自动智能派单' : 'KCS 自动起草') + (next[key] ? '已启用' : '已关闭'))
  } catch (failure) {
    error.value = failure.message
  } finally {
    busyKey.value = ''
  }
}

function POLICY_NAME(priority) {
  return PRIORITY_LABELS[priority] || priority
}

onMounted(load)
</script>

<template>
  <div class="settings-page fade-up">
    <div class="settings-head">
      <div>
        <p class="eyebrow">SERVICE CONFIGURATION</p>
        <h2>服务规则与 SLA 配置</h2>
        <p>调整 P1–P4 响应 / 解决时长、预警阈值，以及自动派单与 KCS 自动起草开关；变更即时生效。</p>
      </div>
      <button class="btn secondary small" type="button" :disabled="loading" @click="load">重新加载</button>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>

    <section class="feature-toggles card">
      <div class="toggle-item">
        <div class="toggle-icon teal">⚙</div>
        <div>
          <h3>自动智能派单</h3>
          <p>创建工单后按「技能组 + 在手负载 + 30 天 SLA 达标率 + 满意度」评分自动派给最优在岗工程师；无人可用时进入抢单池。</p>
        </div>
        <button
          type="button"
          class="switch"
          :class="{ on: settings.autoAssignEnabled }"
          :disabled="busyKey === 'autoAssignEnabled'"
          role="switch"
          :aria-checked="settings.autoAssignEnabled"
          @click="toggleSetting('autoAssignEnabled')"
        ><span></span></button>
      </div>
      <div class="toggle-divider"></div>
      <div class="toggle-item">
        <div class="toggle-icon violet">✦</div>
        <div>
          <h3>KCS 自动起草</h3>
          <p>工程师结单并勾选「沉淀知识库」后，后台编译为标准 SOP 草稿或现有词条修订；涉及返工重开时自动作废未审核草稿。</p>
        </div>
        <button
          type="button"
          class="switch"
          :class="{ on: settings.kcsAutoDraftEnabled }"
          :disabled="busyKey === 'kcsAutoDraftEnabled'"
          role="switch"
          :aria-checked="settings.kcsAutoDraftEnabled"
          @click="toggleSetting('kcsAutoDraftEnabled')"
        ><span></span></button>
      </div>
    </section>

    <div v-if="loading" class="loading-row"><span class="spinner dark"></span>读取 SLA 策略…</div>
    <div v-else class="policy-grid">
      <article v-for="policy in policies" :key="policy.priority" class="policy-card card" :class="{ disabled: !policy.enabled }">
        <div class="policy-head">
          <div>
            <div class="row">
              <span class="chip" :class="PRIORITY_COLORS[policy.priority]">{{ PRIORITY_LABELS[policy.priority] }}</span>
              <span class="mono">SLA-P{{ policy.priority.slice(1) }}</span>
            </div>
            <h3>{{ priorityHints[policy.priority] }}</h3>
          </div>
          <button
            type="button"
            class="switch small"
            :class="{ on: policy.enabled }"
            role="switch"
            :aria-checked="policy.enabled"
            @click="policy.enabled = !policy.enabled"
          ><span></span></button>
        </div>
        <div class="policy-fields">
          <label class="field">
            <span>响应时限（分钟）</span>
            <input v-model.number="policy.responseMinutes" type="number" min="1" max="10080">
            <small>首次开始处理前的最长等待</small>
          </label>
          <label class="field">
            <span>解决时限（分钟）</span>
            <input v-model.number="policy.resolveMinutes" type="number" min="1" max="43200">
            <small>从创建起算，可扣减挂起时长</small>
          </label>
          <label class="field">
            <span>预警阈值（%）</span>
            <input v-model.number="policy.warningThresholdPct" type="number" min="1" max="100">
            <small>已用时间达到该比例时进入 WARNING</small>
          </label>
        </div>
        <div class="policy-preview">
          <div><span>响应</span><strong>{{ policy.responseMinutes }} 分钟</strong></div>
          <div><span>解决</span><strong>{{ Math.round(policy.resolveMinutes / 6) / 10 }} 小时</strong></div>
          <div><span>预警</span><strong>剩余 {{ 100 - policy.warningThresholdPct }}%</strong></div>
        </div>
        <button class="btn block" type="button" :disabled="busyKey === 'policy-' + policy.priority" @click="savePolicy(policy)">
          {{ busyKey === 'policy-' + policy.priority ? '保存中…' : '保存策略' }}
        </button>
      </article>
    </div>

    <section class="rules-card">
      <div class="rules-mark">◷</div>
      <div>
        <h3>SLA 计时口径</h3>
        <p>24×7 自然时计时；「待员工补充」与「待验收」期间暂停解决 SLA，恢复处理时累加暂停秒数并顺延解决截止时间。响应 SLA 在工程师首次开始处理时锁定；超时进入 <code>BREACHED</code> 并升级通知主管。1 分钟巡检通过状态迁移去重，不重复刷屏。</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.settings-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 16px; }
.settings-head h2 { margin: 0 0 5px; font-size: 24px; }
.settings-head p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.feature-toggles { padding: 17px 19px; margin-bottom: 15px; }
.toggle-item { display: flex; align-items: center; gap: 13px; }
.toggle-icon { flex: 0 0 39px; width: 39px; height: 39px; display: grid; place-items: center; border-radius: 11px; font-size: 16px; }
.toggle-icon.teal { background: #e3f3ef; color: #15776b; }
.toggle-icon.violet { background: #eee9ff; color: #7251b7; }
.toggle-item > div:nth-child(2) { flex: 1; }
.toggle-item h3 { margin: 0 0 3px; font-size: 14px; }
.toggle-item p { margin: 0; color: var(--muted); font-size: 10px; line-height: 1.65; max-width: 760px; }
.toggle-divider { height: 1px; background: var(--line-soft); margin: 14px 0; }
.switch { width: 42px; height: 24px; padding: 3px; border: 0; border-radius: 999px; background: #d4e1de; cursor: pointer; transition: .18s; flex: 0 0 42px; }
.switch span { display: block; width: 18px; height: 18px; border-radius: 50%; background: #fff; box-shadow: 0 2px 5px rgba(20, 45, 42, .18); transition: .18s; }
.switch.on { background: #1b9584; }
.switch.on span { transform: translateX(18px); }
.switch.small { width: 34px; height: 20px; flex-basis: 34px; padding: 2px; }
.switch.small span { width: 16px; height: 16px; }
.switch.small.on span { transform: translateX(14px); }
.policy-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 13px; }
.policy-card { padding: 17px; display: grid; gap: 13px; }
.policy-card.disabled { opacity: .75; }
.policy-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; }
.policy-head .row { margin-bottom: 6px; }
.policy-head .chip { font-size: 9px; }
.policy-head .mono { font-size: 9px; color: var(--muted); }
.policy-head h3 { margin: 0; font-size: 12px; color: #5c7772; font-weight: 500; }
.policy-fields { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 9px; }
.policy-fields .field > span { font-size: 10px; }
.policy-fields input { padding: 8px 9px; font-size: 12px; }
.policy-fields small { font-size: 8px; line-height: 1.4; }
.policy-preview { display: grid; grid-template-columns: repeat(3, 1fr); gap: 7px; padding: 9px 11px; border-radius: 9px; background: #f4f9f8; }
.policy-preview div { display: grid; gap: 1px; }
.policy-preview span { font-size: 8px; color: var(--muted); }
.policy-preview strong { font-size: 11px; color: #2a514c; }
.rules-card { display: flex; gap: 11px; margin-top: 15px; padding: 16px 18px; border-radius: 14px; background: #edf7f4; border: 1px solid #d5eae4; }
.rules-mark { flex: 0 0 31px; width: 31px; height: 31px; display: grid; place-items: center; border-radius: 9px; background: #d6efe8; color: #19786c; font-size: 16px; }
.rules-card h3 { margin: 0 0 4px; font-size: 12px; color: #214d48; }
.rules-card p { margin: 0; font-size: 10px; line-height: 1.7; color: #587771; }
.rules-card code { background: #fff; border-radius: 4px; padding: 1px 4px; }
@media (max-width: 900px) {
  .policy-grid { grid-template-columns: 1fr; }
  .settings-head { flex-direction: column; }
}
@media (max-width: 560px) {
  .policy-fields { grid-template-columns: 1fr; }
  .toggle-item { align-items: flex-start; }
}
</style>
