import React from 'react'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render as rtlRender, fireEvent, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import VideoPlayer, { INFO_HIDDEN_KEY } from '../VideoPlayer.jsx'

vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ isLoggedIn: false }) }))
vi.mock('../../../api/views.js', () => ({ viewsApi: { record: vi.fn() } }))
vi.mock('../../../api/watchHistory.js', () => ({
  watchHistoryApi: { progress: vi.fn(), summary: vi.fn() },
}))

const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
function render(ui) {
  const wrap = (node) => <QueryClientProvider client={client}>{node}</QueryClientProvider>
  const res = rtlRender(wrap(ui))
  return { ...res, rerender: (next) => res.rerender(wrap(next)) }
}

const video = { id: 1, src: 'https://x/stream/a', title: 'Tiêu đề video', userShared: 'canh@x.com', desc: 'Mô tả' }
const scrim = (c) => c.querySelector('.scrim')
const infoBtn = (c) => c.querySelector('.video-info-btn')

beforeEach(() => {
  localStorage.clear()
  vi.spyOn(HTMLMediaElement.prototype, 'play').mockImplementation(() => Promise.resolve())
  vi.spyOn(HTMLMediaElement.prototype, 'pause').mockImplementation(() => {})
})

describe('VideoPlayer info overlay toggle', () => {
  it('shows creator, title and description by default', () => {
    const { container } = render(<VideoPlayer video={video} active />)
    expect(scrim(container).textContent).toContain('@canh')
    expect(scrim(container).textContent).toContain('Tiêu đề video')
    expect(infoBtn(container).getAttribute('aria-pressed')).toBe('false')
  })

  it('hides the overlay on click, keeps the progress bar, and does not toggle playback', () => {
    const { container } = render(<VideoPlayer video={video} active />)
    const pause = HTMLMediaElement.prototype.pause
    pause.mockClear()

    fireEvent.click(infoBtn(container))

    expect(scrim(container)).toBeNull()
    expect(container.querySelector('.player-progress-track')).not.toBeNull()
    expect(infoBtn(container).getAttribute('aria-pressed')).toBe('true')
    expect(pause).not.toHaveBeenCalled()
    expect(localStorage.getItem(INFO_HIDDEN_KEY)).toBe('1')
  })

  it('stays hidden for the next video and after a reload, and shows again on a second click', () => {
    const { container, rerender } = render(<VideoPlayer video={video} active />)
    fireEvent.click(infoBtn(container))

    rerender(<VideoPlayer video={{ ...video, id: 2, title: 'Video 2' }} active />)
    expect(scrim(container)).toBeNull()

    const second = render(<VideoPlayer video={video} active />)
    expect(scrim(second.container)).toBeNull()

    fireEvent.click(infoBtn(second.container))
    expect(scrim(second.container).textContent).toContain('Tiêu đề video')
    expect(localStorage.getItem(INFO_HIDDEN_KEY)).toBe('0')
  })
})

describe('VideoPlayer info toggle, controlled by the swiper', () => {
  it('renders no eye button of its own and follows the infoHidden prop', () => {
    const { container, rerender } = render(<VideoPlayer video={video} active showInfoButton={false} infoHidden={false} />)
    expect(container.querySelector('.video-info-btn')).toBeNull()
    expect(screen.getByText('Tiêu đề video')).toBeInTheDocument()
    rerender(<VideoPlayer video={video} active showInfoButton={false} infoHidden />)
    expect(screen.queryByText('Tiêu đề video')).toBeNull()
  })
})
