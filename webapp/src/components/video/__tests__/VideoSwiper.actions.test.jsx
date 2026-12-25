import React from 'react'
import '../../../i18n/index.js'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import VideoSwiper from '../VideoSwiper.jsx'

vi.mock('../VideoPlayer.jsx', async () => {
  const { useEffect } = await import('react')
  // Reports the clip size like the real player does on loadedmetadata (video.w / video.h in the fixtures)
  function FakePlayer({ video, infoHidden, showInfoButton, onFrameSize }) {
    useEffect(() => {
      if (video?.w) onFrameSize?.({ id: video.id, width: video.w, height: video.h })
    }, [video, onFrameSize])
    return <div data-testid="player" data-info-hidden={String(infoHidden)} data-own-info-button={String(showInfoButton)}><video /></div>
  }
  return { default: FakePlayer }
})
vi.mock('../VoteButtons.jsx', () => ({ default: () => null }))
vi.mock('../../modals/SearchModal.jsx', () => ({ default: () => null }))
vi.mock('../../library/AddToCollectionModal.jsx', () => ({ default: () => null }))

const owner = 'me@example.com'
const videos = [{ id: 1, title: 'A', isPrivate: true, userShared: owner }, { id: 2, title: 'B' }]

describe('VideoSwiper action bar', () => {
  it('shows icon-only buttons with a tooltip and an accessible name', () => {
    render(<VideoSwiper videos={videos} currentUser={{ email: owner }} />)
    for (const name of ['Bình luận', 'Lưu', 'Chia sẻ', 'Xóa', 'Video trước', 'Video tiếp theo']) {
      const btn = screen.getByRole('button', { name })
      expect(btn).toHaveAttribute('title', name)
      expect(btn.querySelector('.label')).toBeNull()
      expect(btn.querySelector('.icon')).toHaveAttribute('aria-hidden', 'true')
    }
    expect(screen.queryByText('Bình luận')).toBeNull()
  })

  it('shows the story button only when the video has a story, and opens it in a dialog', () => {
    const { unmount } = render(<VideoSwiper videos={videos} currentUser={{ email: owner }} />)
    expect(screen.queryByRole('button', { name: 'Câu chuyện' })).toBeNull()
    unmount()

    render(<VideoSwiper videos={[{ id: 3, title: 'Mai Hoa', story: 'Dòng 1\n\nDòng 2' }]} />)
    const btn = screen.getByRole('button', { name: 'Câu chuyện' })
    expect(btn).toHaveAttribute('title', 'Câu chuyện')
    fireEvent.click(btn)
    const dialog = screen.getByRole('dialog', { name: 'Câu chuyện phía sau video' })
    expect(dialog).toHaveTextContent('Mai Hoa')
    expect(dialog.querySelector('.story-text').textContent).toBe('Dòng 1\n\nDòng 2')
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('while the story dialog is open, the wheel and arrow keys do not switch videos', () => {
    render(<VideoSwiper videos={[{ id: 3, title: 'Mai Hoa', story: 'x' }, { id: 4, title: 'Next' }]} />)
    const prevBtn = () => screen.getByRole('button', { name: 'Video trước' })
    fireEvent.click(screen.getByRole('button', { name: 'Câu chuyện' }))
    const body = screen.getByRole('dialog').querySelector('.story-text')

    const wheel = new WheelEvent('wheel', { deltaY: 120, bubbles: true, cancelable: true })
    body.dispatchEvent(wheel)
    fireEvent.keyDown(window, { key: 'ArrowDown' })

    expect(wheel.defaultPrevented).toBe(false) // the dialog scrolls natively
    expect(prevBtn()).toBeDisabled()           // still on the first video

    fireEvent.keyDown(window, { key: 'Escape' })
    fireEvent.keyDown(window, { key: 'ArrowDown' })
    expect(prevBtn()).toBeEnabled()            // navigation works again once it is closed
  })

  it('keeps the eye (info) button outside the sliding layer, like mute, and drives the player from there', () => {
    localStorage.removeItem('videoInfoHidden')
    const { container } = render(<VideoSwiper videos={videos} />)
    const eye = screen.getByRole('button', { name: 'Ẩn thông tin video' })
    expect(eye.closest('.video-card-inner')).toBeNull()
    expect(eye.closest('.video-card')).not.toBeNull()
    const player = screen.getByTestId('player')
    expect(player.dataset.ownInfoButton).toBe('false')
    expect(player.dataset.infoHidden).toBe('false')

    fireEvent.click(eye)
    expect(screen.getByRole('button', { name: 'Hiện thông tin video' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByTestId('player').dataset.infoHidden).toBe('true')
    expect(localStorage.getItem('videoInfoHidden')).toBe('1')
    expect(container.querySelectorAll('.video-card-inner .video-info-btn')).toHaveLength(0)
    localStorage.removeItem('videoInfoHidden')
  })

  it('shows the fullscreen button only for a landscape clip, outside the sliding layer', () => {
    const { unmount } = render(<VideoSwiper videos={[{ id: 5, title: 'Dọc', w: 720, h: 1280 }]} />)
    expect(screen.queryByRole('button', { name: 'Toàn màn hình' })).toBeNull()
    unmount()

    render(<VideoSwiper videos={[{ id: 6, title: 'Ngang', w: 1920, h: 1080 }]} />)
    const fs = screen.getByRole('button', { name: 'Toàn màn hình' })
    expect(fs.closest('.video-card-inner')).toBeNull()
    expect(fs.closest('.video-card')).not.toBeNull()
  })

  it('puts the card in fullscreen, then exits from the same button', async () => {
    const { container } = render(<VideoSwiper videos={[{ id: 6, title: 'Ngang', w: 1920, h: 1080 }]} />)
    const card = container.querySelector('.video-card')
    card.requestFullscreen = vi.fn(() => Promise.resolve())
    document.exitFullscreen = vi.fn(() => Promise.resolve())

    fireEvent.click(screen.getByRole('button', { name: 'Toàn màn hình' }))
    await waitFor(() => expect(card.requestFullscreen).toHaveBeenCalled())

    Object.defineProperty(document, 'fullscreenElement', { configurable: true, get: () => card })
    fireEvent(document, new Event('fullscreenchange'))
    const exit = await screen.findByRole('button', { name: 'Thoát toàn màn hình' })
    fireEvent.click(exit)
    await waitFor(() => expect(document.exitFullscreen).toHaveBeenCalled())

    Object.defineProperty(document, 'fullscreenElement', { configurable: true, get: () => null })
    fireEvent(document, new Event('fullscreenchange'))
    expect(await screen.findByRole('button', { name: 'Toàn màn hình' })).toBeInTheDocument()
    delete document.fullscreenElement
    delete document.exitFullscreen
  })
})
