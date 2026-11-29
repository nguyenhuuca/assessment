import React from 'react'
import i18n from '../../../i18n/index.js'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AppShell from '../AppShell.jsx'
import { BrowserRouter } from 'react-router-dom'
import { commentsApi } from '../../../api/comments.js'
import { notificationsApi } from '../../../api/notifications.js'

vi.mock('../../../api/comments.js', () => ({
  commentsApi: { list: vi.fn(), post: vi.fn(), delete: vi.fn() },
}))
vi.mock('../../../api/sseStream.js', () => ({
  openStream: vi.fn(({ signal }) => new Promise((_, reject) => signal.addEventListener('abort', () => reject(new Error('aborted'))))),
}))
vi.mock('../../../api/notifications.js', () => ({
  NOTIFICATIONS_STREAM_URL: () => 'http://api/notifications/stream',
  notificationsApi: { list: vi.fn(), unreadCount: vi.fn(), markRead: vi.fn(), markAllRead: vi.fn() },
}))

vi.mock('../../../hooks/useAuth.js', () => ({
  useAuth: () => ({ user: { email: 'me@x.com' }, jwt: 'jwt-1', isLoggedIn: true, logout: vi.fn() }),
}))
vi.mock('../../../hooks/useLocaleSync.js', () => ({ useLocaleSync: () => {} }))
vi.mock('../../../hooks/useTheme.js', () => ({ useTheme: () => ({ theme: 'dark', toggle: vi.fn() }) }))

vi.mock('../../auth/LoginForm.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MagicLinkHandler.jsx', () => ({ default: () => null }))
vi.mock('../../auth/MFALoginModal.jsx', () => ({ default: () => null }))
vi.mock('../../auth/ProfileModal.jsx', () => ({ default: () => null }))
vi.mock('../../modals/DeleteConfirmModal.jsx', () => ({ default: () => null }))
vi.mock('../../explore/ExploreView.jsx', () => ({ default: () => null }))
vi.mock('../../admin/AdminView.jsx', () => ({ default: () => null }))
vi.mock('../../settings/SettingsPage.jsx', () => ({ default: () => null }))
vi.mock('../../library/LibraryView.jsx', () => ({ default: () => <div data-testid="library" /> }))
vi.mock('../../history/HistoryView.jsx', () => ({ default: () => <div data-testid="history" /> }))
vi.mock('../../video/VideoFeed.jsx', () => ({
  PublicFeed: ({ deepLinkId }) => <div data-testid="public-feed" data-deeplink={deepLinkId ?? ''} />,
}))

const at = (m) => new Date(Date.now() - m * 60000).toISOString()
const node = (id, content, m, replies = []) => ({
  id, userEmail: 'bob@x.com', content, createdAt: at(m), replies, removed: false, deleted: false,
})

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
  const replies = [1, 2, 3, 4, 5].map(i => node(`r${i}`, `reply ${i}`, 50 - i))
  commentsApi.list.mockResolvedValue({ data: [node('root', 'root text', 60, replies)] })
  notificationsApi.unreadCount.mockResolvedValue({ data: { count: 1 } })
  notificationsApi.list.mockResolvedValue({
    data: {
      content: [{
        id: 'n1', type: 'COMMENT_REPLY', videoId: 9, commentId: 'r2', actorDisplay: 'bob',
        actorCount: 1, snippet: 'reply 2', read: false, updatedAt: new Date().toISOString(),
      }],
    },
  })
  notificationsApi.markRead.mockResolvedValue(null)
})

