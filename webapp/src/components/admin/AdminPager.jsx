import { pageWindow } from '../../utils/pageWindow.js'

/** Shared admin pager: ‹ 1 … 42 43 44 … 6593 › (shows nothing for a single page). */
export default function AdminPager({ page, totalPages, onPage }) {
  if (!totalPages || totalPages <= 1) return null
  return (
    <div className="admin-pagination">
      <button className="admin-page-btn" disabled={page <= 0} onClick={() => onPage(page - 1)}>‹</button>
      {pageWindow(page, totalPages).map((p, i) => (p === 'gap'
        ? <span key={`gap-${i}`} className="admin-page-gap" aria-hidden="true">…</span>
        : (
          <button key={p} className={`admin-page-btn${page === p ? ' active' : ''}`}
                  aria-current={page === p ? 'page' : undefined} onClick={() => onPage(p)}>
            {p + 1}
          </button>
        )))}
      <button className="admin-page-btn" disabled={page >= totalPages - 1} onClick={() => onPage(page + 1)}>›</button>
    </div>
  )
}
