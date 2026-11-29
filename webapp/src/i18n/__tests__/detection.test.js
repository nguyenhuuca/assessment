import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

async function freshI18n(navLang, stored) {
  vi.resetModules()
  localStorage.clear()
  if (stored) localStorage.setItem('lang', stored)
  vi.spyOn(window.navigator, 'languages', 'get').mockReturnValue([navLang])
  vi.spyOn(window.navigator, 'language', 'get').mockReturnValue(navLang)
  return (await import('../index.js')).default
}

describe('language detection', () => {
  beforeEach(() => vi.restoreAllMocks())
  afterEach(() => vi.restoreAllMocks())

  it('defaults to Vietnamese whatever the browser language', async () => {
    for (const nav of ['vi-VN', 'en-US', 'fr-FR']) {
      const i18n = await freshI18n(nav)
      expect(i18n.resolvedLanguage).toBe('vi')
      expect(i18n.t('logout')).toBe('Đăng xuất')
      expect(document.documentElement.lang).toBe('vi')
    }
  })

  it('a saved English choice is kept', async () => {
    const i18n = await freshI18n('vi-VN', 'en')
    expect(i18n.resolvedLanguage).toBe('en')
    expect(i18n.t('logout')).toBe('Log out')
  })

  it('stored localStorage language wins over navigator', async () => {
    const i18n = await freshI18n('en-US', 'vi')
    expect(i18n.resolvedLanguage).toBe('vi')
  })
})
