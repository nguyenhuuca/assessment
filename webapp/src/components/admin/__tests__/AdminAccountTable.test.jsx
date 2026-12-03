import React from 'react'
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render, screen, fireEvent, waitFor, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AdminAccountTable from '../AdminAccountTable.jsx'
import * as adminApi from '../../../api/admin.js'

vi.mock('../../../api/admin.js', () => ({
  getAccounts: vi.fn(),
  updateAccountRole: vi.fn(),
  updateAccountPermissions: vi.fn(),
  deleteAccount: vi.fn(),
  disableAccountMfa: vi.fn(),
  bulkAccounts: vi.fn(),
}))
const viewer = vi.hoisted(() => ({ role: 'SUPER_ADMIN' }))
vi.mock('../../../hooks/useAuth.js', () => ({ useAuth: () => ({ user: { email: 'boss@x.com', role: viewer.role } }) }))

const account = (o) => ({ id: 1, email: 'a@x.com', role: 'USER', mfaEnabled: false, permissions: 0, createdAt: null, ...o })

function renderTable(accounts) {
  adminApi.getAccounts.mockResolvedValue({ data: { content: accounts, totalPages: 1, totalElements: accounts.length } })
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={qc}><AdminAccountTable /></QueryClientProvider>)
}

const chips = async (email) => within(await screen.findByRole('group', { name: new RegExp(`^(?!AUTOPILOT).*${email}`) })).getAllByRole('button')

const roleSelect = (email) => screen.findByRole('combobox', { name: new RegExp(email) })

beforeEach(() => {
  vi.clearAllMocks()
  viewer.role = 'SUPER_ADMIN'
  adminApi.updateAccountPermissions.mockResolvedValue({})
})

describe('AdminAccountTable permissions column', () => {
  it('shows one chip per bit, pressed when the bit is set', async () => {
    renderTable([account({ email: 'admin@x.com', role: 'ADMIN', permissions: 17 })])
    const buttons = await chips('admin@x.com')
    expect(buttons.map(b => [b.textContent, b.getAttribute('aria-pressed')])).toEqual([
      ['READ', 'true'], ['WRITE', 'false'], ['EXEC', 'false'], ['DELETE', 'false'], ['ADMIN', 'true'],
    ])
  })

  it('toggling a chip sends the new mask', async () => {
    renderTable([account({ id: 9, email: 'admin@x.com', role: 'ADMIN', permissions: 1 })])
    const admin = (await chips('admin@x.com')).find(b => b.textContent === 'ADMIN')
    fireEvent.click(admin)
    await waitFor(() => expect(adminApi.updateAccountPermissions).toHaveBeenCalledWith(9, 17))
  })

  it('locks your own row', async () => {
    renderTable([account({ email: 'boss@x.com', role: 'SUPER_ADMIN', permissions: 31 })])
    for (const b of await chips('boss@x.com')) expect(b).toBeDisabled()
  })
})

describe('AdminAccountTable disable MFA', () => {
  const mfaBtn = (email) => screen.queryByRole('button', { name: new RegExp(`${email}$`) })
  const findMfaBtn = (email) => screen.findByRole('button', { name: new RegExp(`${email}$`) })

  it('shows for a SUPER_ADMIN on an MFA-on, lower-rank, non-self row and the table keeps its actions reachable', async () => {
    renderTable([account({ id: 3, email: 'u@x.com', role: 'USER', mfaEnabled: true })])
    expect(await findMfaBtn('u@x.com')).toBeInTheDocument()
    expect(screen.getByRole('table')).toHaveClass('sticky-actions')
  })

  it('is hidden for an ADMIN viewer, an MFA-off row, yourself and an outranking row', async () => {
    renderTable([
      account({ id: 1, email: 'off@x.com', role: 'USER', mfaEnabled: false }),
      account({ id: 2, email: 'boss@x.com', role: 'SUPER_ADMIN', mfaEnabled: true }),
      account({ id: 3, email: 'other-super@x.com', role: 'SUPER_ADMIN', mfaEnabled: true }),
    ])
    await screen.findByText('off@x.com')
    expect(screen.queryAllByRole('button', { name: /MFA/ })).toHaveLength(0)
  })

  it('is hidden for an ADMIN viewer', async () => {
    viewer.role = 'ADMIN'
    renderTable([account({ id: 3, email: 'u@x.com', role: 'USER', mfaEnabled: true })])
    await screen.findByText('u@x.com')
    expect(mfaBtn('u@x.com')).not.toBeInTheDocument()
  })

  it('calls the API only after the danger dialog is confirmed', async () => {
    adminApi.disableAccountMfa.mockResolvedValue({})
    renderTable([account({ id: 3, email: 'u@x.com', role: 'USER', mfaEnabled: true })])
    fireEvent.click(await findMfaBtn('u@x.com'))
    const dialog = await screen.findByRole('dialog')
    expect(adminApi.disableAccountMfa).not.toHaveBeenCalled()
    fireEvent.click(within(dialog).getAllByRole('button').find(b => b.classList.contains('danger')))
    await waitFor(() => expect(adminApi.disableAccountMfa).toHaveBeenCalledWith(3))
  })

  it('shows the server message in an alert when the call fails', async () => {
    adminApi.disableAccountMfa.mockRejectedValue(new Error('MFA is not enabled for this account'))
    renderTable([account({ id: 3, email: 'u@x.com', role: 'USER', mfaEnabled: true })])
    fireEvent.click(await findMfaBtn('u@x.com'))
    const dialog = await screen.findByRole('dialog')
    fireEvent.click(within(dialog).getAllByRole('button').find(b => b.classList.contains('danger')))
    expect(await screen.findByRole('alert')).toHaveTextContent('MFA is not enabled for this account')
  })
})

