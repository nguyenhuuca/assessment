import React from 'react'
import '../../../i18n/index.js'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AdminCategoriesTab from '../AdminCategoriesTab.jsx'
import * as adminApi from '../../../api/admin.js'

vi.mock('../../../api/admin.js', () => ({
  getCategories: vi.fn(),
  createCategory: vi.fn(),
  updateCategory: vi.fn(),
  deleteCategory: vi.fn(),
}))

const CATEGORIES = [
  { id: 1, slug: 'funny', nameVi: 'Hài hước', nameEn: 'Funny', icon: 'mood', sortOrder: 10, active: true, videoCount: 4 },
  { id: 2, slug: 'old', nameVi: 'Cũ', nameEn: 'Old', icon: 'history', sortOrder: 20, active: false, videoCount: 0 },
]

function renderTab() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={qc}><AdminCategoriesTab /></QueryClientProvider>)
}

beforeEach(() => {
  vi.clearAllMocks()
  adminApi.getCategories.mockResolvedValue({ data: CATEGORIES })
  adminApi.createCategory.mockResolvedValue({ data: {} })
  adminApi.updateCategory.mockResolvedValue({ data: {} })
  adminApi.deleteCategory.mockResolvedValue({ data: 4 })
})

describe('AdminCategoriesTab (ADR-0048)', () => {
  it('lists categories with slug, names, state and video count', async () => {
    renderTab()
    const row = (await screen.findByText('Hài hước')).closest('tr')
    expect(within(row).getByText('funny')).toBeInTheDocument()
    expect(within(row).getByText('Funny')).toBeInTheDocument()
    expect(within(row).getByText('4')).toBeInTheDocument()
    expect(within(row).getByText('đang hiện')).toBeInTheDocument()
    const hidden = screen.getByText('Cũ').closest('tr')
    expect(hidden).toHaveClass('is-hidden')
    expect(within(hidden).getByText('đang ẩn')).toBeInTheDocument()
  })

  it('shows an empty state', async () => {
    adminApi.getCategories.mockResolvedValue({ data: [] })
    renderTab()
    expect(await screen.findByText('Chưa có danh mục nào')).toBeInTheDocument()
  })

  it('creates a category; Save stays disabled until the slug, names and icon are valid', async () => {
    renderTab()
    await screen.findByText('Hài hước')
    fireEvent.click(screen.getByRole('button', { name: /Thêm danh mục/ }))
    const dialog = await screen.findByRole('dialog')
    const save = within(dialog).getByRole('button', { name: 'Lưu' })
    expect(save).toBeDisabled()

    fireEvent.change(within(dialog).getByLabelText('Mã (slug)'), { target: { value: 'Bad Slug' } })
    fireEvent.change(within(dialog).getByLabelText('Tên tiếng Việt'), { target: { value: ' Âm nhạc ' } })
    fireEvent.change(within(dialog).getByLabelText('Tên tiếng Anh'), { target: { value: 'Music' } })
    expect(save).toBeDisabled()
    fireEvent.change(within(dialog).getByLabelText('Mã (slug)'), { target: { value: 'music' } })
    fireEvent.change(within(dialog).getByLabelText('Icon'), { target: { value: 'music_note' } })
    fireEvent.change(within(dialog).getByLabelText('Thứ tự'), { target: { value: '30' } })
    expect(save).toBeEnabled()
    fireEvent.click(save)

    await waitFor(() => expect(adminApi.createCategory).toHaveBeenCalledWith({
      slug: 'music', nameVi: 'Âm nhạc', nameEn: 'Music', icon: 'music_note', sortOrder: 30, active: true,
    }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('edits a category without changing its slug, and can hide it', async () => {
    renderTab()
    await screen.findByText('Hài hước')
    fireEvent.click(screen.getByRole('button', { name: 'Sửa danh mục Hài hước' }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByLabelText('Mã (slug)')).toBeDisabled()
    fireEvent.change(within(dialog).getByLabelText('Tên tiếng Anh'), { target: { value: 'Comedy' } })
    fireEvent.click(within(dialog).getByLabelText('Hiện trên trang Khám phá'))
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu' }))

    await waitFor(() => expect(adminApi.updateCategory).toHaveBeenCalledWith(1, {
      slug: 'funny', nameVi: 'Hài hước', nameEn: 'Comedy', icon: 'mood', sortOrder: 10, active: false,
    }))
  })

  it('shows the server error in the modal and keeps it open', async () => {
    adminApi.createCategory.mockRejectedValue(new Error('Category slug already exists: funny'))
    renderTab()
    await screen.findByText('Hài hước')
    fireEvent.click(screen.getByRole('button', { name: /Thêm danh mục/ }))
    const dialog = await screen.findByRole('dialog')
    fireEvent.change(within(dialog).getByLabelText('Mã (slug)'), { target: { value: 'funny' } })
    fireEvent.change(within(dialog).getByLabelText('Tên tiếng Việt'), { target: { value: 'A' } })
    fireEvent.change(within(dialog).getByLabelText('Tên tiếng Anh'), { target: { value: 'B' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Category slug already exists: funny')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Hủy' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('deletes after a confirm that says how many videos become uncategorized', async () => {
    renderTab()
    await screen.findByText('Hài hước')
    fireEvent.click(screen.getByRole('button', { name: 'Xoá danh mục Hài hước' }))
    const confirm = await screen.findByRole('dialog')
    expect(confirm).toHaveTextContent('4 video')
    fireEvent.click(within(confirm).getByRole('button', { name: 'Xoá' }))
    await waitFor(() => expect(adminApi.deleteCategory).toHaveBeenCalledWith(1))
  })
})
