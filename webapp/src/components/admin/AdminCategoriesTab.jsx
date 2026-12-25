import React, { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import ModalHeader from '../common/ModalHeader.jsx'
import { useAdminCategories, useSaveCategory, useDeleteCategory } from '../../hooks/useAdmin.js'
import { useConfirm } from '../../hooks/useConfirm.jsx'

// Same rules as the server (VideoCategoryServiceImpl, ADR-0048)
export const SLUG_RE = /^[a-z0-9-]{1,40}$/
export const ICON_RE = /^[a-z0-9_]{1,40}$/
export const NAME_MAX = 60

const EMPTY = { slug: '', nameVi: '', nameEn: '', icon: 'category', sortOrder: 0, active: true }

/** Create (category = null) or edit one category. The slug can only be set on create. */
export function CategoryModal({ category, pending, error, onCancel, onSave }) {
  const { t } = useTranslation('admin')
  const isNew = !category
  const [form, setForm] = useState(() => ({ ...EMPTY, ...(category ?? {}) }))
  const firstRef = useRef(null)

  useEffect(() => { firstRef.current?.focus() }, [])
  useEffect(() => {
    const onKey = e => { if (e.key === 'Escape' && !pending) onCancel() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onCancel, pending])

  const set = key => e => setForm(f => ({ ...f, [key]: e.target.type === 'checkbox' ? e.target.checked : e.target.value }))
  const slug = form.slug.trim()
  const nameVi = form.nameVi.trim()
  const nameEn = form.nameEn.trim()
  const icon = form.icon.trim()
  const sortOrder = Number(form.sortOrder)
  const valid = (!isNew || SLUG_RE.test(slug)) && nameVi.length > 0 && nameEn.length > 0 && ICON_RE.test(icon)
    && Number.isInteger(sortOrder) && sortOrder >= 0 && sortOrder <= 9999
  const canSave = valid && !pending

  const field = { display: 'flex', flexDirection: 'column', gap: 4 }
  return (
    <div className="app-modal-backdrop" onClick={pending ? undefined : onCancel}>
      <div className="app-modal" role="dialog" aria-modal="true"
        aria-label={t(isNew ? 'categories.createTitle' : 'categories.editTitle')} onClick={e => e.stopPropagation()}>
        <ModalHeader icon="category" title={t(isNew ? 'categories.createTitle' : 'categories.editTitle')}
          onClose={onCancel} closeDisabled={pending} />
        <form onSubmit={e => {
          e.preventDefault()
          if (canSave) onSave({ id: category?.id ?? null, slug, nameVi, nameEn, icon, sortOrder, active: form.active })
        }}>
          <div className="app-modal-body" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <label style={field}>
              {t('categories.slug')}
              <input ref={isNew ? firstRef : undefined} className="app-input" maxLength={40} value={form.slug}
                disabled={!isNew} aria-label={t('categories.slug')} onChange={set('slug')} />
              <span className="admin-cell-muted">{t(isNew ? 'categories.slugHint' : 'categories.slugLocked')}</span>
            </label>
            <label style={field}>
              {t('categories.nameVi')}
              <input ref={isNew ? undefined : firstRef} className="app-input" maxLength={NAME_MAX} value={form.nameVi}
                aria-label={t('categories.nameVi')} onChange={set('nameVi')} />
            </label>
            <label style={field}>
              {t('categories.nameEn')}
              <input className="app-input" maxLength={NAME_MAX} value={form.nameEn}
                aria-label={t('categories.nameEn')} onChange={set('nameEn')} />
            </label>
            <label style={field}>
              {t('categories.icon')}
              <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <span className="material-symbols-outlined" aria-hidden="true">{ICON_RE.test(icon) ? icon : 'help'}</span>
                <input className="app-input" maxLength={40} value={form.icon} style={{ flex: 1 }}
                  aria-label={t('categories.icon')} onChange={set('icon')} />
              </span>
              <span className="admin-cell-muted">{t('categories.iconHint')}</span>
            </label>
            <label style={field}>
              {t('categories.sortOrder')}
              <input type="number" className="app-input" min={0} max={9999} value={form.sortOrder}
                aria-label={t('categories.sortOrder')} onChange={set('sortOrder')} />
            </label>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <input type="checkbox" checked={form.active} onChange={set('active')} />
              {t('categories.activeLabel')}
            </label>
            {error && <div className="app-alert error" role="alert">{error}</div>}
          </div>
          <div className="app-modal-footer">
            <button type="button" className="app-btn secondary" onClick={onCancel} disabled={pending}>{t('common:cancel')}</button>
            <button type="submit" className="app-btn primary" disabled={!canSave} aria-busy={pending}>{t('common:save')}</button>
          </div>
        </form>
      </div>
    </div>
  )
}

/** Admin tab: manage video categories (ADR-0048). */
export default function AdminCategoriesTab() {
  const { t } = useTranslation('admin')
  const { data: categories = [], isLoading } = useAdminCategories()
  const save = useSaveCategory()
  const remove = useDeleteCategory()
  const [editing, setEditing] = useState(undefined) // undefined = closed, null = new, object = edit
  const [error, setError] = useState('')
  const [confirm, confirmDialog] = useConfirm()

  function open(category) {
    save.reset()
    setEditing(category)
  }

  async function deleteCategory(c) {
    setError('')
    const ok = await confirm({
      title: t('categories.deleteTitle'),
      message: t('categories.deleteMessage', { name: c.nameVi, count: c.videoCount ?? 0 }),
      confirmLabel: t('delete'),
      danger: true,
    })
    if (ok) remove.mutate(c.id, { onError: e => setError(e?.message || t('actionFailed')) })
  }

  if (isLoading) return <div className="admin-loading"><div className="vid-spinner" /></div>

  return (
    <div className="admin-table-wrap">
      {confirmDialog}
      {editing !== undefined && (
        <CategoryModal
          category={editing}
          pending={save.isPending}
          error={save.isError ? (save.error?.message || t('actionFailed')) : ''}
          onCancel={() => setEditing(undefined)}
          onSave={body => save.mutate(body, { onSuccess: () => setEditing(undefined) })}
        />
      )}
      <div className="admin-filters">
        <button className="app-btn primary" onClick={() => open(null)}>
          <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 18 }}>add</span>
          {t('categories.add')}
        </button>
      </div>
      {error && <div className="app-alert error" role="alert" style={{ marginBottom: 12 }}>{error}</div>}
      <div className="admin-table-meta">{t('categories.count', { count: categories.length })}</div>
      <div className="admin-table-scroll">
        <table className="admin-table">
          <thead>
            <tr>
              <th>{t('categories.colOrder')}</th>
              <th>{t('categories.colIcon')}</th>
              <th>{t('categories.colSlug')}</th>
              <th>{t('categories.colNameVi')}</th>
              <th>{t('categories.colNameEn')}</th>
              <th>{t('categories.colActive')}</th>
              <th>{t('categories.colVideos')}</th>
              <th>{t('colActions')}</th>
            </tr>
          </thead>
          <tbody>
            {categories.length === 0 && (
              <tr><td colSpan={8} className="admin-cell-muted" style={{ textAlign: 'center', padding: 24 }}>{t('categories.empty')}</td></tr>
            )}
            {categories.map(c => (
              <tr key={c.id} className={`admin-table-row${c.active ? '' : ' is-hidden'}`}>
                <td className="admin-cell-muted">{c.sortOrder}</td>
                <td><span className="material-symbols-outlined" aria-hidden="true">{c.icon}</span></td>
                <td><code>{c.slug}</code></td>
                <td>{c.nameVi}</td>
                <td>{c.nameEn}</td>
                <td>{c.active ? t('categories.shown') : t('categoryHidden')}</td>
                <td className="admin-cell-muted">{c.videoCount ?? 0}</td>
                <td>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <button className="app-btn secondary" onClick={() => open(c)}
                      aria-label={t('categories.editAria', { name: c.nameVi })}>{t('categories.edit')}</button>
                    <button className="app-btn danger" onClick={() => deleteCategory(c)} disabled={remove.isPending}
                      aria-label={t('categories.deleteAria', { name: c.nameVi })}>{t('delete')}</button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}
