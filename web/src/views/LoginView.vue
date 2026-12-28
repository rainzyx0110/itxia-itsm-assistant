<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { ROLE_LABELS } from '../format'

import { PhHeadset, PhWrench, PhChartLineUp, PhArrowRight, PhCaretDown, PhShieldCheck } from '@phosphor-icons/vue'
import CoreArt from '../CoreArt.vue'

const roles = [
  { user: 'employee', icon: PhHeadset, description: '智能排障与报修' },
  { user: 'engineer', icon: PhWrench, description: '接单与处理' },
  { user: 'supervisor', icon: PhChartLineUp, description: '服务效能与调度' }
]
const manual = ref(false)
const more = ref(false)
const primary = computed(() => roles.map(role => ({ ...role, account: demoAccounts.value.find(a => a.username === role.user) })).filter(r => r.account))
const others = computed(() => demoAccounts.value.filter(a => !roles.some(r => r.user === a.username)))
const ready = ref(false)

const emit = defineEmits(['login'])
const username = ref('')
const password = ref('')
const demoAccounts = ref([])
const busy = ref(false)
const error = ref('')

async function manualLogin() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const session = await api('/auth/login', {
      method: 'POST',
      body: { username: username.value.trim(), password: password.value }
    })
    emit('login', session)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function demoLogin(account) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const session = await api('/auth/demo-login', {
      method: 'POST',
      body: { username: account.username }
    })
    emit('login', session)
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  try {
    demoAccounts.value = await api('/auth/demo-accounts')
  } catch {
    demoAccounts.value = []
  } finally {
    ready.value = true
  }
})
</script>

<template>
  <main class="login">
    <section class="stage">
      <div class="wordmark"><img src="/favicon.svg" alt="">IT侠<span>企业运维服务台</span></div>
      <div class="scene">
        <CoreArt />
        <h1>让 IT 服务触手可及</h1>
        <p>员工自助排障，工程师接单，主管跟踪服务进度。</p>
      </div>
      <small>ITXIA &nbsp; / &nbsp; ENTERPRISE SERVICE DESK</small>
    </section>
    <section class="entry">
      <div v-if="ready" class="entry-inner fade-up">
        <h2>欢迎回来</h2>
        <p>{{ demoAccounts.length && !manual ? '选择演示角色，直接进入对应工作台' : '使用企业账号登录 IT侠 服务台' }}</p>
        <div v-if="demoAccounts.length" class="switch" role="group" aria-label="登录方式">
          <button v-for="(tab,i) in ['角色体验','账号登录']" :key="tab" :aria-pressed="manual === !!i" @click="manual = !!i; error = ''">{{ tab }}</button>
        </div>
        <div v-if="!manual && demoAccounts.length" class="role-list">
          <button v-for="item in primary" :key="item.user" class="entry-role" :class="item.user" :disabled="busy" @click="demoLogin(item.account)">
            <span class="symbol"><component :is="item.icon" :size="26" weight="duotone"/></span>
            <span><strong>{{ ROLE_LABELS[item.account.role] }}</strong><small>{{ item.account.realName }} · {{ item.description }}</small></span>
            <PhArrowRight class="arrow" :size="20"/>
          </button>
          <button v-if="others.length" class="more" :aria-expanded="more" @click="more = !more">{{ more ? '收起' : '更多演示账号' }} <PhCaretDown :style="{ transform: more ? 'rotate(180deg)' : '' }"/></button>
          <div v-if="more" class="others">
            <button v-for="a in others" :key="a.username" :disabled="busy" @click="demoLogin(a)">{{ a.realName }} · {{ a.username }}</button>
          </div>
        </div>
        <form v-else @submit.prevent="manualLogin">
          <label>账号<input v-model.trim="username" autocomplete="username" placeholder="请输入企业账号" maxlength="64" required></label>
          <label>密码<input v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" required></label>
          <button class="btn" :disabled="busy">{{ busy ? '登录中…' : '登录工作台' }}<PhArrowRight/></button>
        </form>
        <p v-if="error" class="error-banner" role="alert">{{ error }}</p>
      </div>
      <div v-else role="status">正在连接服务台…</div>
      <small class="privacy"><PhShieldCheck :size="16"/> 截图在本地识别，工单操作经你确认后执行</small>
    </section>
  </main>
