import React from 'react'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import VideoEditModal from '../VideoEditModal.jsx'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

const video = { id: 4, title: 'Old title', description: 'Old desc' }

function setup(props = {}) {
  const onSave = vi.fn()
  const onCancel = vi.fn()
  render(<VideoEditModal video={video} onSave={onSave} onCancel={onCancel} {...props} />)
  return {
    onSave,
    onCancel,
    title: screen.getByLabelText('Tiêu đề'),
    desc: screen.getByLabelText('Mô tả'),
    save: screen.getByRole('button', { name: 'Lưu' }),
  }
}

describe('VideoEditModal', () => {
  it('opens with the current values and Save disabled while nothing changed', () => {
    const { title, desc, save } = setup()
    expect(title).toHaveValue('Old title')
    expect(desc).toHaveValue('Old desc')
    expect(save).toBeDisabled()
  })

  it('disables Save when the title is blank', () => {
    const { title, save } = setup()
    fireEvent.change(title, { target: { value: '   ' } })
    expect(save).toBeDisabled()
  })

  it('disables Save and inputs limits while pending', () => {
    const { title, save } = setup({ pending: true })
    fireEvent.change(title, { target: { value: 'New' } })
    expect(save).toBeDisabled()
  })

  it('sends trimmed values on save', () => {
    const { title, desc, save, onSave } = setup()
    fireEvent.change(title, { target: { value: '  New title  ' } })
    fireEvent.change(desc, { target: { value: '  ' } })
    expect(save).not.toBeDisabled()
    fireEvent.click(save)
    expect(onSave).toHaveBeenCalledWith({ title: 'New title', description: '', story: '' })
  })

  it('caps the inputs at 200 and 2000 characters', () => {
    const { title, desc } = setup()
    expect(title).toHaveAttribute('maxLength', '200')
    expect(desc).toHaveAttribute('maxLength', '2000')
  })

  it('closes on Esc and on the backdrop, but not while pending', () => {
    const first = setup()
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(first.onCancel).toHaveBeenCalledTimes(1)
    fireEvent.click(screen.getByRole('dialog').parentElement)
    expect(first.onCancel).toHaveBeenCalledTimes(2)
  })

  it('ignores Esc while pending', () => {
    const { onCancel } = setup({ pending: true })
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(onCancel).not.toHaveBeenCalled()
  })

  it('says an empty description stays empty (no generated poem)', () => {
    setup()
    expect(screen.getByText(/Để trống nếu không cần mô tả/)).toBeInTheDocument()
    expect(screen.queryByText(/tác vụ định kỳ/)).toBeNull()
  })

  it('shows the server error', () => {
    setup({ error: 'Title is required' })
    expect(screen.getByRole('alert')).toHaveTextContent('Title is required')
  })

  it('edits the story: keeps inner line breaks, trims the ends, shows the length, caps at 5000', () => {
    const onSave = vi.fn()
    render(<VideoEditModal video={{ ...video, story: 'Old story' }} onSave={onSave} onCancel={vi.fn()} />)
    const story = screen.getByLabelText('Câu chuyện (hoàn cảnh sáng tác)')
    expect(story).toHaveValue('Old story')
    expect(story).toHaveAttribute('maxLength', '5000')
    expect(screen.getByRole('button', { name: 'Lưu' })).toBeDisabled()

    fireEvent.change(story, { target: { value: '\n Dòng 1\n\nDòng 2 \n' } })
    expect(screen.getByText(/18\/5000 ký tự/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Lưu' }))
    expect(onSave).toHaveBeenCalledWith({ title: 'Old title', description: 'Old desc', story: 'Dòng 1\n\nDòng 2' })
  })
})

describe('modal layout (CSS)', () => {
  // jsdom does no layout: check the rule that keeps Save/Cancel on screen when the form is taller than the modal
  const css = readFileSync(resolve(__dirname, '../../../styles/index.css'), 'utf8')

  it('makes a form inside .app-modal a shrinkable flex column, so the body scrolls and the footer stays', () => {
    const rule = css.match(/\.app-modal > form\s*\{([^}]*)\}/)?.[1] ?? ''
    expect(rule).toMatch(/display:\s*flex/)
    expect(rule).toMatch(/flex-direction:\s*column/)
    expect(rule).toMatch(/min-height:\s*0/)
    expect(rule).toMatch(/flex:\s*1/)
  })
})
