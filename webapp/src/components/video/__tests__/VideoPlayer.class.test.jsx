import React from 'react'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render as rtlRender } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import VideoPlayer from '../VideoPlayer.jsx'
import { videoFit } from '../../../utils/videoModel.js'
import { fireEvent } from '@testing-library/react'

vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ isLoggedIn: false }) }))
vi.mock('../../../api/watchHistory.js', () => ({ watchHistoryApi: { progress: vi.fn(), summary: vi.fn() } }))
vi.mock('../../../api/views.js', () => ({
  viewsApi: { record: vi.fn(() => Promise.resolve(null)) },
}))

function render(ui) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return rtlRender(<QueryClientProvider client={client}>{ui}</QueryClientProvider>)
}

beforeEach(() => {
  vi.spyOn(HTMLMediaElement.prototype, 'play').mockImplementation(() => Promise.resolve())
  vi.spyOn(HTMLMediaElement.prototype, 'pause').mockImplementation(() => {})
})

describe('VideoPlayer root element', () => {
  it('has the video-player class so the mobile CSS can square its corners', () => {
    const { container } = render(
      <VideoPlayer video={{ id: 1, src: 'https://x/stream/a', title: 't' }} active />,
    )
    expect(container.firstChild).toHaveClass('video-player')
  })

  it('letterboxes the video (contain) until its frame size is known', () => {
    const { container } = render(
      <VideoPlayer video={{ id: 1, src: 'https://x/stream/a', title: 't' }} active />,
    )
    expect(container.querySelector('video').style.objectFit).toBe('contain')
  })

  it('fills the frame (cover) for a 9:16 clip once loaded, keeps contain for a landscape one', () => {
    const { container, rerender } = render(
      <VideoPlayer video={{ id: 1, src: 'https://x/stream/a', title: 't' }} active />,
    )
    const v = container.querySelector('video')
    Object.defineProperty(v, 'videoWidth', { configurable: true, get: () => 720 })
    Object.defineProperty(v, 'videoHeight', { configurable: true, get: () => 1280 })
    fireEvent.loadedMetadata(v)
    expect(v.style.objectFit).toBe('cover')

    // next video: back to contain until its own size is known, then contain for 16:9
    rerender(<QueryClientProvider client={new QueryClient()}><VideoPlayer video={{ id: 2, src: 'https://x/stream/b', title: 'u' }} active /></QueryClientProvider>)
    const v2 = container.querySelector('video')
    expect(v2.style.objectFit).toBe('contain')
    Object.defineProperty(v2, 'videoWidth', { configurable: true, get: () => 1920 })
    Object.defineProperty(v2, 'videoHeight', { configurable: true, get: () => 1080 })
    fireEvent.loadedMetadata(v2)
    expect(v2.style.objectFit).toBe('contain')
  })
})

describe('videoFit', () => {
  it('covers portrait clips near 9:16 and letterboxes the rest', () => {
    expect(videoFit(720, 1280)).toBe('cover')   // 9:16
    expect(videoFit(1080, 2160)).toBe('cover')  // 1:2
    expect(videoFit(1080, 1728)).toBe('cover')  // 0.625
    expect(videoFit(1080, 1440)).toBe('contain') // 3:4 would lose too much
    expect(videoFit(1920, 1080)).toBe('contain') // landscape
    expect(videoFit(0, 0)).toBe('contain')
  })
})
