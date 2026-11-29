import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor, within, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AppShell from '../AppShell.jsx'
import { BrowserRouter } from 'react-router-dom'
import { notificationsApi } from '../../../api/notifications.js'

let auth
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => auth }))
vi.mock('../../../hooks/useLocaleSync.js', () => ({ useLocaleSync: () => {} }))
vi.mock('../../../hooks/useTheme.js', () => ({ useTheme: () => ({ theme: 'dark', toggle: vi.fn() }) }))
vi.mock('../../../hooks/usePayments.js', () => ({ usePaymentsConfig: () => ({ enabled: true }) }))
vi.mock('../../../api/sseStream.js', () => ({
  openStream: vi.fn(({ signal }) => new Promise((_, reject) => signal.addEventListener('abort', () => reject(new Error('aborted'))))),
}))
vi.mock('../../../api/notifications.js', () => ({
  NOTIFICATIONS_STREAM_URL: () => 'http://api/notifications/stream',
  notificationsApi: { list: vi.fn(), unreadCount: vi.fn(), markRead: vi.fn(), markAllRead: vi.fn() },
}))

vi.mock('../../auth/LoginForm.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MagicLinkHandler.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MFALoginModal.jsx', () => ({ default: () => null }))
vi.mock('../../auth/ProfileModal.jsx', () => ({ default: () => null }))
vi.mock('../../modals/DeleteConfirmModal.jsx', () => ({ default: () => null }))
vi.mock('../../explore/ExploreView.jsx', () => ({ default: () => <div data-testid="explore" /> }))
vi.mock('../../settings/SettingsPage.jsx', () => ({ default: () => <div data-testid="settings" /> }))
vi.mock('../../history/HistoryView.jsx', () => ({ default: () => <div data-testid="history" /> }))
vi.mock('../../payments/DonatePage.jsx', () => ({
  default: ({ tab, onTabChange }) => (
    <div data-testid="donate" data-tab={tab}><button onClick={() => onTabChange('premium')}>to-premium</button></div>
  ),
}))
vi.mock('../../library/LibraryView.jsx', () => ({
  default: ({ collectionId, onOpenCollection, playing, onPlay, onPlayerBack, onPlayingVideoChange }) => (
    <div data-testid="library" data-collection={collectionId ?? ''} data-playing={playing ? `${playing.collectionId}:${playing.videoId ?? ''}` : ''}>
      <button onClick={() => onOpenCollection('3')}>open-3</button>
      <button onClick={() => onOpenCollection(null)}>close</button>
      <button onClick={() => onPlay('3', null)}>play-3</button>
      <button onClick={() => onPlay('3', '8')}>play-3-from-8</button>
      <button onClick={() => onPlayingVideoChange({ id: 21 })}>swipe-to-21</button>
      <button onClick={() => onPlayerBack()}>player-back</button>
    </div>
  ),
}))
vi.mock('../../admin/AdminView.jsx', () => ({
  default: ({ tab, onTabChange }) => (
    <div data-testid="admin" data-tab={tab ?? ''}><button onClick={() => onTabChange('SCHEDULED_JOBS')}>to-jobs</button></div>
  ),
}))
vi.mock('../../video/VideoFeed.jsx', () => ({
  PublicFeed: ({ deepLinkId, onActiveVideoChange }) => (
    <div data-testid="public-feed" data-deeplink={deepLinkId ?? ''}>
      <button onClick={() => onActiveVideoChange({ id: 12 })}>swipe-to-12</button>
    </div>
  ),
}))

function renderShell(url = '/') {
  window.history.replaceState(null, '', url)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <BrowserRouter><AppShell /></BrowserRouter>
    </QueryClientProvider>,
  )
}

const mobileNav = () => document.querySelector('.mobile-nav')
const back = () => act(() => { window.history.back() })

beforeEach(() => {
  vi.clearAllMocks()
  auth = { user: { email: 'a@x.com', isAdmin: true }, jwt: 'j', isLoggedIn: true, logout: vi.fn() }
  notificationsApi.unreadCount.mockResolvedValue({ data: { count: 0 } })
  notificationsApi.list.mockResolvedValue({ data: { content: [] } })
})

