<script setup>
import { onMounted, ref } from 'vue'
import { api } from '../api'
import { ROLE_LABELS } from '../format'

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
  }
})
</script>

<template>
  <div class="login-shell">
    <section class="login-hero">
      <div class="hero-brand">
        <span class="brand-mark">IT</span>
        <span>IT侠 · 企业服务台</span>
      </div>
      <div class="hero-copy">
        <p class="eyebrow">ENTERPRISE ITSM · MULTI-AGENT</p>
        <h1>让每一次报修，<br>都有迹可循。</h1>
        <p class="hero-sub">
          从本地截图 OCR、Wiki 混合检索到工单派单、SLA 计时与 KCS 知识沉淀，
          覆盖企业 IT 运维的完整闭环。
        </p>
        <div class="hero-metrics">
          <div><strong>3</strong><span>智能体协同</span></div>
          <div><strong>6</strong><span>核心运维工具</span></div>
          <div><strong>24×7</strong><span>SLA 精准计时</span></div>
        </div>
      </div>
      <div class="hero-orbit" aria-hidden="true">
        <div class="orbit orbit-a"><span>排障专家</span></div>
        <div class="orbit orbit-b"><span>工单专员</span></div>
        <div class="orbit orbit-c"><span>知识编译</span></div>
        <div class="orbit-core">IT侠</div>
      </div>
      <p class="hero-foot">本地优先 · 数据内网闭环 · Spring AI 2.0 + MCP 2.0</p>
    </section>

    <section class="login-panel">
      <div class="panel-inner">
        <div class="panel-head">
          <p class="eyebrow">WELCOME BACK</p>
          <h2>登录运维服务台</h2>
          <p>使用企业账号登录，或选择演示账号快速进入对应角色工作台。</p>
        </div>

        <form class="login-form" @submit.prevent="manualLogin">
          <label>
            账号
            <input v-model.trim="username" autocomplete="username" placeholder="例如 employee" maxlength="64" required>
          </label>
          <label>
            密码
            <input v-model="password" type="password" autocomplete="current-password" placeholder="演示环境由 ITXIA_DEMO_PASSWORD 设置" required>
          </label>
          <p v-if="error" class="form-error" role="alert">{{ error }}</p>
          <button class="primary wide" :disabled="busy">{{ busy ? '正在登录…' : '登录' }}</button>
        </form>

        <template v-if="demoAccounts.length">
          <div class="divider"><span>答辩演示 · 一键切换角色</span></div>
          <div class="demo-grid">
            <button
              v-for="account in demoAccounts"
              :key="account.username"
              class="demo-account"
              type="button"
              :disabled="busy"
              @click="demoLogin(account)"
            >
              <span class="avatar" :class="account.role.toLowerCase()">{{ account.realName.slice(0, 1) }}</span>
              <span class="demo-meta">
                <strong>{{ account.realName }}</strong>
                <small>{{ ROLE_LABELS[account.role] }} · {{ account.username }}</small>
              </span>
              <span class="demo-arrow">→</span>
            </button>
          </div>
          <p class="demo-note">演示登录仅在 <code>demo</code> profile 下启用，正式部署请关闭该配置。</p>
        </template>
      </div>
    </section>
  </div>
</template>

