import { describe, it, expect, vi, afterEach } from 'vitest'
import { enterFullscreen, exitFullscreen, fullscreenElement } from '../fullscreen.js'

// jsdom has no screen.orientation
const setOrientation = value => Object.defineProperty(screen, 'orientation', { configurable: true, value })

afterEach(() => {
  vi.restoreAllMocks()
  delete screen.orientation
  delete document.fullscreenElement
  delete document.exitFullscreen
})

describe('fullscreen', () => {
  it('uses element fullscreen and locks a phone to landscape when the browser has it', async () => {
    const container = { requestFullscreen: vi.fn(() => Promise.resolve()) }
    const lock = vi.fn(() => Promise.resolve())
    setOrientation({ lock, unlock: vi.fn() })

    expect(await enterFullscreen(container, {})).toBe('element')
    expect(container.requestFullscreen).toHaveBeenCalledWith({ navigationUI: 'hide' })
    expect(lock).toHaveBeenCalledWith('landscape')
  })

  it('still enters fullscreen when the orientation lock is refused (desktop)', async () => {
    const container = { requestFullscreen: vi.fn(() => Promise.resolve()) }
    setOrientation({ lock: vi.fn(() => Promise.reject(new Error('NotSupported'))) })

    expect(await enterFullscreen(container, {})).toBe('element')
  })

  it('falls back to the native iOS player when there is no element fullscreen (iPhone)', async () => {
    const video = { webkitEnterFullscreen: vi.fn() }
    expect(await enterFullscreen({}, video)).toBe('native')
    expect(video.webkitEnterFullscreen).toHaveBeenCalled()
    expect(await enterFullscreen({}, {})).toBeNull()
  })

  it('exits fullscreen and unlocks the orientation; only unlocks when nothing is fullscreen', async () => {
    const unlock = vi.fn()
    setOrientation({ unlock })
    document.exitFullscreen = vi.fn(() => Promise.resolve())

    await exitFullscreen()
    expect(unlock).toHaveBeenCalledTimes(1)
    expect(document.exitFullscreen).not.toHaveBeenCalled()

    const el = document.createElement('div')
    Object.defineProperty(document, 'fullscreenElement', { configurable: true, get: () => el })
    expect(fullscreenElement()).toBe(el)
    await exitFullscreen()
    expect(document.exitFullscreen).toHaveBeenCalledTimes(1)
  })
})
