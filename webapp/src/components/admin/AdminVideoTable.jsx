import AdminPager from './AdminPager.jsx'
import React, { useEffect, useRef, useState } from 'react'
import { useAdminVideos, useUpdateVideoStatus, useUpdateVideoPriority, useUpdateVideoVisibility, useUpdateVideoDetails, useDeleteVideo, useToggleVideoHls, useBulkVideos, useAdminCategories, useUpdateVideoCategory } from '../../hooks/useAdmin.js'
import { categoryName } from '../../hooks/useCategories.js'
import { useAuth } from '../../hooks/useAuth.js'
import { isSuperAdmin } from '../../utils/roles.js'
import { isBusyFor } from '../../utils/mutationBusy.js'
import { useConfirm } from '../../hooks/useConfirm.jsx'
import { useTranslation } from 'react-i18next'
import AddToCollectionModal from '../library/AddToCollectionModal.jsx'
import RowActionsMenu from './RowActionsMenu.jsx'
import VideoEditModal from './VideoEditModal.jsx'
import BulkAddToCollectionModal from './BulkAddToCollectionModal.jsx'
import BulkActionBar from './BulkActionBar.jsx'
import { useBulkSelection } from '../../hooks/useBulkSelection.js'
import { buildBulkNotice } from '../../utils/bulkResult.js'
import { formatBytes } from '../../utils/formatBytes.js'
import BulkResultNotice from './BulkResultNotice.jsx'
import AdminSearchInput from './AdminSearchInput.jsx'
import { usePageResetOn } from '../../hooks/usePageResetOn.js'

const BULK_MAX = 100

const STATUS_COLORS = {
  PUBLISHED: '#00c853',
  PENDING:   '#ffd600',
  FLAGGED:   '#ff1744',
}

const STATUSES = ['PUBLISHED', 'PENDING', 'FLAGGED']
const VISIBILITIES = ['FEED', 'COLLECTION_ONLY', 'HIDDEN']

const visibilityOf = v => v.visibility ?? 'FEED'

// Checkboxes inside the delete dialog. The confirm promise only resolves to a boolean,
// so each change is reported to the caller, which keeps it in its own `opts` object.
function DeleteFileOptions({ onChange, withDrive = true }) {
  const { t } = useTranslation('admin')
  const [local, setLocal] = useState(false)
  const [drive, setDrive] = useState(false)
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
      <label style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
        <input
          type="checkbox"
          checked={local}
          onChange={e => { onChange('deleteLocalFile', e.target.checked); setLocal(e.target.checked) }}
        />
        {t('deleteLocalFile')}
      </label>
      {withDrive && (
        <>
          <label style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
            <input
              type="checkbox"
              checked={drive}
              onChange={e => { onChange('deleteDriveFile', e.target.checked); setDrive(e.target.checked) }}
            />
            {t('deleteDriveFile')}
          </label>
          <span className="admin-cell-muted">{t('deleteDriveFileHint')}</span>
        </>
      )}
    </div>
  )
}

// HLS state for Drive videos (hlsStatus is null for non-Drive rows). The ERROR reason is a tooltip.
function HlsCell({ video, canToggle, toggle }) {
  const { t } = useTranslation('admin')
  const status = video.hlsStatus
  if (!status) return <span className="admin-cell-muted">—</span>
  const reason = status === 'ERROR' && video.hlsError
    ? t(`hlsError.${video.hlsError}`, { defaultValue: video.hlsError })
    : undefined
  const on = status !== 'NONE'
  const busy = isBusyFor(toggle, video.id, x => x?.id)
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
      <span className={`admin-badge hls-${status.toLowerCase()}`} title={reason}>
        {t(`hlsStatus.${status}`, { defaultValue: status })}
      </span>
      {canToggle && (
        <label title={on ? t('hlsToggleOff') : t('hlsToggleOn')}>
          <input
            type="checkbox"
            className="admin-hide-toggle"
            aria-busy={busy}
            disabled={busy}
            aria-label={on ? t('hlsToggleOff') : t('hlsToggleOn')}
            checked={on}
            onChange={e => toggle.mutate({ id: video.id, enable: e.target.checked })}
          />
        </label>
      )}
    </div>
  )
}