describe('AppShell deep link ?v=&c=', () => {
  it('opens the comment panel, highlights the comment and expands a collapsed reply', async () => {
    window.history.replaceState({}, '', '/?v=7&c=r5')
    renderShell()

    expect(await screen.findByText('reply 5')).toBeTruthy()
    expect(commentsApi.list).toHaveBeenCalledWith('7')
    const row = document.querySelector('[data-comment-id="r5"]')
    expect(row.classList.contains('comment-highlight')).toBe(true)
    expect(document.querySelectorAll('.comment-highlight')).toHaveLength(1)
    expect(screen.getByTestId('public-feed').dataset.deeplink).toBe('7')
    // The legacy link is rewritten to its path (ADR-0041)
    expect(window.location.pathname).toBe('/v/7')
    expect(window.location.search).toBe('?c=r5')
  })

  it('does not open the panel for ?v= alone', async () => {
    window.history.replaceState({}, '', '/?v=7')
    renderShell()
    await waitFor(() => expect(screen.getByTestId('public-feed').dataset.deeplink).toBe('7'))
    expect(commentsApi.list).not.toHaveBeenCalled()
  })

  it('clicking a notification jumps to the video and highlights the comment', async () => {
    renderShell()
    const bells = await screen.findAllByRole('button', { name: 'Thông báo, 1 chưa đọc' })
    fireEvent.click(bells[0])
    fireEvent.click(await screen.findByText('bob đã trả lời bình luận của bạn'))

    await waitFor(() => expect(commentsApi.list).toHaveBeenCalledWith('9'))
    await screen.findByText('root text')
    const row = document.querySelector('[data-comment-id="r2"]')
    expect(row.classList.contains('comment-highlight')).toBe(true)
    expect(screen.getByTestId('public-feed').dataset.deeplink).toBe('9')
    expect(notificationsApi.markRead).toHaveBeenCalledWith('n1')
  })
})

describe('AppShell navigation', () => {
  it('lands on Explore, not the autoplay feed, when the URL has no deep link', () => {
    renderShell()
    expect(screen.queryByTestId('public-feed')).toBeNull()
    expect(within(document.querySelector('.mobile-nav')).getByRole('button', { name: /Khám phá/ })).toHaveAttribute('aria-current', 'page')
  })

  it('has no Popular / Funny / Private feed tabs; Home shows the single feed', () => {
    renderShell()
    fireEvent.click(within(document.querySelector('.mobile-nav')).getByRole('button', { name: /Trang chủ/ }))
    expect(screen.getByTestId('public-feed')).toBeTruthy()
    for (const label of ['Popular', 'Funny', 'Private']) {
      expect(screen.queryByRole('button', { name: label })).toBeNull()
    }
  })

  it('mobile nav reaches Library and back to Home', () => {
    renderShell()
    const mobileNav = document.querySelector('.mobile-nav')
    fireEvent.click(within(mobileNav).getByRole('button', { name: /Thư viện/ }))
    expect(screen.getByTestId('library')).toBeTruthy()
    expect(within(mobileNav).getByRole('button', { name: /Thư viện/ })).toHaveAttribute('aria-current', 'page')
    fireEvent.click(within(mobileNav).getByRole('button', { name: /Trang chủ/ }))
    expect(screen.getByTestId('public-feed')).toBeTruthy()
  })

  it('mobile nav reaches History', () => {
    renderShell()
    const mobileNav = document.querySelector('.mobile-nav')
    fireEvent.click(within(mobileNav).getByRole('button', { name: /Lịch sử/ }))
    expect(screen.getByTestId('history')).toBeTruthy()
    expect(within(mobileNav).getByRole('button', { name: /Lịch sử/ })).toHaveAttribute('aria-current', 'page')
  })
})

describe('AppShell navigation in English', () => {
  it('shows English nav labels after switching language', async () => {
    await i18n.changeLanguage('en')
    renderShell()
    const mobileNav = document.querySelector('.mobile-nav')
    expect(within(mobileNav).getByRole('button', { name: /Home/ })).toBeTruthy()
    expect(within(mobileNav).getByRole('button', { name: /Library/ })).toBeTruthy()
    expect(document.querySelector('.desktop-sidenav')).toHaveTextContent('Explore')
  })
})
