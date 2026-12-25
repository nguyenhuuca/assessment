/** localStorage key: '1' = the creator/title/description overlay is hidden (it can cover burned-in subtitles). */
export const INFO_HIDDEN_KEY = 'videoInfoHidden'

export function readInfoHidden() {
  try { return localStorage.getItem(INFO_HIDDEN_KEY) === '1' } catch { return false }
}

export function writeInfoHidden(hidden) {
  try { localStorage.setItem(INFO_HIDDEN_KEY, hidden ? '1' : '0') } catch { /* private mode: not remembered */ }
}