describe('AdminAccountTable role change', () => {
  beforeEach(() => adminApi.updateAccountRole.mockResolvedValue({}))

  const openPromote = async () => {
    renderTable([account({ id: 5, email: 'u@x.com', role: 'USER' })])
    fireEvent.change(await roleSelect('u@x.com'), { target: { value: 'ADMIN' } })
    return screen.findByRole('dialog')
  }

  it('promote lists what an admin can do and calls the API only after Confirm', async () => {
    const dialog = await openPromote()
    expect(within(dialog).getByText(/u@x.com/)).toBeInTheDocument()
    expect(within(dialog).getAllByRole('listitem')).toHaveLength(5)
    expect(adminApi.updateAccountRole).not.toHaveBeenCalled()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Cấp ADMIN' }))
    await waitFor(() => expect(adminApi.updateAccountRole).toHaveBeenCalledTimes(1))
    expect(adminApi.updateAccountRole).toHaveBeenCalledWith(5, 'ADMIN')
  })

  it('Cancel makes no API call', async () => {
    const dialog = await openPromote()
    fireEvent.click(within(dialog).getAllByRole('button').find(b => b.classList.contains('secondary')))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(adminApi.updateAccountRole).not.toHaveBeenCalled()
  })

  it('Escape makes no API call', async () => {
    await openPromote()
    fireEvent.keyDown(window, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(adminApi.updateAccountRole).not.toHaveBeenCalled()
  })

  it('demote has no dialog', async () => {
    renderTable([account({ id: 6, email: 'a@x.com', role: 'ADMIN' })])
    fireEvent.change(await roleSelect('a@x.com'), { target: { value: 'USER' } })
    await waitFor(() => expect(adminApi.updateAccountRole).toHaveBeenCalledWith(6, 'USER'))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('SUPER_ADMIN select offers USER / CONTRIBUTOR / ADMIN; CONTRIBUTOR needs no dialog', async () => {
    renderTable([account({ id: 7, email: 'u@x.com', role: 'USER' })])
    const select = await roleSelect('u@x.com')
    expect(Array.from(select.options).map(o => o.value)).toEqual(['USER', 'CONTRIBUTOR', 'ADMIN'])
    fireEvent.change(select, { target: { value: 'CONTRIBUTOR' } })
    await waitFor(() => expect(adminApi.updateAccountRole).toHaveBeenCalledWith(7, 'CONTRIBUTOR'))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('an ADMIN viewer toggles USER to CONTRIBUTOR and back, with no select', async () => {
    viewer.role = 'ADMIN'
    renderTable([account({ id: 8, email: 'u@x.com', role: 'USER' }), account({ id: 9, email: 'c@x.com', role: 'CONTRIBUTOR' })])
    fireEvent.click(await screen.findByTitle('Nâng lên CONTRIBUTOR'))
    await waitFor(() => expect(adminApi.updateAccountRole).toHaveBeenCalledWith(8, 'CONTRIBUTOR'))
    fireEvent.click(screen.getByTitle('Hạ xuống USER'))
    await waitFor(() => expect(adminApi.updateAccountRole).toHaveBeenCalledWith(9, 'USER'))
    expect(screen.queryByRole('combobox')).toBeNull()
    expect(adminApi.updateAccountRole).not.toHaveBeenCalledWith(expect.anything(), 'ADMIN')
  })

  it('an ADMIN viewer cannot touch another ADMIN row', async () => {
    viewer.role = 'ADMIN'
    renderTable([account({ id: 3, email: 'adm@x.com', role: 'ADMIN' })])
    const locked = (await screen.findAllByTitle('Chỉ quản lý được tài khoản có vai trò thấp hơn')).find(el => el.classList.contains('admin-action-btn') && !el.classList.contains('danger'))
    expect(locked).toBeDisabled()
  })

  it('shows the CONTRIBUTOR badge', async () => {
    renderTable([account({ email: 'c@x.com', role: 'CONTRIBUTOR' })])
    const badge = await screen.findByText('CONTRIBUTOR', { selector: 'span.admin-badge' })
    expect(badge).toHaveClass('admin-badge-contributor')
  })
})

describe('AdminAccountTable autopilot toggles', () => {
  const autopilot = async (email) => within(await screen.findByRole('group', { name: new RegExp(`AUTOPILOT ${email}`) })).getAllByRole('button')

  it('SUPER_ADMIN sees two toggles on a CONTRIBUTOR row reflecting bits 32/64', async () => {
    renderTable([account({ email: 'c@x.com', role: 'CONTRIBUTOR', permissions: 33 })])
    const buttons = await autopilot('c@x.com')
    expect(buttons.map(b => [b.textContent, b.getAttribute('aria-pressed')])).toEqual([['Auto-merge', 'true'], ['Full auto', 'false']])
  })

  it('toggling sends the new mask', async () => {
    renderTable([account({ id: 4, email: 'c@x.com', role: 'CONTRIBUTOR', permissions: 1 })])
    const [autoMerge, full] = await autopilot('c@x.com')
    fireEvent.click(autoMerge)
    await waitFor(() => expect(adminApi.updateAccountPermissions).toHaveBeenCalledWith(4, 33))
    fireEvent.click(full)
    await waitFor(() => expect(adminApi.updateAccountPermissions).toHaveBeenCalledWith(4, 65))
  })

  it('shows on ADMIN rows but not on USER rows', async () => {
    renderTable([account({ id: 1, email: 'adm@x.com', role: 'ADMIN' }), account({ id: 2, email: 'u@x.com', role: 'USER' })])
    await autopilot('adm@x.com')
    expect(screen.queryByRole('group', { name: /AUTOPILOT u@x.com/ })).toBeNull()
  })

  it('is hidden from an ADMIN viewer', async () => {
    viewer.role = 'ADMIN'
    renderTable([account({ email: 'c@x.com', role: 'CONTRIBUTOR' })])
    await chips('c@x.com')
    expect(screen.queryByRole('group', { name: /AUTOPILOT/ })).toBeNull()
  })
})

describe('AdminAccountTable bulk actions', () => {
  const rows = () => [
    account({ id: 1, email: 'boss@x.com', role: 'SUPER_ADMIN' }),
    account({ id: 2, email: 'adm@x.com', role: 'ADMIN' }),
    account({ id: 3, email: 'u1@x.com', role: 'USER' }),
    account({ id: 4, email: 'u2@x.com', role: 'CONTRIBUTOR' }),
  ]
  const box = (email) => screen.findByRole('checkbox', { name: `Chọn tài khoản ${email}` })
  const bar = () => screen.findByRole('toolbar')
  const roleBox = async () => within(await bar()).getByRole('combobox', { name: 'Đổi vai trò các tài khoản đã chọn' })
  const permBox = async () => within(await bar()).getByRole('combobox', { name: 'Quyền cần cấp hoặc thu hồi' })
  const barBtn = async (name) => within(await bar()).getByRole('button', { name })
  const select = async (...emails) => { for (const e of emails) fireEvent.click(await box(e)) }

  beforeEach(() => adminApi.bulkAccounts.mockResolvedValue({ requested: 2, updated: 2, unchanged: 0, skipped: [], notFound: [] }))

  it('disables checkboxes for self and outranked rows (SUPER_ADMIN viewer)', async () => {
    renderTable(rows())
    expect(await box('boss@x.com')).toBeDisabled()
    expect(await box('adm@x.com')).toBeEnabled()
    expect(await box('u1@x.com')).toBeEnabled()
  })

  it('an ADMIN viewer cannot select other ADMIN rows, and select-page skips locked rows', async () => {
    viewer.role = 'ADMIN'
    renderTable(rows())
    expect(await box('adm@x.com')).toBeDisabled()
    fireEvent.click(await screen.findByRole('checkbox', { name: 'Chọn tất cả trên trang' }))
    expect(await box('u1@x.com')).toBeChecked()
    expect(await box('u2@x.com')).toBeChecked()
    expect(await box('adm@x.com')).not.toBeChecked()
    expect(await box('boss@x.com')).not.toBeChecked()
  })

  it('role change sends a ROLE body without a dialog for CONTRIBUTOR', async () => {
    renderTable(rows())
    await select('u1@x.com', 'u2@x.com')
    fireEvent.change(await roleBox(), { target: { value: 'CONTRIBUTOR' } })
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [3, 4], action: 'ROLE', role: 'CONTRIBUTOR' }))
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(await screen.findByRole('status')).toHaveTextContent('2')
    await waitFor(() => expect(screen.queryByRole('toolbar')).toBeNull())
  })

  it('ADMIN shows the grant-admin confirm once for the whole selection', async () => {
    renderTable(rows())
    await select('u1@x.com', 'u2@x.com')
    fireEvent.change(await roleBox(), { target: { value: 'ADMIN' } })
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getAllByRole('listitem')).toHaveLength(5)
    expect(adminApi.bulkAccounts).not.toHaveBeenCalled()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Cấp ADMIN' }))
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledTimes(1))
    expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [3, 4], action: 'ROLE', role: 'ADMIN' })
  })

  it('an ADMIN viewer is not offered the ADMIN role or autopilot bits', async () => {
    viewer.role = 'ADMIN'
    renderTable(rows())
    await select('u1@x.com')
    expect(Array.from((await roleBox()).options).map(o => o.value)).toEqual(['', 'USER', 'CONTRIBUTOR'])
    expect(Array.from((await permBox()).options).map(o => o.value)).toEqual(['', 'READ', 'WRITE', 'EXEC', 'DELETE', 'ADMIN'])
  })

  it('role USER asks a danger confirm with the count', async () => {
    renderTable(rows())
    await select('u2@x.com')
    fireEvent.change(await roleBox(), { target: { value: 'USER' } })
    const dialog = await screen.findByRole('dialog')
    expect(dialog).toHaveTextContent('1')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Đặt về USER' }))
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [4], action: 'ROLE', role: 'USER' }))
  })

  it('grant and revoke send the permission name', async () => {
    renderTable(rows())
    await select('u1@x.com')
    expect(await barBtn('Cấp')).toBeDisabled()
    fireEvent.change(await permBox(), { target: { value: 'WRITE' } })
    fireEvent.click(await barBtn('Cấp'))
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [3], action: 'GRANT_PERMISSION', permission: 'WRITE' }))
    await select('u1@x.com')
    fireEvent.change(await permBox(), { target: { value: 'AUTOPILOT_AUTO' } })
    fireEvent.click(await barBtn('Thu hồi'))
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [3], action: 'REVOKE_PERMISSION', permission: 'AUTOPILOT_AUTO' }))
  })

  it('disables the permission select and marks grant/revoke busy while a bulk call is pending', async () => {
    let finish
    adminApi.bulkAccounts.mockReturnValue(new Promise(r => { finish = r }))
    renderTable(rows())
    await select('u1@x.com')
    fireEvent.change(await permBox(), { target: { value: 'WRITE' } })
    expect(await permBox()).toBeEnabled()
    fireEvent.click(await barBtn('Cấp'))
    await waitFor(async () => expect(await permBox()).toBeDisabled())
    expect(await barBtn('Cấp')).toHaveAttribute('aria-busy', 'true')
    expect(await barBtn('Thu hồi')).toHaveAttribute('aria-busy', 'true')
    finish({ requested: 1, updated: 1, unchanged: 0, skipped: [], notFound: [] })
    await waitFor(() => expect(screen.queryByRole('toolbar')).toBeNull())
  })

  it('delete confirms with the count and sends DELETE; Cancel does nothing', async () => {
    renderTable(rows())
    await select('u1@x.com', 'u2@x.com')
    fireEvent.click(await barBtn('Xoá'))
    let dialog = await screen.findByRole('dialog')
    expect(dialog).toHaveTextContent('2')
    fireEvent.click(within(dialog).getAllByRole('button').find(x => x.classList.contains('secondary')))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(adminApi.bulkAccounts).not.toHaveBeenCalled()
    fireEvent.click(await barBtn('Xoá'))
    dialog = await screen.findByRole('dialog')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Xoá' }))
    await waitFor(() => expect(adminApi.bulkAccounts).toHaveBeenCalledWith({ ids: [3, 4], action: 'DELETE' }))
  })

  it('renders skipped reasons and falls back for unknown codes', async () => {
    adminApi.bulkAccounts.mockResolvedValue({ requested: 2, updated: 0, unchanged: 0, skipped: [{ id: 3, code: 'error.account.outranked', message: 'x' }, { id: 4, code: 'error.nope', message: 'y' }], notFound: [] })
    renderTable(rows())
    await select('u1@x.com', 'u2@x.com')
    fireEvent.click(await barBtn('Xoá'))
    fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Xoá' }))
    const status = await screen.findByRole('status')
    expect(status).toHaveTextContent('Tài khoản không thấp hơn vai trò của bạn')
    expect(status).toHaveTextContent('Lý do không xác định')
  })

  it('keeps the selection and shows an alert on error', async () => {
    adminApi.bulkAccounts.mockRejectedValueOnce(new Error('boom'))
    renderTable(rows())
    await select('u1@x.com')
    fireEvent.click(await barBtn('Xoá'))
    fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Xoá' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('boom')
    expect(await box('u1@x.com')).toBeChecked()
  })
})
