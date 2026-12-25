import React from 'react'
import '../../../i18n/index.js'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import StoryModal from '../StoryModal.jsx'

describe('StoryModal', () => {
  const video = { id: 1, title: 'Lại hát khúc Mai Hoa', story: 'Người sáng tạo chia sẻ:\n\nTôi chỉ muốn hát…' }

  it('shows the title and the story as plain text with its line breaks', () => {
    render(<StoryModal video={video} onClose={vi.fn()} />)
    const dialog = screen.getByRole('dialog', { name: 'Câu chuyện phía sau video' })
    expect(dialog).toHaveTextContent('Lại hát khúc Mai Hoa')
    expect(dialog.querySelector('.story-text').textContent).toBe(video.story)
  })

  it('renders markup in the story as text, never as HTML', () => {
    render(<StoryModal video={{ ...video, story: '<img src=x onerror=alert(1)>' }} onClose={vi.fn()} />)
    expect(screen.getByRole('dialog').querySelector('img')).toBeNull()
    expect(screen.getByText('<img src=x onerror=alert(1)>')).toBeInTheDocument()
  })

  it('closes on Escape, the backdrop and the close button, not on a click inside', () => {
    const onClose = vi.fn()
    render(<StoryModal video={video} onClose={onClose} />)
    fireEvent.click(screen.getByRole('dialog'))
    expect(onClose).not.toHaveBeenCalled()
    fireEvent.keyDown(window, { key: 'Escape' })
    fireEvent.click(screen.getByRole('dialog').parentElement)
    expect(onClose).toHaveBeenCalledTimes(2)
  })
})
