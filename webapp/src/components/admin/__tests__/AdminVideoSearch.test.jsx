import React from 'react'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AdminVideoTable from '../AdminVideoTable.jsx'
import * as adminApi from '../../../api/admin.js'

vi.mock('../../../api/admin.js', () => ({
  getVideos: vi.fn(),
  updateVideoStatus: vi.fn(),
  updateVideoPriority: vi.fn(),
  updateVideoVisibility: vi.fn(),
  updateVideoDetails: vi.fn(),
  deleteVideo: vi.fn(),
  enableVideoHls: vi.fn(),
  disableVideoHls: vi.fn(),
  bulkVideos: vi.fn(),
}))
vi.mock('../../../api/collections.js', () => ({
  collectionsApi: { mine: vi.fn(), create: vi.fn(), bulkAddVideos: vi.fn(), membership: vi.fn() },
}))
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ user: { role: 'ADMIN' } }) }))

const video = (o) => ({ id: 1, title: 'Clip', status: 'PUBLISHED', priority: 0, viewCount: 3, ...o })
const page = (content, totalPages = 1) => ({ data: { content, totalPages, totalElements: content.length } })

function renderTable() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={qc}><AdminVideoTable statusFilter={null} /></QueryClientProvider>)
}

beforeEach(() => vi.clearAllMocks())

describe('AdminVideoTable search', () => {
  it('typing sends no request; Search button sends q, resets to page 0 and shows a no-results row', async () => {
    adminApi.getVideos.mockResolvedValue(page([video({ id: 1, title: 'One' })], 3))
    renderTable()
    await screen.findByText('One')
    fireEvent.click(screen.getByText('2'))
    await waitFor(() => expect(adminApi.getVideos).toHaveBeenLastCalledWith(expect.objectContaining({ page: 1 })))

    adminApi.getVideos.mockResolvedValue(page([]))
    const before = adminApi.getVideos.mock.calls.length
    fireEvent.change(screen.getByLabelText('Tìm video'), { target: { value: ' zzz ' } })
    await new Promise(r => setTimeout(r, 400))
    expect(adminApi.getVideos.mock.calls.length).toBe(before)

    fireEvent.click(screen.getByRole('button', { name: /^Tìm$/ }))
    await waitFor(() => expect(adminApi.getVideos).toHaveBeenLastCalledWith({ page: 0, size: 20, q: 'zzz' }))
    expect(await screen.findByText(/zzz/, { selector: 'td' })).toBeInTheDocument()
  })

  it('Enter submits and "#48" searches id 48', async () => {
    adminApi.getVideos.mockResolvedValue(page([video({ id: 1, title: 'One' })]))
    renderTable()
    await screen.findByText('One')
    const input = screen.getByLabelText('Tìm video')
    fireEvent.change(input, { target: { value: '#48' } })
    fireEvent.submit(input.closest('form'))
    await waitFor(() => expect(adminApi.getVideos).toHaveBeenLastCalledWith({ page: 0, size: 20, q: '48' }))
  })

  it('clear button empties the box and shows the full list again', async () => {
    adminApi.getVideos.mockResolvedValue(page([video({ id: 1, title: 'One' })]))
    renderTable()
    await screen.findByText('One')
    adminApi.getVideos.mockResolvedValue(page([]))
    const input = screen.getByLabelText('Tìm video')
    fireEvent.change(input, { target: { value: 'x' } })
    fireEvent.submit(input.closest('form'))
    expect(await screen.findByText(/“x”/, { selector: 'td' })).toBeInTheDocument()
    fireEvent.click(screen.getByLabelText('Xóa tìm kiếm'))
    expect(input).toHaveValue('')
    expect(await screen.findByText('One')).toBeInTheDocument()
  })
})
