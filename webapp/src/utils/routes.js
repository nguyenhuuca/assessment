// URL <-> page mapping (ADR-0041). The URL is the source of truth for what is on screen.
//   /                     Explore (landing)
//   /feed                 Home feed            /v/<id>[?c=<commentId>]  feed on that video
//   /library[/<id>]       Library / collection /history /settings /report
//   /donate[/premium]     Support / Premium    /admin[/<tab-slug>]      Admin tab

const SIMPLE = { library: 'library', history: 'history', settings: 'settings', report: 'report', donate: 'donate', admin: 'admin', feed: 'home' }

export const adminTabSlug = tab => tab.toLowerCase().replace(/_/g, '-')
const adminTabFromSlug = slug => slug.toUpperCase().replace(/-/g, '_')

function seg(s) {
  try { return decodeURIComponent(s) } catch { return s }
}

export function parsePath(pathname = '/') {
  const [first = '', second] = pathname.split('/').filter(Boolean)
  const route = { nav: 'explore', videoId: null, collectionId: null, adminTab: null, donateTab: 'donate' }
  if (first === 'v' && second) return { ...route, nav: 'home', videoId: seg(second) }
  const nav = SIMPLE[first]
  if (!nav) return route
  route.nav = nav
  if (!second) return route
  if (nav === 'library') route.collectionId = seg(second)
  else if (nav === 'admin') route.adminTab = adminTabFromSlug(seg(second))
  else if (nav === 'donate' && second === 'premium') route.donateTab = 'premium'
  return route
}

export function pathFor(nav, { videoId, collectionId, adminTab, donateTab } = {}) {
  const id = v => encodeURIComponent(String(v))
  switch (nav) {
    case 'home':    return videoId ? `/v/${id(videoId)}` : '/feed'
    case 'library': return collectionId ? `/library/${id(collectionId)}` : '/library'
    case 'admin':   return adminTab ? `/admin/${adminTabSlug(adminTab)}` : '/admin'
    case 'donate':  return donateTab === 'premium' ? '/donate/premium' : '/donate'
    case 'history': case 'settings': case 'report': return `/${nav}`
    default:        return '/'
  }
}

// Old share links (/?v=<id>[&c=<cid>], /?l=<id>) -> the new path, or null when there is nothing to rewrite
export function legacyRedirect(search = '') {
  const params = new URLSearchParams(search)
  const v = params.get('v')
  const c = params.get('c')
  const l = params.get('l')
  if (v) return pathFor('home', { videoId: v }) + (c ? `?c=${encodeURIComponent(c)}` : '')
  if (l) return pathFor('library', { collectionId: l })
  return null
}

export const shareUrl = path => `${window.location.origin}${path}`