<style scoped>
.login-shell { min-height: 100vh; display: grid; grid-template-columns: minmax(0, 1.15fr) minmax(420px, .85fr); background: #eef4f3; }
.login-hero { position: relative; overflow: hidden; padding: clamp(28px, 5vw, 64px); color: #e8f7f2; background: radial-gradient(circle at 85% 20%, rgba(50, 190, 160, .35), transparent 34%), linear-gradient(145deg, #072329 0%, #0c3b3b 56%, #0b4d45 100%); display: flex; flex-direction: column; }
.login-hero::after { content: ""; position: absolute; inset: 0; background-image: linear-gradient(rgba(255,255,255,.035) 1px, transparent 1px), linear-gradient(90deg, rgba(255,255,255,.035) 1px, transparent 1px); background-size: 44px 44px; pointer-events: none; }
.hero-brand { display: flex; align-items: center; gap: 12px; font-weight: 800; letter-spacing: .04em; position: relative; z-index: 1; }
.brand-mark { width: 38px; height: 38px; border-radius: 11px; background: linear-gradient(135deg, #4ee0b8, #1c8f80); color: #062520; display: grid; place-items: center; font-weight: 900; font-size: 15px; }
.hero-copy { margin: auto 0; max-width: 620px; position: relative; z-index: 1; }
.eyebrow { margin: 0 0 14px; font-size: 11px; font-weight: 800; letter-spacing: .16em; color: #63d8bd; }
.hero-copy h1 { margin: 0 0 22px; font-size: clamp(42px, 5vw, 70px); line-height: 1.08; letter-spacing: -.04em; color: #fff; }
.hero-sub { max-width: 520px; margin: 0 0 38px; color: #bcded7; font-size: 16px; line-height: 1.85; }
.hero-metrics { display: flex; gap: 36px; border-top: 1px solid rgba(255,255,255,.13); padding-top: 26px; width: fit-content; }
.hero-metrics div { display: grid; gap: 4px; }
.hero-metrics strong { font-size: 28px; color: #77e7c8; letter-spacing: -.03em; }
.hero-metrics span { font-size: 12px; color: #a5c9c2; }
.hero-orbit { position: absolute; width: 340px; height: 340px; right: -70px; top: 50%; transform: translateY(-50%); opacity: .9; }
.orbit { position: absolute; inset: 0; border: 1px dashed rgba(126, 232, 207, .28); border-radius: 50%; animation: spin 30s linear infinite; }
.orbit span { position: absolute; left: 50%; top: -13px; transform: translateX(-50%); padding: 5px 12px; border-radius: 999px; background: rgba(7, 39, 43, .9); border: 1px solid rgba(108, 224, 198, .4); font-size: 11px; color: #a9ece0; white-space: nowrap; }
.orbit-b { inset: 46px; animation-duration: 22s; animation-direction: reverse; }
.orbit-c { inset: 92px; animation-duration: 16s; }
.orbit-core { position: absolute; inset: 140px; display: grid; place-items: center; border-radius: 50%; background: radial-gradient(circle at 35% 25%, #63e2c1, #157267); color: #04251f; font-weight: 900; font-size: 20px; box-shadow: 0 0 60px rgba(75, 220, 185, .32); }
.hero-foot { position: relative; z-index: 1; margin: 0; color: #729f96; font-size: 12px; letter-spacing: .04em; }
.login-panel { background: #f7faf9; display: grid; place-items: center; padding: 32px; }
.panel-inner { width: min(440px, 100%); }
.panel-head h2 { margin: 0 0 8px; font-size: 30px; letter-spacing: -.03em; color: #112e2d; }
.panel-head p:last-child { margin: 0 0 28px; color: #617976; font-size: 14px; line-height: 1.7; }
.login-form { display: grid; gap: 16px; }
.login-form label { display: grid; gap: 7px; color: #284747; font-size: 13px; font-weight: 700; }
.login-form input { border: 1px solid #c9dbd7; background: #fff; border-radius: 10px; padding: 12px 13px; color: #173331; outline: none; transition: .2s; }
.login-form input:focus { border-color: #249783; box-shadow: 0 0 0 3px rgba(36, 151, 131, .12); }
.primary { background: linear-gradient(135deg, #147a6d, #0e5f58); color: #fff; border: 0; border-radius: 10px; padding: 11px 18px; font-weight: 800; cursor: pointer; font: inherit; }
.primary.wide { width: 100%; padding: 13px 18px; }
.primary:disabled { opacity: .6; cursor: default; }
.form-error { margin: 0; padding: 10px 12px; border-radius: 9px; background: #fff0ee; color: #a12a21; font-size: 13px; }
.divider { display: flex; align-items: center; gap: 12px; margin: 26px 0 16px; color: #849b96; font-size: 12px; }
.divider::before, .divider::after { content: ""; height: 1px; background: #d8e5e1; flex: 1; }
.demo-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.demo-account { display: flex; align-items: center; gap: 10px; padding: 10px; background: #fff; border: 1px solid #d5e4df; border-radius: 12px; cursor: pointer; text-align: left; transition: .18s; font: inherit; color: inherit; }
.demo-account:hover:not(:disabled) { border-color: #35a18e; transform: translateY(-1px); box-shadow: 0 8px 22px rgba(19, 83, 75, .1); }
.demo-account:disabled { opacity: .6; }
.avatar { flex: 0 0 34px; width: 34px; height: 34px; border-radius: 10px; display: grid; place-items: center; font-weight: 900; background: #d9ebe6; color: #0c665a; }
.avatar.engineer { background: #e0e9ff; color: #2f55ae; }
.avatar.supervisor { background: #f3e3c9; color: #87520a; }
.demo-meta { display: grid; gap: 2px; min-width: 0; flex: 1; }
.demo-meta strong { font-size: 13px; }
.demo-meta small { font-size: 11px; color: #748985; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.demo-arrow { color: #7f9b95; }
.demo-note { margin: 16px 0 0; color: #869a96; font-size: 11px; line-height: 1.6; }
.demo-note code { background: #e7f0ed; padding: 1px 5px; border-radius: 4px; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 980px) {
  .login-shell { grid-template-columns: 1fr; }
  .login-hero { min-height: 320px; padding: 34px 28px; }
  .hero-orbit { display: none; }
  .hero-copy { margin-top: 48px; }
  .hero-copy h1 { font-size: 38px; }
  .hero-sub { margin-bottom: 22px; }
  .hero-metrics { padding-top: 18px; }
  .login-panel { padding: 38px 22px; }
}
@media (max-width: 560px) {
  .demo-grid { grid-template-columns: 1fr; }
  .hero-metrics { gap: 20px; }
  .hero-metrics strong { font-size: 22px; }
}
</style>
