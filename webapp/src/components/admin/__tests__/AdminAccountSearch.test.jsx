import React from 'react'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AdminAccountTable from '../AdminAccountTable.jsx'
import * as adminApi from '../../../api/admin.js'

vi.mock('../../../api/admin.js', () => ({
  getAccounts: vi.fn(),
  updateAccountRole: vi.fn(),
  updateAccountPermissions: vi.fn(),
  deleteAccount: vi.fn(),
  bulkAccounts: vi.fn(),
}))
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ user: { email: 'boss@x.com', role: 'SUPER_ADMIN' } }) }))

const account = (o) => ({ id: 1, email: 'a@x.com', role: 'USER', mfaEnabled: false, permissions: 0, createdAt: null, ...o })
const page = (content) => ({ data: { content, totalPages: content.length ? 1 : 0, totalElements: content.length } })

beforeEach(() => vi.clearAllMocks())

describe('AdminAccountTable search', () => {
  it('typing sends no request; Enter sends q and shows a no-results row', async () => {
    adminApi.getAccounts.mockResolvedValue(page([account({})]))
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={qc}><AdminAccountTable /></QueryClientProvider>)
    await screen.findByText('a@x.com')

    adminApi.getAccounts.mockResolvedValue(page([]))
    const before = adminApi.getAccounts.mock.calls.length
    const input = screen.getByLabelText('Tìm tài khoản')
    fireEvent.change(input, { target: { value: 'nobody' } })
    await new Promise(r => setTimeout(r, 400))
    expect(adminApi.getAccounts.mock.calls.length).toBe(before)

    fireEvent.submit(input.closest('form'))
    await waitFor(() => expect(adminApi.getAccounts).toHaveBeenLastCalledWith({ page: 0, size: 20, q: 'nobody' }))
    expect(await screen.findByText(/nobody/, { selector: 'td' })).toBeInTheDocument()
  })
})
