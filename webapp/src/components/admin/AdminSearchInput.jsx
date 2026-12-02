import React from 'react'
import { useTranslation } from 'react-i18next'

/** Search box for admin tables: `.app-input` plus a clear button shown while there is text. */
export default function AdminSearchInput({ value, onChange, placeholder, label }) {
  const { t } = useTranslation('admin')
  return (
    <div className="admin-search-box" style={{ position: 'relative', display: 'flex', alignItems: 'center', flex: '1 1 240px' }}>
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
          onClick={() => onChange('')}
          style={{ position: 'absolute', right: 6, background: 'none', border: 0, cursor: 'pointer', color: 'inherit', display: 'flex' }}
        >
          <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 18 }}>close</span>
        </button>
      )}
    </div>
  )
}
