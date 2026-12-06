import { describe, it, expect } from 'vitest'
import { paymentErrorKey } from '../paymentErrors.js'
import vi from '../../i18n/locales/vi/payments.json'
import en from '../../i18n/locales/en/payments.json'

describe('paymentErrorKey', () => {
  it('maps a busy server to its own message in both languages', () => {
    expect(paymentErrorKey({ code: 'SERVER_BUSY' })).toBe('errors.serverBusy')
    expect(vi.errors.serverBusy).toBeTruthy()
    expect(en.errors.serverBusy).toBeTruthy()
  })

  it('falls back to the generic message for unknown codes', () => {
    expect(paymentErrorKey({ code: 'X' })).toBe('errors.generic')
    expect(paymentErrorKey(undefined)).toBe('errors.generic')
  })
})
