import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor, act } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AiChatPanel from '../AiChatPanel.jsx'
import { aiChatApi } from '../../../api/aiChat.js'

let auth
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => auth }))
vi.mock('../../video/WatchedBadge.jsx', () => ({ default: () => null }))
vi.mock('../../../api/aiChat.js', () => ({
  aiChatApi: { send: vi.fn(), quota: vi.fn(), opened: vi.fn() },
}))

const ev = (event, obj) => ({ event, data: JSON.stringify(obj) })
const video = { id: 48, title: 'Funny cat', viewCount: 10, fileId: 'f1' }

function renderPanel() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const onClose = vi.fn()
  const onOpenVideo = vi.fn()
  const utils = render(
    <QueryClientProvider client={client}>
      <AiChatPanel onClose={onClose} onOpenVideo={onOpenVideo} />
    </QueryClientProvider>,
  )
  return { ...utils, onClose, onOpenVideo }
}

/** Queues one send() driven by the test. */
function controlledSend() {
  const h = {}
  aiChatApi.send.mockImplementationOnce((_req, opts) => new Promise((resolve, reject) => {
    h.emit = (e) => act(() => opts.onEvent(e))
    h.finish = () => act(async () => resolve())
    h.fail = (err) => act(async () => reject(err))
    h.signal = opts.signal
  }))
  return h
}

const input = () => screen.getByRole('textbox')
function typeAndEnter(value) {
  fireEvent.change(input(), { target: { value } })
  fireEvent.keyDown(input(), { key: 'Enter' })
}

beforeEach(() => {
  vi.clearAllMocks()
  auth = { isLoggedIn: true, user: { email: 'a@x.com' } }
  aiChatApi.quota.mockResolvedValue({ data: { enabled: true, exempt: false, remaining: 17 } })
  aiChatApi.opened.mockResolvedValue(null)
})

describe('AiChatPanel', () => {
  it('shows starters when empty and the remaining quota line', async () => {
    const { container } = renderPanel()
    expect(screen.getByRole('complementary', { name: 'Trợ lý video' })).toBeInTheDocument()
    // docked without a backdrop: nothing covers the page
    expect(document.querySelector('.app-modal-backdrop')).toBeNull()
    expect(container.ownerDocument.querySelectorAll('.aichat-starter')).toHaveLength(3)
    expect(await screen.findByText(/17/)).toBeInTheDocument()
  })

  it('shows the unlimited line for exempt users', async () => {
    aiChatApi.quota.mockResolvedValue({ data: { enabled: true, exempt: true, remaining: 0 } })
    renderPanel()
    expect(await screen.findByText('Không giới hạn lượt')).toBeInTheDocument()
  })

  it('streams text, then renders cards; text stays plain', async () => {
    const h = controlledSend()
    renderPanel()
    typeAndEnter('cats')
    expect(aiChatApi.send).toHaveBeenCalledTimes(1)
    expect(aiChatApi.send.mock.calls[0][0]).toEqual({ message: 'cats', history: [] })
    expect(input()).toBeDisabled()
    await h.emit(ev('delta', { text: '<b>Try</b> ' }))
    await h.emit(ev('delta', { text: 'this' }))
    expect(screen.getByText('<b>Try</b> this')).toBeInTheDocument()
    expect(document.querySelector('.aichat-bubble b')).toBeNull()
    await h.emit(ev('videos', { items: [video] }))
    expect(screen.getByRole('button', { name: /Funny cat/ })).toBeInTheDocument()
    await h.finish()
    await waitFor(() => expect(input()).not.toBeDisabled())
  })

  it('Shift+Enter does not send', () => {
    renderPanel()
    fireEvent.change(input(), { target: { value: 'hi' } })
    fireEvent.keyDown(input(), { key: 'Enter', shiftKey: true })
    expect(aiChatApi.send).not.toHaveBeenCalled()
  })

  it('a starter prompt sends it', () => {
    controlledSend()
    renderPanel()
    fireEvent.click(document.querySelector('.aichat-starter'))
    expect(aiChatApi.send).toHaveBeenCalledTimes(1)
  })

  it('card click reports opened, then hands the video to the shell', async () => {
    const h = controlledSend()
    const { onOpenVideo } = renderPanel()
    typeAndEnter('cats')
    await h.emit(ev('videos', { items: [video] }))
    await h.finish()
    fireEvent.click(screen.getByRole('button', { name: /Funny cat/ }))
    expect(aiChatApi.opened).toHaveBeenCalledWith(48)
    expect(onOpenVideo).toHaveBeenCalledWith(expect.objectContaining({ id: 48 }))
  })

  it.each([
    ['error.aiChat.dailyLimit', 429],
    ['error.aiChat.busy', 409],
    ['error.aiChat.upstream', 502],
    ['error.aiChat.disabled', 503],
    ['error.aiChat.messageInvalid', 400],
    ['error.aiChat.notEnabled', 403],
    ['error.auth.required', 401],
    ['error.aiChat.timeout', 504],
    ['unknown', 429],
    ['unknown', 500],
  ])('renders a translated error banner for %s (%i)', async (code, status) => {
    const h = controlledSend()
    renderPanel()
    typeAndEnter('hi')
    await h.fail({ code, status })
    const alert = await screen.findByRole('alert')
    expect(alert.textContent.length).toBeGreaterThan(5)
    expect(alert.textContent).not.toMatch(/errors\./)
  })

  it('an SSE error event renders its banner', async () => {
    const h = controlledSend()
    renderPanel()
    typeAndEnter('hi')
    await h.emit(ev('error', { code: 'error.aiChat.timeout' }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()
  })

  it('New chat clears the conversation and aborts the stream', async () => {
    const h = controlledSend()
    renderPanel()
    typeAndEnter('hi')
    await h.emit(ev('delta', { text: 'partial' }))
    fireEvent.click(screen.getByRole('button', { name: 'Cuộc trò chuyện mới' }))
    expect(h.signal.aborted).toBe(true)
    expect(screen.queryByText('partial')).toBeNull()
    expect(input()).not.toBeDisabled()
  })

  it('X and Escape call onClose; unmounting aborts the stream', () => {
    const h = controlledSend()
    const { unmount, onClose } = renderPanel()
    typeAndEnter('hi')
    fireEvent.click(screen.getByRole('button', { name: 'Đóng' }))
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(onClose).toHaveBeenCalledTimes(2)
    unmount()
    expect(h.signal.aborted).toBe(true)
  })
})
