<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { api } from '../api'
import { ASSET_STATUS_LABELS, STATUS_COLORS, STATUS_LABELS, dateTime } from '../format'

const props = defineProps({ session: { type: Object, required: true } })
const flash = inject('flash', () => {})
const assets = ref([])
const departments = ref([])
const users = ref([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const keyword = ref('')
const statusFilter = ref('')
const showForm = ref(false)
const editingId = ref(null)
const form = ref(emptyForm())
const importInput = ref(null)
const importResult = ref(null)
const historyAsset = ref(null)
const history = ref([])
const historyLoading = ref(false)
const assetCategories = ['LAPTOP', 'DESKTOP', 'MONITOR', 'PRINTER', 'NETWORK', 'OTHER']
const assetStatuses = ['IN_USE', 'REPAIRING', 'IDLE', 'SCRAPPED']
const isSupervisor = computed(() => props.session.role === 'SUPERVISOR')
const filtered = computed(() => assets.value.filter((asset) => {
  const matchText = !keyword.value.trim() ||
    `${asset.assetNo} ${asset.brand} ${asset.model} ${asset.sn || ''} ${asset.ownerName || ''}`.toLowerCase().includes(keyword.value.trim().toLowerCase())
  const matchStatus = !statusFilter.value || asset.status === statusFilter.value
  return matchText && matchStatus
}))
const counts = computed(() => ({
  total: assets.value.length,
  inUse: assets.value.filter((item) => item.status === 'IN_USE').length,
  expired: assets.value.filter((item) => item.warrantyExpired).length,
  repairing: assets.value.filter((item) => item.status === 'REPAIRING').length
}))

function emptyForm() {
  return {
    assetNo: '', category: 'LAPTOP', brand: '', model: '', sn: '', ownerUserId: null,
    deptId: null, location: '', purchaseDate: '', warrantyExpireDate: '', status: 'IN_USE'
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    assets.value = await api('/assets')
  } catch (failure) {
    error.value = failure.message
  } finally {
    loading.value = false
  }
}

async function loadDirectory() {
  try { departments.value = await api('/departments') } catch { departments.value = [] }
  if (isSupervisor.value) {
    try { users.value = await api('/users?role=EMPLOYEE') } catch { users.value = [] }
  }
}

function openCreate() {
  editingId.value = null
  form.value = emptyForm()
  form.value.deptId = departments.value[0]?.id || null
  showForm.value = true
}

function openEdit(asset) {
  editingId.value = asset.id
  form.value = {
    assetNo: asset.assetNo,
    category: asset.category,
    brand: asset.brand || '',
    model: asset.model || '',
    sn: asset.sn || '',
    ownerUserId: asset.ownerUserId,
    deptId: asset.deptId,
    location: asset.location || '',
    purchaseDate: asset.purchaseDate || '',
    warrantyExpireDate: asset.warrantyExpireDate || '',
    status: asset.status
  }
  showForm.value = true
}

async function save() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const body = { ...form.value }
    body.purchaseDate = body.purchaseDate || null
    body.warrantyExpireDate = body.warrantyExpireDate || null
    body.ownerUserId = body.ownerUserId || null
    body.deptId = Number(body.deptId)
    if (editingId.value) {
      await api('/assets/' + editingId.value, { method: 'PUT', body })
      flash('设备信息已更新')
    } else {
      await api('/assets', { method: 'POST', body })
      flash('设备已登记')
    }
    showForm.value = false
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function removeAsset(asset) {
  if (!window.confirm(`确认删除设备 ${asset.assetNo}？存在未关闭工单时会被服务端拒绝。`)) return
  busy.value = true
  error.value = ''
  try {
    await api('/assets/' + asset.id, { method: 'DELETE' })
    flash('设备已删除')
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

async function openHistory(asset) {
  historyAsset.value = asset
  history.value = []
  historyLoading.value = true
  try {
    history.value = await api(`/assets/${asset.id}/tickets`)
  } catch (failure) {
    error.value = failure.message
  } finally {
    historyLoading.value = false
  }
}

async function onImport(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  busy.value = true
  error.value = ''
  importResult.value = null
  try {
    const formData = new FormData()
    formData.append('file', file)
    importResult.value = await api('/assets/import', { method: 'POST', form: formData })
    flash(`导入完成：新增 ${importResult.value.created}，更新 ${importResult.value.updated}`)
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}

function categoryIcon(category) {
  return { LAPTOP: '▣', DESKTOP: '▥', MONITOR: '▤', PRINTER: '▧', NETWORK: '◈' }[category] || '▦'
}

onMounted(async () => {
  await Promise.all([load(), loadDirectory()])
})
</script>

<template>
  <div class="assets-page fade-up">
    <div class="asset-summary">
      <div class="asset-stat"><strong>{{ counts.total }}</strong><span>{{ isSupervisor ? '设备总数' : '我的设备' }}</span></div>
      <div class="asset-stat"><strong>{{ counts.inUse }}</strong><span>使用中</span></div>
      <div class="asset-stat warn"><strong>{{ counts.expired }}</strong><span>维保已过期</span></div>
      <div class="asset-stat"><strong>{{ counts.repairing }}</strong><span>维修中</span></div>
    </div>

    <div class="card list-card">
      <div class="list-head">
        <div>
          <p class="eyebrow">IT ASSET REGISTRY</p>
          <h2>{{ isSupervisor ? '企业设备台账' : '我的设备' }}</h2>
          <p>{{ isSupervisor ? '登记、领用、维保与历史报修统计；超过维保期会在员工端提示。' : '员工只能看到本人名下设备；报修时可关联。' }}</p>
        </div>
        <div v-if="isSupervisor" class="row">
          <input ref="importInput" class="visually-hidden" type="file" accept=".csv,text/csv" @change="onImport">
          <button class="btn secondary small" type="button" :disabled="busy" @click="importInput?.click()">CSV 导入</button>
          <button class="btn small" type="button" @click="openCreate">＋ 登记设备</button>
        </div>
      </div>

      <div class="filter-row">
        <div class="search-box">
          <input v-model.trim="keyword" placeholder="搜索资产编号、型号、序列号或使用人">
        </div>
        <select v-model="statusFilter" aria-label="设备状态筛选">
          <option value="">全部状态</option>
          <option v-for="item in assetStatuses" :key="item" :value="item">{{ ASSET_STATUS_LABELS[item] }}</option>
        </select>
      </div>

      <p v-if="error" class="error-banner">{{ error }}</p>
      <div v-if="importResult" class="success-banner">
        导入完成：新增 {{ importResult.created }} 台，更新 {{ importResult.updated }} 台。
        <span v-if="importResult.errors?.length"> {{ importResult.errors.length }} 行失败。</span>
      </div>
      <div v-if="loading" class="loading-row"><span class="spinner dark"></span>加载设备台账…</div>
      <div v-else-if="!filtered.length" class="empty-state">
        <span>▤</span>
        <p>没有匹配的设备</p>
        <small>{{ isSupervisor ? '可以登记新设备或导入 CSV。' : '当前账号名下暂无登记设备。' }}</small>
      </div>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>设备</th>
              <th>使用人 / 部门</th>
              <th>位置</th>
              <th>维保</th>
              <th>状态</th>
              <th>报修次数</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="asset in filtered" :key="asset.id">
              <td>
                <div class="asset-cell">
                  <span class="asset-icon">{{ categoryIcon(asset.category) }}</span>
                  <div class="cell-main">
                    <strong>{{ asset.brand }} {{ asset.model }}</strong>
                    <small class="mono">{{ asset.assetNo }} · {{ asset.category }}</small>
                  </div>
                </div>
              </td>
              <td>
                <div class="cell-main">
                  <strong>{{ asset.ownerName || '未领用' }}</strong>
                  <small>{{ asset.deptName }}</small>
                </div>
              </td>
              <td>{{ asset.location || '—' }}</td>
              <td>
                <div class="cell-main">
                  <strong :class="{ expired: asset.warrantyExpired }">{{ asset.warrantyExpireDate || '—' }}</strong>
                  <small v-if="asset.warrantyExpired" class="expired">已过保</small>
                  <small v-else>维保有效</small>
                </div>
              </td>
              <td><span class="chip" :class="asset.status === 'IN_USE' ? 'teal' : asset.status === 'REPAIRING' ? 'amber' : asset.status === 'SCRAPPED' ? 'red' : 'slate'">{{ ASSET_STATUS_LABELS[asset.status] || asset.status }}</span></td>
              <td><button class="table-link" type="button" @click="openHistory(asset)">{{ asset.ticketCount }} 张</button></td>
              <td>
                <div class="row">
                  <button class="table-link" type="button" @click="openHistory(asset)">历史</button>
                  <template v-if="isSupervisor">
                    <button class="table-link" type="button" @click="openEdit(asset)">编辑</button>
                    <button class="text-danger" type="button" :disabled="busy" @click="removeAsset(asset)">删除</button>
                  </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <transition name="fade">
      <div v-if="showForm" class="modal-backdrop center" @click.self="showForm = false">
        <section class="modal-panel">
          <header class="modal-head">
            <div>
              <p class="eyebrow">{{ editingId ? 'EDIT ASSET' : 'NEW ASSET' }}</p>
              <h2>{{ editingId ? '编辑设备' : '登记新设备' }}</h2>
            </div>
            <button class="close-btn" type="button" @click="showForm = false">×</button>
          </header>
          <form class="modal-body" @submit.prevent="save">
            <div class="form-grid">
              <label class="field"><span>资产编号</span><input v-model.trim="form.assetNo" maxlength="40" required placeholder="IT-LP-2026-013"></label>
              <label class="field">
                <span>设备类别</span>
                <select v-model="form.category">
                  <option v-for="item in assetCategories" :key="item" :value="item">{{ item }}</option>
                </select>
              </label>
              <label class="field"><span>品牌</span><input v-model.trim="form.brand" maxlength="80" placeholder="Lenovo"></label>
              <label class="field"><span>型号</span><input v-model.trim="form.model" maxlength="120" placeholder="ThinkPad T14"></label>
              <label class="field"><span>序列号 SN</span><input v-model.trim="form.sn" maxlength="80"></label>
              <label class="field">
                <span>所属部门</span>
                <select v-model="form.deptId" required>
                  <option :value="null" disabled>请选择部门</option>
                  <option v-for="dept in departments" :key="dept.id" :value="dept.id">{{ dept.deptName }}</option>
                </select>
              </label>
              <label class="field">
                <span>领用人</span>
                <select v-model="form.ownerUserId">
                  <option :value="null">暂不分配</option>
                  <option v-for="user in users" :key="user.id" :value="user.id">{{ user.realName }}（{{ user.username }}）</option>
                </select>
              </label>
              <label class="field"><span>办公位置</span><input v-model.trim="form.location" maxlength="160" placeholder="上海 5F 东区"></label>
              <label class="field"><span>购入日期</span><input v-model="form.purchaseDate" type="date"></label>
              <label class="field"><span>维保到期日</span><input v-model="form.warrantyExpireDate" type="date"></label>
              <label class="field">
                <span>资产状态</span>
                <select v-model="form.status">
                  <option v-for="item in assetStatuses" :key="item" :value="item">{{ ASSET_STATUS_LABELS[item] }}</option>
                </select>
              </label>
            </div>
            <p class="muted small">CSV 表头：assetNo,category,brand,model,sn,ownerUserId,deptId,location,purchaseDate,warrantyExpireDate,status</p>
            <div class="form-actions">
              <button class="btn secondary" type="button" @click="showForm = false">取消</button>
              <button class="btn" :disabled="busy || !form.assetNo.trim() || !form.deptId">{{ busy ? '保存中…' : '保存设备' }}</button>
            </div>
          </form>
        </section>
      </div>
    </transition>

    <transition name="fade">
      <div v-if="historyAsset" class="modal-backdrop" @click.self="historyAsset = null">
        <section class="modal-panel history-drawer">
          <header class="modal-head">
            <div>
              <p class="eyebrow">ASSET HISTORY</p>
              <h2>{{ historyAsset.brand }} {{ historyAsset.model }}</h2>
              <p class="mono">{{ historyAsset.assetNo }} · {{ historyAsset.sn || '无序列号' }}</p>
            </div>
            <button class="close-btn" type="button" @click="historyAsset = null">×</button>
          </header>
          <div class="modal-body">
            <div class="asset-summary-panel">
              <div><span>使用人</span><strong>{{ historyAsset.ownerName || '未领用' }}</strong></div>
              <div><span>部门</span><strong>{{ historyAsset.deptName }}</strong></div>
              <div><span>位置</span><strong>{{ historyAsset.location || '—' }}</strong></div>
              <div><span>状态</span><strong>{{ ASSET_STATUS_LABELS[historyAsset.status] }}</strong></div>
              <div><span>维保到期</span><strong :class="{ expired: historyAsset.warrantyExpired }">{{ historyAsset.warrantyExpireDate || '—' }}</strong></div>
              <div><span>历史报修</span><strong>{{ historyAsset.ticketCount }} 次</strong></div>
            </div>
            <div v-if="historyLoading" class="loading-row"><span class="spinner dark"></span>加载报修历史…</div>
            <div v-else-if="!history.length" class="empty-state compact"><span>◫</span><p>该设备暂无报修记录</p></div>
            <div v-else class="history-list">
              <div v-for="item in history" :key="item.ticketNo" class="history-item">
                <div class="history-top">
                  <span class="mono">{{ item.ticketNo }}</span>
                  <span class="chip" :class="STATUS_COLORS[item.status] || 'slate'">{{ STATUS_LABELS[item.status] || item.status }}</span>
                  <span class="chip slate">{{ item.priority }}</span>
                  <span class="spacer"></span>
                  <small>{{ dateTime(item.createdAt) }}</small>
                </div>
                <strong>{{ item.title }}</strong>
                <p v-if="item.resolutionRootCause">根因：{{ item.resolutionRootCause }}</p>
                <small class="muted">处理人：{{ item.assigneeName || '未分配' }}</small>
              </div>
            </div>
          </div>
        </section>
      </div>
    </transition>
  </div>
</template>

<style scoped>
.asset-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 11px; margin-bottom: 15px; }
.asset-stat { background: #fff; border: 1px solid var(--line); border-radius: 13px; padding: 13px 15px; display: grid; gap: 2px; }
.asset-stat strong { font-size: 23px; letter-spacing: -.03em; line-height: 1.1; color: #1d4b46; }
.asset-stat span { font-size: 10px; color: var(--muted); }
.asset-stat.warn strong { color: #b0302a; }
.list-card { padding: 20px; }
.list-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 14px; margin-bottom: 15px; }
.list-head h2 { margin: 0 0 4px; font-size: 20px; }
.list-head p:last-child { margin: 0; color: var(--muted); font-size: 11px; }
.asset-cell { display: flex; align-items: center; gap: 9px; }
.asset-icon { width: 31px; height: 31px; display: grid; place-items: center; border-radius: 9px; background: #e8f4f1; color: #2b8a7c; font-size: 14px; }
.expired { color: #b33831 !important; }
.text-danger { border: 0; background: transparent; padding: 0; color: #b23b34; font-size: 11px; font-weight: 700; cursor: pointer; font: inherit; }
.text-danger:hover { text-decoration: underline; }
.visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
.history-drawer { width: min(700px, 100vw); }
.asset-summary-panel { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.asset-summary-panel div { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 9px 11px; display: grid; gap: 2px; }
.asset-summary-panel span { font-size: 9px; color: var(--muted); }
.asset-summary-panel strong { font-size: 11px; color: #284945; }
.history-list { display: grid; gap: 8px; }
.history-item { background: #fff; border: 1px solid var(--line); border-radius: 11px; padding: 11px 13px; display: grid; gap: 5px; }
.history-top { display: flex; align-items: center; gap: 6px; }
.history-top .mono { font-size: 9px; color: #78928d; }
.history-top .chip { font-size: 8px; padding: 2px 6px; }
.history-top small { font-size: 9px; color: var(--muted); }
.history-item strong { font-size: 12px; }
.history-item p { margin: 0; font-size: 10px; color: #5d7974; line-height: 1.55; }
.history-item > small { font-size: 9px; }
@media (max-width: 900px) {
  .asset-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .list-head { flex-direction: column; }
  .asset-summary-panel { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .asset-summary { grid-template-columns: 1fr 1fr; gap: 8px; }
}
</style>
