let token = null
let onUnauthorized = null

export function setToken(value) {
  token = value || null
}

export function setUnauthorizedHandler(handler) {
  onUnauthorized = handler
}

export async function api(path, { method = 'GET', body, form } = {}) {
  const headers = { Accept: 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined && !form) headers['Content-Type'] = 'application/json'
  const response = await fetch('/api' + path, {
    method,
    headers,
    body: form || body === undefined ? form : JSON.stringify(body)
  })
  let payload = null
  const text = await response.text()
  try {
    payload = text ? JSON.parse(text) : null
  } catch {
    payload = null
  }
  if (response.status === 401 && token) {
    if (onUnauthorized) onUnauthorized()
  }
  if (!response.ok) {
    const error = new Error(payload?.message || payload?.error || `请求失败（${response.status}）`)
    error.status = response.status
    error.code = payload?.code
    throw error
  }
  return payload?.data
}

export async function uploadScreenshot(file) {
  const form = new FormData()
  form.append('file', file)
  return api('/attachments/upload', { method: 'POST', form })
}

export function text(value, fallback = '—') {
  return value === null || value === undefined || value === '' ? fallback : String(value)
}