// Small inline indicator so admins can see whether a field edit actually saved.
// Reserves a fixed-size slot at all times so the icon appearing/disappearing
// doesn't resize the surrounding cell/table.
function SaveIndicator({ state }) {
  const { t } = useTranslation('admin')
  let icon = null
  let color = 'transparent'
  let title
  let spin = false
  if (state === 'saving') {
    icon = 'sync'; color = '#adaaaa'; title = t('saving'); spin = true
  } else if (state === 'saved') {
    icon = 'check_circle'; color = '#00c853'; title = t('saved')
  } else if (state === 'error') {
    icon = 'error'; color = '#ff1744'; title = t('saveFailed')
  }

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        width: 16,
        height: 16,
        flexShrink: 0,
      }}
    >
      {icon && (
        <span
          className={`material-symbols-outlined${spin ? ' admin-save-spin' : ''}`}
          style={{ fontSize: 16, color }}
          title={title}
        >
          {icon}
        </span>
      )}
    </span>
  )
}

export default function AdminVideoTable({ statusFilter }) {
  const { t, i18n } = useTranslation('admin')
  const [collectionVideo, setCollectionVideo] = useState(null)
  const [bulkAddOpen, setBulkAddOpen] = useState(false)
  const [saveState, setSaveState] = useState({}) // { [`${id}:${field}`]: 'saving' | 'saved' | 'error' }
  const [search, setSearch] = useState('')
  // Searched term: set only on submit (Enter / Search button), so typing sends no requests. "#48" → id 48.
  const [q, setQ] = useState('')
  const submitSearch = term => setQ(term.replace(/^#(?=\d+$)/, ''))
  // '' = any category, 'none' = uncategorized, otherwise a category id (ADR-0048)
  const [categoryFilter, setCategoryFilter] = useState('')
  const [page, setPage] = usePageResetOn(`${q}|${categoryFilter}`)
  const { data, isLoading } = useAdminVideos(page, statusFilter, q, categoryFilter || null)
  const { data: categories = [] } = useAdminCategories()
  const updateCategory = useUpdateVideoCategory()
  const categoryLabel = c => categoryName(c, i18n.language) + (c.active ? '' : ` (${t('categoryHidden')})`)
  const updateStatus   = useUpdateVideoStatus()
  const updatePriority = useUpdateVideoPriority()
  const updateVisibility = useUpdateVideoVisibility()
  const updateDetails  = useUpdateVideoDetails()
  const [editVideo, setEditVideo] = useState(null)
  const deleteVideo   = useDeleteVideo()
  const toggleHls      = useToggleVideoHls()
  const { user } = useAuth()
  const canToggleHls = isSuperAdmin(user?.role)
  const bulk = useBulkVideos()
  const [bulkError, setBulkError] = useState('')
  const [notice, setNotice] = useState(null) // { summary, reasons: [{ code, count }] }
  const headerBox = useRef(null)

  const pageData      = data?.data ?? data ?? {}
  const videos        = pageData?.content ?? []
  const totalPages    = pageData?.totalPages ?? 0
  const totalElements = pageData?.totalElements ?? 0

  function markSaving(key) {
    setSaveState(prev => ({ ...prev, [key]: 'saving' }))
  }
  function markResult(key, ok) {
    setSaveState(prev => ({ ...prev, [key]: ok ? 'saved' : 'error' }))
    if (ok) {
      setTimeout(() => {
        setSaveState(prev => {
          const { [key]: _removed, ...rest } = prev
          return rest
        })
      }, 2000)
    }
  }

  const [confirm, confirmDialog] = useConfirm()

  // Selection is per page: changing page or status filter clears it.
  const sel = useBulkSelection({ pageIds: videos.map(v => v.id), resetKey: `${page}|${statusFilter ?? ''}|${categoryFilter}`, max: BULK_MAX })
  const { allSelected, someSelected, toggleAll } = sel

  useEffect(() => {
    if (headerBox.current) headerBox.current.indeterminate = someSelected && !allSelected
  })

  function showResult(res) {
    const r = res?.data ?? res ?? {}
    setNotice(buildBulkNotice(r, t))
    sel.clear()
  }

  function runBulk(body) {
    setBulkError('')
    setNotice(null)
    bulk.mutate({ ids: sel.selectedIds, ...body }, {
      onSuccess: showResult,
      onError: e => setBulkError(e?.message || t('actionFailed')),
    })
  }

  async function deleteSelected() {
    const opts = { deleteLocalFile: false }
    const ok = await confirm({
      title: t('bulkDeleteTitle'),
      message: t('bulkDeleteMessage', { count: sel.count }),
      confirmLabel: t('delete'),
      danger: true,
      children: <DeleteFileOptions withDrive={false} onChange={(key, value) => { opts[key] = value }} />,
    })
    if (ok) runBulk({ action: 'DELETE', deleteLocalFile: opts.deleteLocalFile })
  }

  if (isLoading) return <div className="admin-loading"><div className="vid-spinner" /></div>

  return (
    <div className="admin-table-wrap">
      {confirmDialog}
      {editVideo && (
        <VideoEditModal
          video={editVideo}
          pending={updateDetails.isPending}
          error={updateDetails.isError ? (updateDetails.error?.message || t('actionFailed')) : ''}
          onCancel={() => setEditVideo(null)}
          onSave={({ title, description, story }) => updateDetails.mutate(
            { id: editVideo.id, title, description, story },
            { onSuccess: () => setEditVideo(null) },
          )}
        />
      )}
      {collectionVideo && <AddToCollectionModal video={collectionVideo} onClose={() => setCollectionVideo(null)} />}
      {bulkAddOpen && (
        <BulkAddToCollectionModal
          videoIds={sel.selectedIds}
          onClose={() => setBulkAddOpen(false)}
          onDone={res => { setBulkError(''); showResult(res); setBulkAddOpen(false) }}
        />
      )}
      <div className="admin-filters">
        <AdminSearchInput
          value={search}
          onChange={setSearch}
          onSubmit={submitSearch}
          placeholder={t('searchVideosPlaceholder')}
          label={t('searchVideos')}
        />
        <select
          className="admin-status-select"
          aria-label={t('categoryFilter')}
          value={categoryFilter}
          onChange={e => setCategoryFilter(e.target.value)}
        >
          <option value="">{t('categoryAll')}</option>
          <option value="none">{t('categoryNone')}</option>
          {categories.map(c => <option key={c.id} value={String(c.id)}>{categoryLabel(c)}</option>)}
        </select>
      </div>
      {bulkError && <div className="app-alert error" role="alert" style={{ marginBottom: 12 }}>{bulkError}</div>}
      {notice && <BulkResultNotice notice={notice} style={{ marginBottom: 12 }} />}
      <BulkActionBar count={sel.count} onClear={sel.clear}>
        <select
          className="admin-status-select"
          aria-label={t('bulkStatusAria')}
          value=""
          disabled={bulk.isPending}
          onChange={e => e.target.value && runBulk({ action: 'STATUS', status: e.target.value })}
        >
          <option value="">{t('bulkStatusPlaceholder')}</option>
          {STATUSES.map(s => <option key={s} value={s}>{t(`status.${s}`)}</option>)}
        </select>
        <select
          className="admin-status-select"
          aria-label={t('bulkVisibilityAria')}
          value=""
          disabled={bulk.isPending}
          onChange={e => e.target.value && runBulk({ action: 'VISIBILITY', visibility: e.target.value })}
        >
          <option value="">{t('bulkVisibilityPlaceholder')}</option>
          {VISIBILITIES.map(o => <option key={o} value={o}>{t(`visibility.${o}`)}</option>)}
        </select>
        <select
          className="admin-status-select"
          aria-label={t('bulkCategoryAria')}
          value=""
          disabled={bulk.isPending}
          onChange={e => e.target.value && runBulk({
            action: 'CATEGORY',
            categoryId: e.target.value === 'none' ? null : Number(e.target.value),
          })}
        >
          <option value="">{t('bulkCategoryPlaceholder')}</option>
          <option value="none">{t('categoryClear')}</option>
          {categories.map(c => <option key={c.id} value={String(c.id)}>{categoryLabel(c)}</option>)}
        </select>
        <button className="app-btn secondary" onClick={() => { setNotice(null); setBulkAddOpen(true) }} disabled={bulk.isPending}>
          <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 18 }}>playlist_add</span>
          {t('addToCollection')}
        </button>
        <button className="app-btn danger" onClick={deleteSelected} disabled={bulk.isPending} aria-busy={bulk.isPending}>
          {t('delete')}
        </button>
      </BulkActionBar>
      <div className="admin-table-meta">{t('showing', { shown: videos.length, total: totalElements.toLocaleString() })}</div>
      <div className="admin-table-scroll">
        <table className="admin-table sticky-actions admin-video-table">
          <thead>
            <tr>
              <th style={{ width: 36 }}>
                <input ref={headerBox} type="checkbox" aria-label={t('selectAll')} checked={allSelected} onChange={toggleAll} />
              </th>
              <th>{t('colAsset')}</th>
              <th>{t('colCreator')}</th>
              <th>{t('colStatus')}</th>
              <th title={t('visibilityTitle')}>{t('colVisibility')}</th>
              <th>{t('colCategory')}</th>
              <th>{t('colPriority')}</th>
              <th>{t('colHls')}</th>
              <th>{t('colMetrics')}</th>
              <th>{t('colSize')}</th>
              <th>{t('colActions')}</th>
            </tr>
          </thead>
          <tbody>
            {videos.length === 0 && q && (
              <tr><td colSpan={11} className="admin-cell-muted" style={{ textAlign: 'center', padding: 24 }}>{t('noSearchResults', { q })}</td></tr>
            )}
            {videos.map(v => {
              const visibility = visibilityOf(v)
              return (
              <tr key={v.id} className={`admin-table-row${visibility === 'HIDDEN' ? ' is-hidden' : ''}${sel.isSelected(v.id) ? ' selected' : ''}`}>
                <td>
                  <input type="checkbox" aria-label={t('selectVideo', { id: v.id })} checked={sel.isSelected(v.id)} onChange={() => sel.toggle(v.id)} />
                </td>
                <td>
                  <div className="admin-asset-cell">
                    {v.thumbnailPath && (
                      <img src={v.thumbnailPath} alt="" className="admin-thumb" />
                    )}
                    <span className="admin-asset-title" title={v.title || undefined}>{v.title || t('untitled')}</span>
                  </div>
                </td>
                <td className="admin-cell-muted">{v.creatorEmail || '—'}</td>
                <td>
                  <span
                    className="admin-badge"
                    style={{
                      background: (STATUS_COLORS[v.status] ?? '#888') + '22',
                      color: STATUS_COLORS[v.status] ?? '#888',
                      border: `1px solid ${STATUS_COLORS[v.status] ?? '#888'}`,
                    }}
                  >
                    {t(`status.${v.status}`, { defaultValue: v.status })}
                  </span>
                </td>
                <td>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                    <select
                      className={`admin-status-select${visibility === 'COLLECTION_ONLY' ? ' is-collection-only' : ''}`}
                      title={t('visibilityTitle')}
                      aria-busy={isBusyFor(updateVisibility, v.id, x => x?.id)}
                      disabled={isBusyFor(updateVisibility, v.id, x => x?.id)}
                      aria-label={t('visibilityAria', { title: v.title || t('videoFallback') })}
                      value={visibility}
                      onChange={e => {
                        const key = `${v.id}:visibility`
                        markSaving(key)
                        updateVisibility.mutate({ id: v.id, visibility: e.target.value }, {
                          onSuccess: () => markResult(key, true),
                          onError: () => markResult(key, false),
                        })
                      }}
                    >
                      {VISIBILITIES.map(o => <option key={o} value={o}>{t(`visibility.${o}`)}</option>)}
                    </select>
                    <SaveIndicator state={saveState[`${v.id}:visibility`]} />
                  </div>
                </td>
                <td>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                    <select
                      className="admin-status-select"
                      aria-busy={isBusyFor(updateCategory, v.id, x => x?.id)}
                      disabled={isBusyFor(updateCategory, v.id, x => x?.id)}
                      aria-label={t('categoryAria', { title: v.title || t('videoFallback') })}
                      value={v.categoryId == null ? '' : String(v.categoryId)}
                      onChange={e => {
                        const key = `${v.id}:category`
                        markSaving(key)
                        updateCategory.mutate({ id: v.id, categoryId: e.target.value === '' ? null : Number(e.target.value) }, {
                          onSuccess: () => markResult(key, true),
                          onError: () => markResult(key, false),
                        })
                      }}
                    >
                      <option value="">{t('categoryNoneOption')}</option>
                      {categories.map(c => <option key={c.id} value={String(c.id)}>{categoryLabel(c)}</option>)}
                    </select>
                    <SaveIndicator state={saveState[`${v.id}:category`]} />
                  </div>
                </td>
                <td>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                    <input
                      type="number"
                      className="admin-status-select"
                      style={{ width: 64 }}
                      min={0}
                      max={9999}
                      key={`${v.id}-${v.priority ?? 0}`}
                      defaultValue={v.priority ?? 0}
                      title={t('priorityTitle')}
                      onBlur={e => {
                        const next = Number(e.target.value)
                        if (!Number.isFinite(next) || next === (v.priority ?? 0)) return
                        const key = `${v.id}:priority`
                        markSaving(key)
                        updatePriority.mutate({ id: v.id, priority: next }, {
                          onSuccess: () => markResult(key, true),
                          onError: () => markResult(key, false),
                        })
                      }}
                    />
                    <SaveIndicator state={saveState[`${v.id}:priority`]} />
                  </div>
                </td>
                <td><HlsCell video={v} canToggle={canToggleHls} toggle={toggleHls} /></td>
                <td className="admin-cell-muted">{t('views', { count: v.viewCount ?? 0 })}</td>
                <td className="admin-cell-muted">{formatBytes(v.fileSize)}</td>
                <td>
                  <div className="admin-actions">
                    <select
                      className="admin-status-select"
                      value={v.status}
                      onChange={e => {
                        const key = `${v.id}:status`
                        markSaving(key)
                        updateStatus.mutate({ id: v.id, status: e.target.value }, {
                          onSuccess: () => markResult(key, true),
                          onError: () => markResult(key, false),
                        })
                      }}
                    >
                      {STATUSES.map(s => <option key={s} value={s}>{t(`status.${s}`)}</option>)}
                    </select>
                    <SaveIndicator state={saveState[`${v.id}:status`]} />
                    <RowActionsMenu
                      label={t('rowActionsAria', { title: v.title || t('videoFallback') })}
                      items={[
                        {
                          key: 'edit',
                          icon: 'edit',
                          label: t('edit'),
                          onSelect: () => { updateDetails.reset(); setEditVideo(v) },
                        },
                        {
                          key: 'collection',
                          icon: 'playlist_add',
                          label: t('addToCollection'),
                          onSelect: () => setCollectionVideo({ id: v.id, title: v.title }),
                        },
                        {
                          key: 'delete',
                          icon: 'delete',
                          label: t('delete'),
                          danger: true,
                          busy: isBusyFor(deleteVideo, v.id),
                          onSelect: async () => {
                            const opts = { deleteLocalFile: false, deleteDriveFile: false }
                            const ok = await confirm({
                              title: t('deleteVideoTitle'),
                              message: t('deleteVideoMessage', { title: v.title }),
                              confirmLabel: t('delete'),
                              danger: true,
                              children: <DeleteFileOptions onChange={(key, value) => { opts[key] = value }} />,
                            })
                            if (ok) deleteVideo.mutate({ id: v.id, ...opts })
                          },
                        },
                      ]}
                    />
                  </div>
                </td>
              </tr>
              )
            })}
          </tbody>
        </table>
      </div>
      <AdminPager page={page} totalPages={totalPages} onPage={setPage} />
    </div>
  )
}
