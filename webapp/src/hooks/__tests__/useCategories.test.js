import { describe, it, expect } from 'vitest'
import { categoryName } from '../useCategories.js'

describe('categoryName', () => {
  const c = { nameVi: 'Âm nhạc', nameEn: 'Music' }
  it('uses the Vietnamese name for vi locales and English otherwise', () => {
    expect(categoryName(c, 'vi')).toBe('Âm nhạc')
    expect(categoryName(c, 'vi-VN')).toBe('Âm nhạc')
    expect(categoryName(c, 'en')).toBe('Music')
    expect(categoryName(c, undefined)).toBe('Music')
    expect(categoryName(null, 'vi')).toBe('')
  })
})
