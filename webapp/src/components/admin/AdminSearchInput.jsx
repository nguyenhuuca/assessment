import React from 'react'
import { useTranslation } from 'react-i18next'

/**
 * Search box for admin tables: `.app-input`, a clear button while there is text, and a Search button.
 * The query is sent only on submit (Enter or the button) or clear — no request per keystroke.
 */
export default function AdminSearchInput({ value, onChange, onSubmit, placeholder, label }) {
  const { t } = useTranslation('admin')
  const submit = e => {
    e.preventDefault()
    onSubmit(value.trim())
  }
  const clear = () => {
    onChange('')
    onSubmit('')
  }
  return (
    <form role="search" onSubmit={submit} style={{ display: 'flex', gap: 8, alignItems: 'center', flex: '1 1 300px' }}>
      <div className="admin-search-box" style={{ position: 'relative', display: 'flex', alignItems: 'center', flex: 1 }}>
        <input
          className="app-input"
          style={{ width: '100%', paddingRight: value ? 36 : undefined }}
          placeholder={placeholder}
          aria-label={label}
          value={value}
          onChange={e => onChange(e.target.value)}
        />
        {value && (
          <button
            type="button"
            className="admin-search-clear"
            aria-label={t('clearSearch')}
            onClick={clear}
            style={{ position: 'absolute', right: 6, background: 'none', border: 0, cursor: 'pointer', color: 'inherit', display: 'flex' }}
          >
            <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 18 }}>close</span>
          </button>
        )}
      </div>
      <button type="submit" className="app-btn secondary admin-search-submit" style={{ display: 'inline-flex', alignItems: 'center', gap: 4 }}>
        <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 18 }}>search</span>
        <span>{t('searchButton')}</span>
      </button>
    </form>
  )
}
