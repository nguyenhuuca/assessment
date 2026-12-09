import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter } from 'react-router-dom'
import AppShell from '../AppShell.jsx'
import { aiChatApi } from '../../../api/aiChat.js'

let auth
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => auth }))
vi.mock('../../../hooks/useLocaleSync.js', () => ({ useLocaleSync: () => {} }))
vi.mock('../../../hooks/useTheme.js', () => ({ useTheme: () => ({ theme: 'dark', toggle: vi.fn() }) }))
vi.mock('../../../api/sseStream.js', () => ({
  openStream: vi.fn(({ signal }) => new Promise((_, reject) => signal.addEventListener('abort', () => reject(new Error('aborted'))))),
}))
vi.mock('../../../api/notifications.js', () => ({
  NOTIFICATIONS_STREAM_URL: () => 'http://api/notifications/stream',
  notificationsApi: {
    list: vi.fn().mockResolvedValue({ data: { content: [] } }),
    unreadCount: vi.fn().mockResolvedValue({ data: { count: 0 } }),
    markRead: vi.fn(), markAllRead: vi.fn(),
  },
}))
vi.mock('../../../api/aiChat.js', () => ({
  aiChatApi: { send: vi.fn(), quota: vi.fn(), opened: vi.fn() },
}))
vi.mock('../../auth/LoginForm.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MagicLinkHandler.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MFALoginModal.jsx', () => ({ default: () => null }))
vi.mock('../../auth/ProfileModal.jsx', () => ({ default: () => null }))
vi.mock('../../modals/DeleteConfirmModal.jsx', () => ({ default: () => null }))
vi.mock('../../explore/ExploreView.jsx', () => ({ default: () => null }))
vi.mock('../../video/WatchedBadge.jsx', () => ({ default: () => null }))
vi.mock('../../video/VideoFeed.jsx', () => ({
  PublicFeed: ({ deepLinkId }) => <div data-testid="public-feed" data-deeplink={deepLinkId ?? ''} />,
}))

const OPEN = 'Mở trợ lý video'

function renderShell() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <BrowserRouter><AppShell /></BrowserRouter>
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  window.history.replaceState({}, '', '/')
  auth = { user: { email: 'me@x.com' }, jwt: 'j', isLoggedIn: true, logout: vi.fn() }
  aiChatApi.quota.mockResolvedValue({ data: { enabled: true, exempt: false, remaining: 5 } })
  aiChatApi.opened.mockResolvedValue(null)
})

describe('AppShell AI chat entry', () => {
  it('guests get no button and no quota call', async () => {
    auth = { user: null, jwt: null, isLoggedIn: false, logout: vi.fn() }
    renderShell()
    await new Promise(r => setTimeout(r, 20))
    expect(screen.queryAllByRole('button', { name: OPEN })).toHaveLength(0)
    expect(aiChatApi.quota).not.toHaveBeenCalled()
  })

  it('enabled:false users get no button', async () => {
    aiChatApi.quota.mockResolvedValue({ data: { enabled: false } })
    renderShell()
    await waitFor(() => expect(aiChatApi.quota).toHaveBeenCalled())
    await new Promise(r => setTimeout(r, 20))
    expect(screen.queryAllByRole('button', { name: OPEN })).toHaveLength(0)
  })

  it('enabled users open the docked panel; a card click opens the video and keeps the panel on desktop', async () => {
    aiChatApi.send.mockImplementationOnce(async (_r, opts) => {
      opts.onEvent({ event: 'videos', data: JSON.stringify({ items: [{ id: 48, title: 'Funny cat', viewCount: 1 }] }) })
    })
    renderShell()
    const buttons = await screen.findAllByRole('button', { name: OPEN })
    fireEvent.click(buttons[0])
    expect(screen.getByRole('complementary', { name: 'Trợ lý video' })).toBeInTheDocument()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: 'cats' } })
    fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Enter' })
    fireEvent.click(await screen.findByRole('button', { name: /Funny cat/ }))
    expect(aiChatApi.opened).toHaveBeenCalledWith(48)
    expect(screen.getByRole('complementary', { name: 'Trợ lý video' })).toBeInTheDocument()
    expect(window.location.pathname).toContain('48')
  })

  it('on mobile a card click closes the sheet so the video is visible', async () => {
    const mm = window.matchMedia
    window.matchMedia = q => ({ matches: q.includes('max-width: 768px'), media: q, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} })
    try {
      aiChatApi.send.mockImplementationOnce(async (_r, opts) => {
        opts.onEvent({ event: 'videos', data: JSON.stringify({ items: [{ id: 49, title: 'Mobile cat', viewCount: 1 }] }) })
      })
      renderShell()
      const buttons = await screen.findAllByRole('button', { name: OPEN })
      fireEvent.click(buttons[0])
      fireEvent.change(screen.getByRole('textbox'), { target: { value: 'cats' } })
      fireEvent.keyDown(screen.getByRole('textbox'), { key: 'Enter' })
      fireEvent.click(await screen.findByRole('button', { name: /Mobile cat/ }))
      expect(screen.queryByRole('complementary', { name: 'Trợ lý video' })).toBeNull()
      expect(window.location.pathname).toContain('49')
    } finally {
      window.matchMedia = mm
    }
  })
})