describe('AppShell URL routing (ADR-0041)', () => {
  it('each page opens from its own URL', () => {
    for (const [url, id] of [['/', 'explore'], ['/feed', 'public-feed'], ['/library', 'library'], ['/history', 'history'], ['/settings', 'settings'], ['/donate', 'donate'], ['/admin', 'admin']]) {
      const { unmount } = renderShell(url)
      expect(screen.getByTestId(id)).toBeTruthy()
      unmount()
    }
  })

  it('unknown paths fall back to Explore', () => {
    renderShell('/no/such/page')
    expect(screen.getByTestId('explore')).toBeTruthy()
  })

  it('nav clicks put the page in the address bar', () => {
    renderShell()
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Thư viện/ }))
    expect(window.location.pathname).toBe('/library')
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Lịch sử/ }))
    expect(window.location.pathname).toBe('/history')
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Trang chủ/ }))
    expect(window.location.pathname).toBe('/feed')
  })

  it('Back returns to the previous page', async () => {
    renderShell()
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Thư viện/ }))
    // A second click on the open page adds no history entry
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Thư viện/ }))
    expect(screen.getByTestId('library')).toBeTruthy()
    await back()
    await waitFor(() => expect(screen.getByTestId('explore')).toBeTruthy())
    expect(window.location.pathname).toBe('/')
  })

  it('/v/<id> opens the feed on that video', () => {
    renderShell('/v/9')
    expect(screen.getByTestId('public-feed').dataset.deeplink).toBe('9')
  })

  it('the URL follows the video on screen without adding history entries', () => {
    renderShell('/feed')
    const before = window.history.length
    fireEvent.click(screen.getByText('swipe-to-12'))
    expect(window.location.pathname).toBe('/v/12')
    expect(window.history.length).toBe(before)
  })

  it('Back onto /v/<id> reopens the feed on that video', async () => {
    renderShell('/v/5')
    fireEvent.click(within(mobileNav()).getByRole('button', { name: /Lịch sử/ }))
    expect(screen.getByTestId('history')).toBeTruthy()
    await back()
    await waitFor(() => expect(screen.getByTestId('public-feed').dataset.deeplink).toBe('5'))
  })

  it('a collection has its own URL', () => {
    renderShell('/library/7')
    expect(screen.getByTestId('library').dataset.collection).toBe('7')
    fireEvent.click(screen.getByText('open-3'))
    expect(window.location.pathname).toBe('/library/3')
    fireEvent.click(screen.getByText('close'))
    expect(window.location.pathname).toBe('/library')
  })

  it('"Phát" on a collection puts the player and the video on screen in the URL', async () => {
    renderShell('/library')
    fireEvent.click(screen.getByText('play-3'))
    expect(window.location.pathname).toBe('/library/3/play')
    expect(screen.getByTestId('library').dataset.playing).toBe('3:')
    const before = window.history.length
    fireEvent.click(screen.getByText('swipe-to-21'))
    expect(window.location.pathname).toBe('/library/3/v/21')
    expect(window.history.length).toBe(before)
    expect(screen.getByTestId('library').dataset.playing).toBe('3:21')
    fireEvent.click(screen.getByText('player-back'))
    await waitFor(() => expect(window.location.pathname).toBe('/library'))
    expect(screen.getByTestId('library').dataset.playing).toBe('')
  })

  it('a tile opens the player on that video', () => {
    renderShell('/library/3')
    fireEvent.click(screen.getByText('play-3-from-8'))
    expect(window.location.pathname).toBe('/library/3/v/8')
    expect(screen.getByTestId('library').dataset.playing).toBe('3:8')
  })

  it('the player back button of a shared link goes to its collection', () => {
    renderShell('/library/3/v/8')
    expect(screen.getByTestId('library').dataset.playing).toBe('3:8')
    fireEvent.click(screen.getByText('player-back'))
    expect(window.location.pathname).toBe('/library/3')
  })

  it('the admin tab lives in the URL', () => {
    renderShell('/admin/import-video')
    expect(screen.getByTestId('admin').dataset.tab).toBe('IMPORT_VIDEO')
    fireEvent.click(screen.getByText('to-jobs'))
    expect(window.location.pathname).toBe('/admin/scheduled-jobs')
    expect(screen.getByTestId('admin').dataset.tab).toBe('SCHEDULED_JOBS')
  })

  it('the donate tab lives in the URL', () => {
    renderShell('/donate')
    expect(screen.getByTestId('donate').dataset.tab).toBe('donate')
    fireEvent.click(screen.getByText('to-premium'))
    expect(window.location.pathname).toBe('/donate/premium')
    expect(screen.getByTestId('donate').dataset.tab).toBe('premium')
  })

  it('old ?l= share links are rewritten to /library/<id>', () => {
    renderShell('/?l=3')
    expect(window.location.pathname).toBe('/library/3')
    expect(window.location.search).toBe('')
    expect(screen.getByTestId('library').dataset.collection).toBe('3')
  })
})
