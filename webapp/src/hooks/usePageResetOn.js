import { useState } from 'react'

/** Page state that falls back to 0 whenever `key` (e.g. the debounced search term) changes. */
export function usePageResetOn(key) {
  const [state, setState] = useState({ key, page: 0 })
  const page = state.key === key ? state.page : 0
  const setPage = (next) => setState(prev => {
    const current = prev.key === key ? prev.page : 0
    return { key, page: typeof next === 'function' ? next(current) : next }
  })
  return [page, setPage]
}
