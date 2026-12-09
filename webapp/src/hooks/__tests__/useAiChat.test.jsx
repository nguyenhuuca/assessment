import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { renderHook, waitFor, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useAiChat, useAiChatQuota, aiChatErrorKey } from '../useAiChat.js'
import { aiChatApi } from '../../api/aiChat.js'

let auth
vi.mock('../useAuth.js', () => ({ useAuth: () => auth }))
vi.mock('../../api/aiChat.js', () => ({
  aiChatApi: { send: vi.fn(), quota: vi.fn(), opened: vi.fn() },
}))

let client
const wrapper = ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
const ev = (event, obj) => ({ event, data: JSON.stringify(obj) })

/** Queues one send() whose events are pushed by the test; resolves on finish(). */
function controlledSend() {
  const h = {}
  aiChatApi.send.mockImplementationOnce((_req, opts) => new Promise((resolve, reject) => {
    h.emit = (e) => opts.onEvent(e)
    h.finish = resolve
    h.fail = reject
    h.signal = opts.signal
  }))
  return h
}

beforeEach(() => {
  vi.clearAllMocks()
  auth = { isLoggedIn: true }
  aiChatApi.quota.mockResolvedValue({ data: { enabled: true, remaining: 17 } })
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
})

describe('useAiChatQuota', () => {
  it('loads the quota for a logged-in user under the aiChat key', async () => {
    const { result } = renderHook(() => useAiChatQuota(), { wrapper })
    await waitFor(() => expect(result.current.data).toEqual({ enabled: true, remaining: 17 }))
    expect(client.getQueryData(['aiChat', 'quota'])).toBeDefined()
  })

  it('stays idle for guests', () => {
    auth = { isLoggedIn: false }
    renderHook(() => useAiChatQuota(), { wrapper })
    expect(aiChatApi.quota).not.toHaveBeenCalled()
  })

  it('does not retry a failure', async () => {
    aiChatApi.quota.mockRejectedValue({ status: 403 })
    const c = new QueryClient()
    const w = ({ children }) => <QueryClientProvider client={c}>{children}</QueryClientProvider>
    const { result } = renderHook(() => useAiChatQuota(), { wrapper: w })
    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(aiChatApi.quota).toHaveBeenCalledTimes(1)
  })
})

describe('useAiChat', () => {
  it('accumulates deltas, attaches cards and refetches quota when done', async () => {
    const quota = renderHook(() => useAiChatQuota(), { wrapper })
    await waitFor(() => expect(quota.result.current.data).toBeDefined())
    const s = controlledSend()
    const { result } = renderHook(() => useAiChat(), { wrapper })

    act(() => { result.current.send('  mèo  ') })
    expect(result.current.streaming).toBe(true)
    expect(result.current.turns.map(t => t.role)).toEqual(['user', 'assistant'])
    expect(result.current.turns[0].text).toBe('mèo')

    act(() => {
      s.emit(ev('delta', { text: 'Đây là ' }))
      s.emit(ev('delta', { text: 'video' }))
      s.emit(ev('videos', { items: [{ id: 48, title: 'Cat' }] }))
      s.emit(ev('done', { remaining: 16 }))
    })
    expect(result.current.turns[1].text).toBe('Đây là video')
    expect(result.current.turns[1].videos).toEqual([{ id: 48, title: 'Cat' }])

    await act(async () => { s.finish() })
    await waitFor(() => expect(result.current.streaming).toBe(false))
    await waitFor(() => expect(aiChatApi.quota).toHaveBeenCalledTimes(2))
  })

  it('allows one stream at a time', async () => {
    const s = controlledSend()
    const { result } = renderHook(() => useAiChat(), { wrapper })
    act(() => { result.current.send('one') })
    await act(async () => { await result.current.send('two') })
    expect(aiChatApi.send).toHaveBeenCalledTimes(1)
    expect(result.current.turns).toHaveLength(2)
    await act(async () => { s.finish() })
  })

  it('sends at most 6 previous turns, each cut to 2000 chars', async () => {
    const { result } = renderHook(() => useAiChat(), { wrapper })
    for (let i = 0; i < 5; i++) {
      const s = controlledSend()
      act(() => { result.current.send(i === 4 ? 'y'.repeat(2500) : `q${i}`) })
      act(() => { s.emit(ev('delta', { text: `a${i}` })) })
      await act(async () => { s.finish() })
    }
    aiChatApi.send.mockResolvedValueOnce()
    await act(async () => { await result.current.send('last') })
    const [req] = aiChatApi.send.mock.calls.at(-1)
    expect(req.message).toBe('last')
    expect(req.history).toHaveLength(6)
    expect(req.history.map(h => h.role)).toEqual(['user', 'assistant', 'user', 'assistant', 'user', 'assistant'])
    expect(req.history.map(h => h.content.slice(0, 2))).toEqual(['q2', 'a2', 'q3', 'a3', 'yy', 'a4'])
    expect(req.history[4].content).toHaveLength(2000)
  })

  it('maps a JSON error to a display key and keeps the failed turn out of history', async () => {
    aiChatApi.send.mockRejectedValueOnce({ status: 429, code: 'error.aiChat.dailyLimit', resetsAt: 'R' })
    const { result } = renderHook(() => useAiChat(), { wrapper })
    await act(async () => { await result.current.send('hi') })
    expect(result.current.error).toMatchObject({ key: 'errors.dailyLimit', resetsAt: 'R' })
    expect(result.current.streaming).toBe(false)
    aiChatApi.send.mockResolvedValueOnce()
    await act(async () => { await result.current.send('again') })
    expect(aiChatApi.send.mock.calls.at(-1)[0].history).toEqual([{ role: 'user', content: 'hi' }])
    expect(result.current.error).toBeNull()
  })

  it('handles an SSE error event and refetches quota', async () => {
    const quota = renderHook(() => useAiChatQuota(), { wrapper })
    await waitFor(() => expect(quota.result.current.data).toBeDefined())
    const s = controlledSend()
    const { result } = renderHook(() => useAiChat(), { wrapper })
    act(() => { result.current.send('hi') })
    act(() => { s.emit(ev('error', { code: 'error.aiChat.timeout', message: 'slow' })) })
    await act(async () => { s.finish() })
    expect(result.current.error.key).toBe('errors.timeout')
    await waitFor(() => expect(aiChatApi.quota).toHaveBeenCalledTimes(2))
  })

  it('aborts the in-flight stream on reset and clears state', async () => {
    const s = controlledSend()
    const { result } = renderHook(() => useAiChat(), { wrapper })
    act(() => { result.current.send('hi') })
    act(() => { result.current.reset() })
    expect(s.signal.aborted).toBe(true)
    expect(result.current.turns).toEqual([])
    expect(result.current.streaming).toBe(false)
    await act(async () => { s.fail(Object.assign(new Error('aborted'), { name: 'AbortError' })) })
    expect(result.current.error).toBeNull()
  })

  it('aborts on unmount', () => {
    const s = controlledSend()
    const { result, unmount } = renderHook(() => useAiChat(), { wrapper })
    act(() => { result.current.send('hi') })
    unmount()
    expect(s.signal.aborted).toBe(true)
  })
})

describe('aiChatErrorKey', () => {
  it('maps known codes, 429 and unknown', () => {
    expect(aiChatErrorKey('error.auth.required')).toBe('errors.authRequired')
    expect(aiChatErrorKey('error.aiChat.busy')).toBe('errors.busy')
    expect(aiChatErrorKey('rate.limit.key', 429)).toBe('errors.rateLimited')
    expect(aiChatErrorKey(undefined, 500)).toBe('errors.generic')
  })
})
