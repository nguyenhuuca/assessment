import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { renderHook, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useDisableAccountMfa } from '../useAdmin.js'
import * as adminApi from '../../api/admin.js'

vi.mock('../../api/admin.js', () => ({ disableAccountMfa: vi.fn() }))

beforeEach(() => vi.clearAllMocks())

describe('useDisableAccountMfa', () => {
  it('sends the account id and invalidates the accounts list', async () => {
    adminApi.disableAccountMfa.mockResolvedValue({})
    const client = new QueryClient({ defaultOptions: { mutations: { retry: false } } })
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const wrapper = ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
    const { result } = renderHook(() => useDisableAccountMfa(), { wrapper })

    await act(() => result.current.mutateAsync(12))

    expect(adminApi.disableAccountMfa).toHaveBeenCalledWith(12)
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['admin', 'accounts'] })
  })
})