</template>

<style scoped>
.login { min-height:100dvh; display:grid; grid-template-columns: 54% 1fr; background:white; }
.stage { position:relative; display:grid; place-items:center; padding:96px 32px; background:#eff1ff; overflow:hidden; isolation:isolate }
.stage::before { content:""; position:absolute; inset:0; background-image:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='22' height='22'%3E%3Ccircle fill='%23929ce7' r='1' cx='1' cy='1'/%3E%3C/svg%3E");opacity:.34;z-index:-1;mask-image:radial-gradient(ellipse at center,black,transparent 82%) }
.stage::after { content:""; position:absolute; width:60%; height:38%; background:#c4caff; filter:blur(100px); z-index:-2; border-radius:50%; top:24% }
.wordmark, .stage > small { position:absolute; left:7%; }
.wordmark { top:40px; display:flex; align-items:center; font-size:24px; font-weight:700; gap:12px }
.wordmark img { width:40px }
.wordmark span { padding-left:16px; border-left:1px solid #c5c9e1; font-size:14px; color:#515775; font-weight:500 }
.stage > small,.privacy { bottom:32px; color:#717998; font-size:12px; letter-spacing:.08em }
.scene { width:min(100%,690px); text-align:center }
.scene svg { max-height:52vh }
.scene h1 { font-size:clamp(30px,3.3vw,48px); margin:16px auto; letter-spacing:-.04em }
.scene p,.entry-inner > p { color:var(--muted); font-size:16px; margin:0 }
.entry { position:relative; display:grid; place-items:center; padding:80px 32px 96px }
.entry-inner { width:min(100%,400px) }
.entry-inner h2 { font-size:36px; margin:0 0 8px }
.switch { display:flex; background:#f3f4f9; padding:4px; border-radius:12px; margin:32px 0 24px }
button { cursor:pointer; border:0; background:transparent; font-size:14px }
.switch button { flex:1; border-radius:8px; padding:8px; color:var(--muted) }
.switch [aria-pressed=true] { background:#fff; color:var(--teal); font-weight:600; box-shadow:0 2px 6px #2b306214 }
.role-list,form { display:grid; gap:12px }
.entry-role { display:flex; align-items:center; gap:16px; padding:16px; text-align:left; border:1px solid var(--line); border-radius:16px; transition:transform .5s var(--curve),border-color .3s var(--curve),box-shadow .3s var(--curve) }
.symbol { display:grid; place-items:center; width:48px; height:48px; background:#eceaff; color:#563cf4; border-radius:12px }
.engineer .symbol { background:#e4f3ff; color:#236ee7 }
.supervisor .symbol { background:#def9f5; color:#058578 }
.entry-role strong { font-size:16px; font-weight:600 }
.entry-role small { display:block; margin-top:4px; font-size:12px; color:var(--muted) }
.arrow { margin-left:auto; margin-right:8px; color:#939bb2 }
.entry-role:hover,.entry-role:focus-visible { transform:translateY(-2px); border-color:#8a7aff; box-shadow:0 8px 24px #482bd913 }
.entry-role:hover .arrow,.more:hover { color:var(--teal) }
.more,.privacy { display:flex; align-items:center; justify-content:center; gap:8px; color:var(--muted); margin-top:12px }
.privacy { position:absolute; letter-spacing:0; bottom:32px }
.others { display:flex; flex-wrap:wrap; gap:8px; justify-content:center }
.others button { padding:8px 12px; border-radius:8px; background:var(--slate-soft); font-size:12px }
.others button:hover { color:var(--teal); background:var(--teal-soft) }
form { gap:24px; margin-top:32px; font-size:14px }
form input { margin-top:8px; padding:12px }
form button { height:48px }
@media(max-width:820px){
  .login { grid-template-columns:1fr; grid-template-rows:auto 1fr }
  .stage { padding:24px; display:flex; justify-content:space-between; min-height:96px }
  .wordmark { position:static }
  .scene { width:120px; margin:-16px 0 }
  .scene h1,.scene p,.stage>small,.wordmark span { display:none }
  .entry { padding:32px 24px 80px }
  .entry-inner h2 { font-size:30px }
  .entry-inner > p { font-size:14px }
}
</style>
