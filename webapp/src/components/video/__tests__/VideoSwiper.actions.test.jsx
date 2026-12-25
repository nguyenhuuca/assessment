import React from 'react'
import '../../../i18n/index.js'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import VideoSwiper from '../VideoSwiper.jsx'

vi.mock('../VideoPlayer.jsx', () => ({ default: () => <div data-testid="player" /> }))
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
})
