const THUMBNAIL_BASE = 'https://images.canh-labs.com'

/** Poster image for a Drive-backed video, or '' when it has no file id. */
export function thumbnailUrl(fileId) {
  return fileId ? `${THUMBNAIL_BASE}/${fileId}.jpg` : ''
}

/**
 * Stream URL for <video src>. Never put the JWT or guest token in the URL: the stream endpoint
 * does not read them, and query strings end up in nginx/Cloudflare logs (token leak, CWE-598)
 * and break shared caching of video bytes.
 */
export function buildStreamUrl(src) {
  if (!src) return src
  try {
    const url = new URL(src)
    url.searchParams.delete('token')
    url.searchParams.delete('guestToken')
    return url.toString()
  } catch { return src }
}

export function mapApiVideo(raw) {
  return {
    id: raw.id,
    userShared: raw.userShared || raw.user_shared,
    title: raw.title || '',
    src: raw.embedLink || raw.src || raw.url || '',
    desc: raw.desc || raw.description || '',
    upvotes: raw.upvotes || 0,
    downvotes: raw.downvotes || 0,
    viewCount: raw.viewCount || 0,
    isPrivate: raw.isPrivate || raw.is_private || false,
    hlsUrl: raw.hlsUrl || null,
    fileId: raw.fileId || raw.file_id || null,
    // Slug of the admin-assigned category, null when uncategorized (ADR-0048)
    category: raw.category ?? null,
    // Creator's story / background (plain text); null when there is none
    story: raw.story || null,
    poster: thumbnailUrl(raw.fileId),
  }
}

// Portrait clips close to 9:16 (width/height 0.5–0.625) fill the frame: on a phone taller than 9:16
// 'contain' left black bars above and below, and 'cover' only trims a few percent off the sides.
// Landscape and other ratios stay letterboxed so nothing important is cropped (1d90577f).
const FILL_MIN_RATIO = 0.5
const FILL_MAX_RATIO = 0.625

/** 'cover' for portrait clips near 9:16, 'contain' otherwise (and while the size is unknown). */
export function videoFit(width, height) {
  if (!width || !height) return 'contain'
  const ratio = width / height
  return ratio >= FILL_MIN_RATIO && ratio <= FILL_MAX_RATIO ? 'cover' : 'contain'
}
