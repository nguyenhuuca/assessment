import { describe, it, expect, vi, beforeEach } from 'vitest'
import { aiChatApi } from '../aiChat.js'
import { getBaseUrl } from '../client.js'

const mockFetch = vi.fn()
global.fetch = mockFetch

beforeEach(() => {
  mockFetch.mockReset()
  localStorage.clear()
})

describe('aiChatApi', () => {
  it('send POSTs message and history with the auth headers', async () => {
    localStorage.setItem('jwt', 'Bearer abc')
    mockFetch.mockResolvedValueOnce({ ok: true, status: 200, body: null })
    const signal = new AbortController().signal
    await aiChatApi.send({ message: 'hi', history: [{ role: 'user', content: 'x' }] }, { signal })
    const [url, opts] = mockFetch.mock.calls[0]
    expect(url).toBe(`${getBaseUrl()}/ai-chat/messages`)
    expect(opts.method).toBe('POST')
    expect(JSON.parse(opts.body)).toEqual({ message: 'hi', history: [{ role: 'user', content: 'x' }] })
    expect(opts.headers.Authorization).toBe('Bearer abc')
    expect(opts.headers['Content-Type']).toBe('application/json')
    expect(opts.headers.Accept).toBe('text/event-stream, application/json')
    expect(opts.signal).toBe(signal)
  })

  it('send surfaces the error code of a JSON error body', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: false, status: 503, json: async () => ({ error: { code: 'error.aiChat.disabled', message: 'off' } }),
    })
    await expect(aiChatApi.send({ message: 'hi', history: [] })).rejects.toMatchObject({
      status: 503, code: 'error.aiChat.disabled',
    })
  })

  it('quota GETs /ai-chat/quota and opened POSTs the video id', async () => {
    mockFetch.mockResolvedValue({ ok: true, status: 200, json: async () => ({ data: {} }) })
    await aiChatApi.quota()
    expect(mockFetch.mock.calls[0][0]).toBe(`${getBaseUrl()}/ai-chat/quota`)
    expect(mockFetch.mock.calls[0][1].method).toBe('GET')
    await aiChatApi.opened(48)
    expect(mockFetch.mock.calls[1][0]).toBe(`${getBaseUrl()}/ai-chat/opened`)
    expect(JSON.parse(mockFetch.mock.calls[1][1].body)).toEqual({ videoId: 48 })
  })
})
