<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { api } from '../api'
import { dateTime } from '../format'

const flash = inject('flash', () => {})
const tab = ref('audit')
const logs = ref([])
const loading = ref(false)
const error = ref('')
const filters = ref({ channel: '', agentType: '', tool: '' })
const tokens = ref([])
const users = ref([])
const config = ref(null)
const issueForm = ref({ userId: null, label: '演示 MCP 客户端', expiresInDays: 30 })
const issued = ref(null)
const busy = ref(false)
const channels = ['WEB', 'MCP']
const agents = ['ROUTER', 'TROUBLESHOOT', 'TICKET_OPS', 'MCP_TOOL', 'MCP_RESOURCE']

const successCount = computed(() => logs.value.filter((item) => item.success).length)
const averageLatency = computed(() => logs.value.length
  ? Math.round(logs.value.reduce((sum, item) => sum + item.latencyMs, 0) / logs.value.length)
  : 0)
const mcpCalls = computed(() => logs.value.filter((item) => item.channel === 'MCP').length)

async function loadLogs() {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams()
    if (filters.value.channel) params.set('channel', filters.value.channel)
    if (filters.value.agentType) params.set('agentType', filters.value.agentType)
    if (filters.value.tool.trim()) params.set('tool', filters.value.tool.trim())
    params.set('limit', '150')
    logs.value = await api('/audit/logs?' + params.toString())
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

async function loadTokens() {
  try {
    const [tokenRows, configData, userRows] = await Promise.all([
      api('/mcp-tokens'),
      api('/mcp-tokens/config'),
      api('/users?role=EMPLOYEE')
    ])
    tokens.value = tokenRows
    config.value = configData
    users.value = userRows
    if (!issueForm.value.userId && userRows.length) issueForm.value.userId = userRows[0].id
  } catch (failure) {
    error.value = failure.message
  }
}

async function issueToken() {
  if (busy.value || !issueForm.value.userId) return
  busy.value = true
  error.value = ''
  try {
    issued.value = await api('/mcp-tokens', { method: 'POST', body: issueForm.value })
    await loadTokens()
    flash('MCP 令牌已签发，请立即复制保存')
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function revoke(token) {
  if (!window.confirm(`确认吊销令牌「${token.label}」？吊销后外部客户端将立即失效。`)) return
  busy.value = true
  try {
    await api('/mcp-tokens/' + token.id, { method: 'DELETE' })
    await loadTokens()
    flash('令牌已吊销')
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function copy(value, label) {
  try {
    await navigator.clipboard.writeText(value)
    flash(label + '已复制')
  } catch {
    flash('复制失败，请手动选择文本')
  }
}

function configText() {
  return JSON.stringify(config.value, null, 2)
}

onMounted(async () => {
  await Promise.all([loadLogs(), loadTokens()])
})
</script>

<template>
  <div class="audit-page fade-up">
    <div class="audit-head">
      <div>
        <p class="eyebrow">AI OBSERVABILITY & MCP</p>
        <h2>AI 可观测性与 MCP 接入</h2>
        <p>路由、知识检索、工单工具、HITL 动作与 MCP 外部调用统一落库审计，可按渠道与 Agent 过滤。</p>
      </div>
      <button class="btn secondary small" type="button" :disabled="loading" @click="loadLogs">刷新审计</button>
    </div>

    <div class="audit-stats">
      <div class="a-stat"><strong>{{ logs.length }}</strong><span>当前筛选调用</span></div>
      <div class="a-stat"><strong>{{ successCount }}</strong><span>成功调用</span></div>
      <div class="a-stat"><strong>{{ averageLatency }} ms</strong><span>平均耗时</span></div>
      <div class="a-stat"><strong>{{ mcpCalls }}</strong><span>MCP 渠道调用</span></div>
    </div>

    <div class="tabs">
      <button type="button" :class="{ active: tab === 'audit' }" @click="tab = 'audit'">调用审计</button>
      <button type="button" :class="{ active: tab === 'mcp' }" @click="tab = 'mcp'">MCP 接入与令牌</button>
    </div>

    <p v-if="error" class="error-banner">{{ error }}</p>

    <template v-if="tab === 'audit'">
      <div class="card list-card">
        <div class="filter-row">
          <select v-model="filters.channel" aria-label="渠道筛选" @change="loadLogs">
            <option value="">全部渠道</option>
            <option v-for="item in channels" :key="item" :value="item">{{ item }}</option>
          </select>
          <select v-model="filters.agentType" aria-label="Agent 筛选" @change="loadLogs">
            <option value="">全部 Agent</option>
            <option v-for="item in agents" :key="item" :value="item">{{ item }}</option>
          </select>
          <div class="search-box">
            <input v-model.trim="filters.tool" placeholder="工具名，例如 prepare_ticket_submission" @keyup.enter="loadLogs">
          </div>
          <button class="btn secondary small" type="button" :disabled="loading" @click="loadLogs">筛选</button>
        </div>

        <div v-if="loading" class="loading-row"><span class="spinner dark"></span>读取审计日志…</div>
        <div v-else-if="!logs.length" class="empty-state">
          <span>◎</span>
          <p>暂无工具调用记录</p>
          <small>在 IT侠助手发起一次排障或访问 MCP 工具后，这里会出现审计流水。</small>
        </div>
        <div v-else class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>时间</th>
                <th>渠道</th>
                <th>Agent</th>
                <th>工具 / 动作</th>
                <th>账号</th>
                <th>结果</th>
                <th>耗时</th>
                <th>摘要</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="log in logs" :key="log.id">
                <td class="muted nowrap">{{ dateTime(log.createdAt) }}</td>
                <td><span class="chip" :class="log.channel === 'MCP' ? 'violet' : 'teal'">{{ log.channel }}</span></td>
                <td><span class="chip slate">{{ log.agentType }}</span></td>
                <td><span class="mono">{{ log.toolName }}</span></td>
                <td>{{ log.realName || log.username }}</td>
                <td><span class="chip" :class="log.success ? 'teal' : 'red'">{{ log.success ? '成功' : '失败' }}</span></td>
                <td>{{ log.latencyMs }} ms</td>
                <td class="summary-cell" :title="log.resultSummary">{{ log.resultSummary || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </template>

    <template v-if="tab === 'mcp'">
      <div class="mcp-grid">
        <section class="card mcp-config-card">
          <div class="card-head">
            <div>
              <p class="eyebrow">STREAMABLE HTTP</p>
              <h3>MCP Server 连接配置</h3>
              <p>端点 <code>/mcp</code> 支持工具与资源，请求头必须携带 Bearer 令牌。</p>
            </div>
            <button class="btn secondary small" type="button" @click="copy(configText(), '连接配置')">复制 JSON</button>
          </div>
          <pre class="config-block">{{ configText() }}</pre>
          <div class="mcp-feature-list">
            <span>7 个工具</span>
            <span>wiki://index</span>
            <span>wiki://article/{code}</span>
            <span>写工具需 confirmed + idempotencyKey</span>
          </div>
        </section>

        <section class="card token-form-card">
          <div class="card-head">
            <div>
              <p class="eyebrow">ISSUE TOKEN</p>
              <h3>签发测试员工令牌</h3>
              <p>令牌只在签发后展示一次，数据库仅保存 SHA-256 哈希。</p>
            </div>
          </div>
          <form class="stack" @submit.prevent="issueToken">
            <label class="field">
              <span>绑定员工账号</span>
              <select v-model="issueForm.userId" required>
                <option :value="null" disabled>选择员工</option>
                <option v-for="user in users" :key="user.id" :value="user.id">{{ user.realName }} · {{ user.username }}</option>
              </select>
            </label>
            <label class="field">
              <span>用途名称</span>
              <input v-model.trim="issueForm.label" maxlength="100" required>
            </label>
            <label class="field">
              <span>有效期（天）</span>
              <input v-model.number="issueForm.expiresInDays" type="number" min="1" max="365" required>
            </label>
            <button class="btn block" :disabled="busy">{{ busy ? '签发中…' : '签发 MCP 令牌' }}</button>
          </form>

          <div v-if="issued" class="issued-token">
            <span class="chip amber">仅展示一次</span>
            <strong>{{ issued.label }} · {{ issued.username }}</strong>
            <code>{{ issued.token }}</code>
            <button class="btn small" type="button" @click="copy(issued.token, 'MCP 令牌')">复制令牌</button>
          </div>
        </section>
      </div>

      <section class="card list-card token-list-card">
        <div class="card-head">
          <div>
            <p class="eyebrow">TOKEN REGISTRY</p>
            <h3>已签发令牌</h3>
            <p>最近使用时间可帮助识别不再使用的客户端；吊销立即生效。</p>
          </div>
        </div>
        <div v-if="!tokens.length" class="empty-state compact"><span>◎</span><p>尚未签发 MCP 令牌</p></div>
        <div v-else class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>名称</th>
                <th>绑定账号</th>
                <th>状态</th>
                <th>过期时间</th>
                <th>最近使用</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="token in tokens" :key="token.id">
                <td><strong>{{ token.label }}</strong></td>
                <td>{{ token.realName }} · {{ token.username }}</td>
                <td><span class="chip" :class="token.enabled ? 'teal' : 'muted'">{{ token.enabled ? '启用' : '已吊销' }}</span></td>
                <td class="muted nowrap">{{ dateTime(token.expiresAt) }}</td>
                <td class="muted nowrap">{{ token.lastUsedAt ? dateTime(token.lastUsedAt) : '尚未使用' }}</td>
                <td>
                  <button v-if="token.enabled" class="text-danger" type="button" :disabled="busy" @click="revoke(token)">吊销</button>
                  <span v-else class="muted small">—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.audit-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 16px; }
.audit-head h2 { margin: 0 0 5px; font-size: 24px; }
.audit-head p:last-child { margin: 0; color: var(--muted); font-size: 12px; }
.audit-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin-bottom: 15px; }
.a-stat { background: #fff; border: 1px solid var(--line); border-radius: 13px; padding: 13px 15px; display: grid; gap: 2px; }
.a-stat strong { font-size: 22px; letter-spacing: -.03em; color: #1d4a45; }
.a-stat span { font-size: 10px; color: var(--muted); }
.list-card { padding: 17px; }
.summary-cell { max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #6c8580; font-size: 10px; }
.mcp-grid { display: grid; grid-template-columns: 1.05fr .95fr; gap: 14px; margin-bottom: 14px; }
.mcp-config-card, .token-form-card { padding: 17px; }
.mcp-config-card .card-head, .token-form-card .card-head { margin-bottom: 12px; }
.mcp-config-card code { background: #edf5f3; border-radius: 4px; padding: 1px 5px; font-size: 11px; }
.config-block { margin: 0 0 11px; padding: 13px; border-radius: 11px; background: #0d2b30; color: #cfece5; font-size: 10px; line-height: 1.65; overflow-x: auto; white-space: pre-wrap; word-break: break-all; font-family: "SFMono-Regular", Consolas, monospace; }
.mcp-feature-list { display: flex; flex-wrap: wrap; gap: 5px; }
.mcp-feature-list span { font-size: 9px; color: #56766f; background: #eef6f4; border-radius: 999px; padding: 4px 8px; }
.issued-token { display: grid; gap: 6px; margin-top: 14px; padding: 12px; border: 1px solid #efdcb8; border-radius: 11px; background: #fffbf3; }
.issued-token strong { font-size: 11px; }
.issued-token code { display: block; padding: 9px; background: #0d2d31; color: #cef0e8; border-radius: 8px; font-size: 10px; word-break: break-all; }
.issued-token .btn { width: fit-content; }
.token-list-card { padding: 17px; }
.token-list-card .card-head { margin-bottom: 8px; }
.text-danger { border: 0; background: transparent; padding: 0; color: #b23b34; font-size: 11px; font-weight: 700; cursor: pointer; font-family: inherit; }
.text-danger:hover { text-decoration: underline; }
@media (max-width: 1000px) {
  .mcp-grid { grid-template-columns: 1fr; }
  .audit-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .audit-head { flex-direction: column; }
}
</style>
