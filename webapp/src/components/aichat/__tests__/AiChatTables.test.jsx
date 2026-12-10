import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AiChatPanel from '../AiChatPanel.jsx'
import AiChatMessage from '../AiChatMessage.jsx'
import { aiChatApi } from '../../../api/aiChat.js'

vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ isLoggedIn: true, user: { email: 'a@x.com' } }) }))
vi.mock('../../video/WatchedBadge.jsx', () => ({ default: () => null }))
vi.mock('../../../api/aiChat.js', () => ({
  aiChatApi: { send: vi.fn(), quota: vi.fn(), opened: vi.fn() },
}))

const ev = (event, obj) => ({ event, data: JSON.stringify(obj) })
const TABLE = '| Day | Users |\n|---|---|\n| Mon | **5** |\n| Tue | <b>x</b> |'

function renderPanel() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <AiChatPanel onClose={vi.fn()} onOpenVideo={vi.fn()} />
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  aiChatApi.quota.mockResolvedValue({ data: { enabled: true, exempt: false, remaining: 5 } })
})

describe('AiChatMessage tables', () => {
  const turn = (text) => ({ id: 'a1', role: 'assistant', text, videos: [] })

  it('renders header and rows; cell text is literal and bold works', () => {
    const { container } = render(<AiChatMessage turn={turn(`Totals:\n${TABLE}`)} streaming={false} onOpenVideo={vi.fn()} />)
    const table = container.querySelector('table.aichat-table')
    expect(table).not.toBeNull()
    expect(table.querySelectorAll('th')).toHaveLength(2)
    expect(table.querySelectorAll('tbody tr')).toHaveLength(2)
    expect(screen.getByText('5').tagName).toBe('STRONG')
    expect(screen.getByText('<b>x</b>')).toBeInTheDocument()
    expect(table.querySelector('b')).toBeNull()
    expect(container.textContent).toContain('Totals:')
  })

  it('keeps a partially streamed table as text until the separator exists', () => {
    const { container } = render(<AiChatMessage turn={turn('| Day | Users |')} streaming onOpenVideo={vi.fn()} />)
    expect(container.querySelector('table')).toBeNull()
    expect(container.textContent).toContain('| Day | Users |')
  })
})

describe('AiChatPanel status and admin starters', () => {
  it('shows the fetching line on status and clears it on delta', async () => {
    let emit
    aiChatApi.send.mockImplementationOnce((_r, opts) => new Promise(() => { emit = (e) => act(() => opts.onEvent(e)) }))
    renderPanel()
    const input = screen.getByRole('textbox')
    fireEvent.change(input, { target: { value: 'revenue' } })
    fireEvent.keyDown(input, { key: 'Enter' })
    await emit(ev('status', { tool: 'revenue' }))
    expect(screen.getByText('Đang lấy số liệu…')).toBeInTheDocument()
    await emit(ev('delta', { text: 'ok' }))
    expect(screen.queryByText('Đang lấy số liệu…')).toBeNull()
  })

  it('shows admin starters only when exempt', async () => {
    const { unmount } = renderPanel()
    await screen.findByText(/5/)
    expect(document.querySelectorAll('.aichat-starter')).toHaveLength(3)
    unmount()
    aiChatApi.quota.mockResolvedValue({ data: { enabled: true, exempt: true, remaining: 0 } })
    renderPanel()
    await screen.findByText('Không giới hạn lượt')
    expect(document.querySelectorAll('.aichat-starter')).toHaveLength(6)
    expect(screen.getByText('Doanh thu tháng này')).toBeInTheDocument()
  })
})
