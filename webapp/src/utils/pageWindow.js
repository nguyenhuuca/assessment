/**
 * Page numbers to show (0-based) with 'gap' markers: always the first and last page, a sliding window around the
 * current one, and a fixed width of 7 slots so the buttons do not jump around.
 *   page 0 of 6593   → 0 1 2 3 4 … 6592
 *   page 42 of 6593  → 0 … 41 42 43 … 6592
 *   page 6592        → 0 … 6588 6589 6590 6591 6592
 */
export function pageWindow(page, totalPages) {
  if (totalPages <= 7) return Array.from({ length: totalPages }, (_, i) => i)
  const last = totalPages - 1
  const current = Math.min(Math.max(page, 0), last)
  if (current <= 3) return [0, 1, 2, 3, 4, 'gap', last]
  if (current >= last - 3) return [0, 'gap', last - 4, last - 3, last - 2, last - 1, last]
  return [0, 'gap', current - 1, current, current + 1, 'gap', last]
}
