import i18n from '../i18n/index.js'

export const getBaseUrl = () => import.meta.env.VITE_API_BASE_URL || 'https://canh-labs.com/api/v1/funny-app'

export const AUTH_REVOKED_EVENT = 'auth:revoked'

/** 503 from the load shedding (nginx limit_conn or the app's ConcurrencyLimitFilter): temporary, worth retrying. */
export const SERVER_BUSY = 'SERVER_BUSY'

export const isServerBusy = (err) => err?.code === SERVER_BUSY

/** React Query `retry`: a busy server is retried up to 3 times, any other error once (the previous default). */
export function queryRetry(failureCount, err) {
  return isServerBusy(err) ? failureCount < 3 : failureCount < 1
}

/** React Query `retryDelay`: Retry-After (at least 1 s), doubled per attempt, at most 4 s. */
export function queryRetryDelay(attempt, err) {
  const base = isServerBusy(err) ? Math.max(err.retryAfterMs || 0, 1000) : 1000
  return Math.min(base * 2 ** attempt, 4000)
}

export function createHeaders(extra = {}) {
  const headers = {
    'Content-Type': 'application/json',
    'Accept-Language': i18n.language || 'en',
    ...extra,
  }
  const jwt = localStorage.getItem('jwt')
  const guestToken = localStorage.getItem('guestToken')
  if (jwt) headers['Authorization'] = jwt
  if (guestToken) headers['X-Guest-Token'] = guestToken
  return headers
}

async function request(method, path, body, { keepalive = false } = {}) {
  const res = await fetch(`${getBaseUrl()}${path}`, {
    method,
    headers: createHeaders(),
    body: body ? JSON.stringify(body) : undefined,
    ...(keepalive ? { keepalive: true } : {}),
  })
  // 204 No Content (e.g. PATCH .../read) has an empty body
  if (res.status === 204) return null
  if (res.status === 503) {
    // nginx and the app both send a JSON body with code SERVER_BUSY; any other 503 body is treated the same
    const seconds = Number(res.headers?.get?.('Retry-After'))
    throw {
      message: i18n.t('common:serverBusy'),
      status: 503,
      code: SERVER_BUSY,
      retryAfterMs: Number.isFinite(seconds) && seconds > 0 ? seconds * 1000 : 1000,
    }
  }
  const data = await res.json()
  if (!res.ok) {
    const msg = data?.error?.message || `HTTP ${res.status}`
    if (res.status === 401 && msg === 'TOKEN_REVOKED') {
      localStorage.removeItem('jwt')
      localStorage.removeItem('user')
      window.dispatchEvent(new Event(AUTH_REVOKED_EVENT))
    }
    throw { message: msg, status: res.status, code: data?.error?.code }
  }
  return data
}

export const api = {
  get: (path) => request('GET', path),
  post: (path, body) => request('POST', path, body),
  put: (path, body, opts) => request('PUT', path, body, opts),
  patch: (path, body) => request('PATCH', path, body),
  delete: (path, body) => request('DELETE', path, body),
}
