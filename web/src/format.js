export const ROLE_LABELS = { EMPLOYEE: '报修员工', ENGINEER: '运维工程师', SUPERVISOR: '运维主管' }

export const STATUS_LABELS = {
  PENDING_ASSIGN: '待派单 / 抢单池',
  ASSIGNED: '已派单',
  IN_PROGRESS: '处理中',
  WAITING_USER: '待员工补充',
  RESOLVED: '待验收',
  CLOSED: '已关闭',
  CANCELLED: '已取消'
}

export const STATUS_COLORS = {
  PENDING_ASSIGN: 'amber',
  ASSIGNED: 'blue',
  IN_PROGRESS: 'teal',
  WAITING_USER: 'violet',
  RESOLVED: 'cyan',
  CLOSED: 'slate',
  CANCELLED: 'muted'
}

export const PRIORITY_LABELS = { P1: 'P1 紧急', P2: 'P2 高', P3: 'P3 中', P4: 'P4 低' }
export const PRIORITY_COLORS = { P1: 'red', P2: 'amber', P3: 'blue', P4: 'slate' }
export const CATEGORY_LABELS = {
  GENERAL: '综合',
  NETWORK: '网络',
  SOFTWARE: '软件',
  HARDWARE: '硬件',
  PRINT: '打印外设',
  ACCOUNT: '账号权限',
  SECURITY: '安全'
}
export const INTENT_LABELS = {
  TROUBLESHOOT: '排障专家',
  TICKET_OPS: '工单专员',
  HYBRID: '排障 → 报修交接',
  OUT_OF_SCOPE: '超出服务范围'
}
export const OUTCOME_LABELS = {
  SELF_RESOLVED: '自助解决',
  SILENT: '未反馈',
  UNVERIFIED: '历史未核实',
  TICKET_CREATED: '已转报修'
}
export const ASSET_STATUS_LABELS = {
  IN_USE: '使用中',
  REPAIRING: '维修中',
  IDLE: '闲置',
  SCRAPPED: '已报废'
}
export const SLA_LABELS = {
  NORMAL: '计时中',
  WARNING: '即将超时',
  BREACHED: '已违约',
  MET: '已达标'
}

function parseBackendDate(value) {
  const textValue = String(value)
  // Backend LocalDateTime values are stored and serialized in UTC without an offset.
  const naive = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/.test(textValue)
  return new Date(naive ? textValue + 'Z' : textValue)
}

export function dateTime(value) {
  if (!value) return '—'
  const date = parseBackendDate(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('zh-CN', { hour12: false, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

export function timeAgo(value) {
  if (!value) return '—'
  const date = parseBackendDate(value)
  const diff = Date.now() - date.getTime()
  if (diff < 60_000) return '刚刚'
  if (diff < 3_600_000) return `${Math.floor(diff / 60_000)} 分钟前`
  if (diff < 86_400_000) return `${Math.floor(diff / 3_600_000)} 小时前`
  return `${Math.floor(diff / 86_400_000)} 天前`
}

export function duration(seconds) {
  if (seconds === null || seconds === undefined) return '—'
  if (seconds < 0) return '已超时'
  if (seconds === 0) return '0 分钟'
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  if (h >= 24) return `${Math.floor(h / 24)} 天 ${h % 24} 小时`
  if (h > 0) return `${h} 小时 ${m} 分`
  return `${m} 分钟`
}

export function compact(seconds) {
  if (seconds === null || seconds === undefined) return '—'
  if (seconds <= 0) return '超时'
  if (seconds < 3600) return `${Math.ceil(seconds / 60)} 分钟`
  return `${(seconds / 3600).toFixed(1)} 小时`
}

export function percent(value, digits = 1) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '—'
  return `${Number(value).toFixed(digits)}%`
}

export function hhmmss(seconds) {
  const s = Math.max(0, Math.floor(seconds))
  return [Math.floor(s / 3600), Math.floor((s % 3600) / 60), s % 60]
    .map((n) => String(n).padStart(2, '0'))
    .join(':')
}

export function categoryLabel(value) {
  return CATEGORY_LABELS[value] || value || '综合'
}
