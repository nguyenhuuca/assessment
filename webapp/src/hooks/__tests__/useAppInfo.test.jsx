import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'

const getAppInfo = vi.fn()
vi.mock('../../api/appInfo.js', () => ({ getAppInfo: (...a) => getAppInfo(...a) }))

import { useAppInfo } from '../useAppInfo.js'

function wrapper({ children }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

describe('useAppInfo', () => {
  beforeEach(() => {
    getAppInfo.mockReset()
  })

  it('is staging when the API says staging', async () => {
    getAppInfo.mockResolvedValue({ status: 'SUCCESS', data: { env: 'staging' } })
    const { result } = renderHook(() => useAppInfo(), { wrapper })
    await waitFor(() => expect(result.current.isStaging).toBe(true))
  })

  it('is not staging for prod', async () => {
    getAppInfo.mockResolvedValue({ status: 'SUCCESS', data: { env: 'prod' } })
    const { result } = renderHook(() => useAppInfo(), { wrapper })
    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(result.current.isStaging).toBe(false)
  })

  it('is not staging when the call fails', async () => {
    getAppInfo.mockRejectedValue({ status: 503 })
    const { result } = renderHook(() => useAppInfo(), { wrapper })
    await waitFor(() => expect(result.current.isError).toBe(true))
    expect(result.current.isStaging).toBe(false)
  })
})
