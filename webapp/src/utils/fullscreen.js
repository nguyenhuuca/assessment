/**
 * Fullscreen for landscape videos (FB-like). Element fullscreen where the browser has it (desktop,
 * Android Chrome, iPad), plus a landscape orientation lock on phones; iPhone Safari has no element
 * fullscreen, so it falls back to the native iOS video player (webkitEnterFullscreen).
 */

export function fullscreenElement() {
  return document.fullscreenElement ?? document.webkitFullscreenElement ?? null
}

/** @returns 'element' | 'native' | null — which kind of fullscreen was started. */
export async function enterFullscreen(container, video) {
  const request = container?.requestFullscreen ?? container?.webkitRequestFullscreen
  if (request) {
    await request.call(container, { navigationUI: 'hide' })
    // Rotate a phone to landscape; desktop and iOS reject or lack this, which is fine
    try { await screen.orientation?.lock?.('landscape') } catch { /* not supported here */ }
    return 'element'
  }
  if (video?.webkitEnterFullscreen) {
    video.webkitEnterFullscreen()
    return 'native'
  }
  return null
}

export async function exitFullscreen() {
  try { screen.orientation?.unlock?.() } catch { /* not supported here */ }
  const exit = document.exitFullscreen ?? document.webkitExitFullscreen
  if (fullscreenElement() && exit) await exit.call(document)
}
