import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

// Mock fetch globally
const mockFetch = vi.fn()
global.fetch = mockFetch

// Reset localStorage before each test
beforeEach(() => {
  localStorage.clear()
  mockFetch.mockReset()
})

describe('API client', () => {
  it('injects Authorization header when JWT present', async () => {
    localStorage.setItem('jwt', 'test-jwt-token')
    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: async () => ({ data: {} }),
    })

    const { api } = await import('../client.js')
    await api.get('/test')

    const [, options] = mockFetch.mock.calls[0]
    expect(options.headers['Authorization']).toBe('test-jwt-token')
  })

  it('sends Accept-Language matching the current i18n language', async () => {
    const i18n = (await import('../../i18n/index.js')).default
    const { api } = await import('../client.js')
    mockFetch.mockResolvedValue({ ok: true, json: async () => ({ data: {} }) })

    await api.get('/test')
    expect(mockFetch.mock.calls[0][1].headers['Accept-Language']).toBe('vi')

    await i18n.changeLanguage('en')
    await api.get('/test')
    expect(mockFetch.mock.calls[1][1].headers['Accept-Language']).toBe('en')
  })

  it('injects X-Guest-Token header when guestToken present', async () => {
    localStorage.setItem('guestToken', 'guest-abc')
    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: async () => ({ data: {} }),
    })

    const { api } = await import('../client.js')
    await api.get('/test')

    const [, options] = mockFetch.mock.calls[0]
    expect(options.headers['X-Guest-Token']).toBe('guest-abc')
  })

  it('throws with message and status on non-OK response', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: false,
      status: 401,
      json: async () => ({ error: { message: 'Unauthorized' } }),
    })

    const { api } = await import('../client.js')
    await expect(api.get('/test')).rejects.toMatchObject({ message: 'Unauthorized', status: 401 })
  })
})

describe('API client error shape', () => {
  it('exposes the stable error code next to the localized message', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: false, status: 401,
      json: async () => ({ error: { message: 'Email hoặc mật khẩu không đúng', status: 401, code: 'INVALID_CREDENTIALS' } }),
    })
    const { api } = await import('../client.js')
    await expect(api.post('/auth/login', {})).rejects.toEqual({
      message: 'Email hoặc mật khẩu không đúng', status: 401, code: 'INVALID_CREDENTIALS',
    })
  })

  it('leaves code undefined when the server sends none', async () => {
    mockFetch.mockResolvedValueOnce({ ok: false, status: 500, json: async () => ({ error: { message: 'boom' } }) })
    const { api } = await import('../client.js')
    await expect(api.get('/x')).rejects.toMatchObject({ message: 'boom', status: 500, code: undefined })
  })
})

describe('API client TOKEN_REVOKED handling', () => {
  it('clears the session and dispatches auth:revoked on 401 TOKEN_REVOKED', async () => {
    localStorage.setItem('jwt', 'old')
    localStorage.setItem('user', '{"email":"a@b.com"}')
    mockFetch.mockResolvedValueOnce({
      ok: false, status: 401,
      json: async () => ({ status: 'FAILED', error: { status: 401, message: 'TOKEN_REVOKED' } }),
    })
    const handler = vi.fn()
    window.addEventListener('auth:revoked', handler)

    const { api } = await import('../client.js')
    await expect(api.get('/user/me')).rejects.toMatchObject({ message: 'TOKEN_REVOKED', status: 401 })

    window.removeEventListener('auth:revoked', handler)
    expect(handler).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem('jwt')).toBeNull()
    expect(localStorage.getItem('user')).toBeNull()
  })

  it('leaves the session alone for other 401s', async () => {
    localStorage.setItem('jwt', 'keep')
    mockFetch.mockResolvedValueOnce({
      ok: false, status: 401,
      json: async () => ({ error: { message: 'INVALID_CREDENTIALS' } }),
    })
    const handler = vi.fn()
    window.addEventListener('auth:revoked', handler)

    const { api } = await import('../client.js')
    await expect(api.post('/user/login', {})).rejects.toMatchObject({ status: 401 })

    window.removeEventListener('auth:revoked', handler)
    expect(handler).not.toHaveBeenCalled()
    expect(localStorage.getItem('jwt')).toBe('keep')
  })
})

describe('API client 204 handling', () => {
  it('returns null for 204 No Content without parsing the body', async () => {
    const json = vi.fn().mockRejectedValue(new SyntaxError('Unexpected end of JSON input'))
    mockFetch.mockResolvedValueOnce({ ok: true, status: 204, json })

    const { api } = await import('../client.js')
    await expect(api.patch('/notifications/read-all')).resolves.toBeNull()
    expect(json).not.toHaveBeenCalled()
  })
})

describe('API client: server busy (503 load shedding)', () => {
  const busy = (body, retryAfter = '1') => ({
    ok: false,
    status: 503,
    headers: { get: (h) => (h === 'Retry-After' ? retryAfter : null) },
    json: body,
  })

  it('maps the app/nginx JSON 503 to code SERVER_BUSY with a translated message', async () => {
    const { api, SERVER_BUSY } = await import('../client.js')
    mockFetch.mockResolvedValueOnce(busy(async () => ({ status: 'FAILED', error: { code: 'SERVER_BUSY', message: 'Server busy, please retry' } }), '2'))

    await expect(api.get('/video-stream/list')).rejects.toMatchObject({
      status: 503, code: SERVER_BUSY, retryAfterMs: 2000,
    })
  })

  it('treats a 503 without a JSON body the same and never throws a parse error', async () => {
    const { api } = await import('../client.js')
    mockFetch.mockResolvedValueOnce(busy(async () => { throw new SyntaxError('Unexpected token <') }, null))

    const err = await api.post('/payments/orders', {}).catch((e) => e)
    expect(err.code).toBe('SERVER_BUSY')
    expect(err.retryAfterMs).toBe(1000)
    expect(err.message).not.toMatch(/Unexpected token/)
    expect(err.message).toBeTruthy()
  })

  it('retries a busy server up to 3 times and other errors once', async () => {
    const { queryRetry } = await import('../client.js')
    const busyErr = { code: 'SERVER_BUSY' }
    expect([0, 1, 2, 3].map((n) => queryRetry(n, busyErr))).toEqual([true, true, true, false])
    expect([0, 1].map((n) => queryRetry(n, { status: 500 }))).toEqual([true, false])
  })

  it('waits Retry-After doubled per attempt, capped at 4 s', async () => {
    const { queryRetryDelay } = await import('../client.js')
    const busyErr = { code: 'SERVER_BUSY', retryAfterMs: 1000 }
    expect([0, 1, 2, 3].map((a) => queryRetryDelay(a, busyErr))).toEqual([1000, 2000, 4000, 4000])
    expect(queryRetryDelay(0, { status: 500 })).toBe(1000)
  })
})
