import React, { useEffect } from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { BrowserRouter } from 'react-router-dom'
import AppShell from '../AppShell.jsx'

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
  aiChatApi: { send: vi.fn(), quota: vi.fn().mockResolvedValue({ data: { enabled: false } }), opened: vi.fn() },
}))
vi.mock('../../auth/LoginForm.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MagicLinkHandler.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MFALoginModal.jsx', () => ({ default: () => null }))
vi.mock('../../auth/ProfileModal.jsx', () => ({ default: () => null }))
vi.mock('../../modals/DeleteConfirmModal.jsx', () => ({ default: () => null }))
vi.mock('../../explore/ExploreView.jsx', () => ({ default: () => null }))
vi.mock('../../video/WatchedBadge.jsx', () => ({ default: () => null }))
vi.mock('../../video/VideoFeed.jsx', () => ({ PublicFeed: () => <div data-testid="public-feed" /> }))
// A Library player reports itself through onPlayerChange, like LibraryView does in an effect
vi.mock('../../library/LibraryView.jsx', () => ({
  default: function LibraryViewMock({ playing, onPlayerChange, mobileSearchOpen }) {
    useEffect(() => { onPlayerChange?.(!!playing) }, [playing, onPlayerChange])
    return <div data-testid="library" data-search-open={String(!!mobileSearchOpen)} />
  },
}))

const SEARCH = 'Tìm video'

function renderShell() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <BrowserRouter><AppShell /></BrowserRouter>
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  auth = { user: { email: 'me@x.com' }, jwt: 'j', isLoggedIn: true, logout: vi.fn() }
})

describe('AppShell desktop header search button', () => {
  it('shows on Home', async () => {
    window.history.replaceState({}, '', '/feed')
    renderShell()
    expect(await screen.findByTitle(SEARCH)).toBeTruthy()
  })

  it('shows while a collection player is on screen and toggles the search', async () => {
    window.history.replaceState({}, '', '/library/5/v/91')
    renderShell()
    const btn = await screen.findByTitle(SEARCH)
    expect(screen.getByTestId('library').dataset.searchOpen).toBe('false')
    fireEvent.click(btn)
    expect(screen.getByTestId('library').dataset.searchOpen).toBe('true')
  })

  it('is absent on the library grid', async () => {
    window.history.replaceState({}, '', '/library')
    renderShell()
    await screen.findByTestId('library')
    expect(screen.queryByTitle(SEARCH)).toBeNull()
  })
})
