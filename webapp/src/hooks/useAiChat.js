import { useCallback, useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { aiChatApi } from '../api/aiChat.js'
import { useAuth } from './useAuth.js'

export const QUOTA_KEY = ['aiChat', 'quota']
export const MAX_HISTORY_TURNS = 6
export const MAX_TEXT = 2000

const ERROR_KEYS = {
  'error.aiChat.messageInvalid': 'messageInvalid',
  'error.auth.required': 'authRequired',
  'error.aiChat.notEnabled': 'notEnabled',
  'error.aiChat.busy': 'busy',
  'error.aiChat.dailyLimit': 'dailyLimit',
  'error.aiChat.disabled': 'disabled',
  'error.aiChat.upstream': 'upstream',
  'error.aiChat.timeout': 'timeout',
}

/** i18n key (namespace aiChat) for an error code; unknown codes fall back by HTTP status. */
export function aiChatErrorKey(code, status) {
  if (ERROR_KEYS[code]) return `errors.${ERROR_KEYS[code]}`
  if (status === 429) return 'errors.rateLimited'
  return 'errors.generic'
}

export function useAiChatQuota() {
  const { isLoggedIn } = useAuth()
  return useQuery({
    queryKey: QUOTA_KEY,
    queryFn: async () => {
      const res = await aiChatApi.quota()
      return res?.data ?? res
    },
    enabled: !!isLoggedIn,
    retry: false,
  })
}

function toHistory(turns) {
  return turns
    .filter((t) => t.text && !t.failed)
    .slice(-MAX_HISTORY_TURNS)
    .map((t) => ({ role: t.role, content: t.text.slice(0, MAX_TEXT) }))
}

function parse(data) {
  try { return JSON.parse(data) } catch { return null }
}

export function useAiChat() {
  const queryClient = useQueryClient()
  const [turns, setTurns] = useState([])
  const [streaming, setStreaming] = useState(false)
  const [error, setError] = useState(null)
  const turnsRef = useRef([])
  const controllerRef = useRef(null)
  const seq = useRef(0)

  const commit = useCallback((next) => {
    turnsRef.current = next
    setTurns(next)
  }, [])

  const abort = useCallback(() => {
    controllerRef.current?.abort()
    controllerRef.current = null
  }, [])

  useEffect(() => abort, [abort])

  const send = useCallback(async (text) => {
    const message = (text ?? '').trim()
    if (!message || controllerRef.current) return
    const controller = new AbortController()
    controllerRef.current = controller

    const history = toHistory(turnsRef.current)
    const assistantId = `a${++seq.current}`
    commit([
      ...turnsRef.current,
      { id: `u${seq.current}`, role: 'user', text: message },
      { id: assistantId, role: 'assistant', text: '', videos: [] },
    ])
    setError(null)
    setStreaming(true)

    const patch = (fn) => {
      if (controllerRef.current !== controller) return
      commit(turnsRef.current.map((t) => (t.id === assistantId ? fn(t) : t)))
    }
    const fail = (code, status, extra = {}) => {
      if (controllerRef.current !== controller) return
      setError({ code, status, key: aiChatErrorKey(code, status), ...extra })
      patch((t) => ({ ...t, failed: true }))
    }

    try {
      await aiChatApi.send({ message, history }, {
        signal: controller.signal,
        onEvent: ({ event, data }) => {
          const payload = parse(data)
          if (event === 'status') {
            patch((t) => ({ ...t, pendingTool: payload?.tool ?? true }))
          } else if (event === 'delta') {
            patch((t) => ({ ...t, pendingTool: undefined, text: t.text + (payload?.text ?? '') }))
          } else if (event === 'videos') {
            patch((t) => ({ ...t, pendingTool: undefined, videos: payload?.items ?? [] }))
          } else if (event === 'error') {
            patch((t) => ({ ...t, pendingTool: undefined }))
            fail(payload?.code, undefined)
          } else if (event === 'done') {
            patch((t) => ({ ...t, pendingTool: undefined }))
          }
        },
      })
    } catch (err) {
      if (err?.name === 'AbortError' || controller.signal.aborted) return
      fail(err?.code, err?.status, err?.resetsAt ? { resetsAt: err.resetsAt } : {})
    } finally {
      if (controllerRef.current === controller) {
        controllerRef.current = null
        setStreaming(false)
        queryClient.invalidateQueries({ queryKey: QUOTA_KEY })
      }
    }
  }, [commit, queryClient])

  const reset = useCallback(() => {
    abort()
    commit([])
    setError(null)
    setStreaming(false)
  }, [abort, commit])

  return { turns, send, streaming, error, reset }
}
