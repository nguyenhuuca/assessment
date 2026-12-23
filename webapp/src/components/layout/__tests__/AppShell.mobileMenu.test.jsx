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

describe('AppShell mobile top overlay and bottom menu', () => {
  it('the top-right overlay keeps only search and notifications', async () => {
    const { container } = renderShell()
    await waitFor(() => expect(aiChatApi.quota).toHaveBeenCalled())
    await new Promise(r => setTimeout(r, 20))
    const overlay = container.querySelector('.mobile-video-overlay-controls')
    const names = [...overlay.querySelectorAll('button')].map(b => b.getAttribute('aria-label') || b.title)
    expect(names).toContain('Tìm kiếm')
    expect(names).not.toContain(OPEN)
    expect(names).not.toContain('Hồ sơ')
    expect(names).not.toContain('Đăng xuất')
  })

  it('AI chat, profile and logout are in the bottom-nav menu', async () => {
    renderShell()
    // chat is enabled once the quota answers: the desktop header button shows it
    await screen.findAllByRole('button', { name: OPEN })
    fireEvent.click(screen.getByRole('button', { name: 'Menu' }))
    const items = (await screen.findAllByRole('menuitem')).map(i => i.textContent)
    expect(items.some(x => x.includes(OPEN))).toBe(true)
    expect(items.some(x => x.includes('Hồ sơ'))).toBe(true)
    fireEvent.click(screen.getByRole('menuitem', { name: /Đăng xuất/ }))
    expect(auth.logout).toHaveBeenCalled()
  })
})
