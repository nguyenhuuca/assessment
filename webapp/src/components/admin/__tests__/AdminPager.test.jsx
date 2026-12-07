import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import AdminPager from '../AdminPager.jsx'
import { pageWindow } from '../../../utils/pageWindow.js'

describe('pageWindow', () => {
  it('shows every page when there are 7 or fewer', () => {
    expect(pageWindow(0, 1)).toEqual([0])
    expect(pageWindow(3, 7)).toEqual([0, 1, 2, 3, 4, 5, 6])
  })

  it('near the start: first five, gap, last', () => {
    expect(pageWindow(0, 6593)).toEqual([0, 1, 2, 3, 4, 'gap', 6592])
    expect(pageWindow(3, 6593)).toEqual([0, 1, 2, 3, 4, 'gap', 6592])
  })

  it('in the middle: first, gap, current ±1, gap, last', () => {
    expect(pageWindow(4, 6593)).toEqual([0, 'gap', 3, 4, 5, 'gap', 6592])
    expect(pageWindow(42, 6593)).toEqual([0, 'gap', 41, 42, 43, 'gap', 6592])
  })

  it('near the end: first, gap, last five', () => {
    expect(pageWindow(6592, 6593)).toEqual([0, 'gap', 6588, 6589, 6590, 6591, 6592])
    expect(pageWindow(6589, 6593)).toEqual([0, 'gap', 6588, 6589, 6590, 6591, 6592])
  })

  it('always has 7 slots and contains the current page', () => {
    for (const total of [8, 9, 20, 6593]) {
      for (let p = 0; p < total; p += Math.max(1, Math.floor(total / 50))) {
        const w = pageWindow(p, total)
        expect(w).toHaveLength(7)
        expect(w).toContain(p)
      }
    }
  })

  it('clamps a page outside the range', () => {
    expect(pageWindow(99999, 20)).toEqual([0, 'gap', 15, 16, 17, 18, 19])
    expect(pageWindow(-1, 20)).toEqual([0, 1, 2, 3, 4, 'gap', 19])
  })
})

describe('AdminPager', () => {
  it('renders nothing for a single page', () => {
    const { container } = render(<AdminPager page={0} totalPages={1} onPage={() => {}} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('marks the current page and jumps to the last page', () => {
    const onPage = vi.fn()
    render(<AdminPager page={42} totalPages={6593} onPage={onPage} />)
    expect(screen.getByRole('button', { name: '43' })).toHaveAttribute('aria-current', 'page')
    fireEvent.click(screen.getByRole('button', { name: '6593' }))
    expect(onPage).toHaveBeenCalledWith(6592)
    fireEvent.click(screen.getByRole('button', { name: '›' }))
    expect(onPage).toHaveBeenCalledWith(43)
  })

  it('disables prev on the first page and next on the last', () => {
    const { rerender } = render(<AdminPager page={0} totalPages={10} onPage={() => {}} />)
    expect(screen.getByRole('button', { name: '‹' })).toBeDisabled()
    rerender(<AdminPager page={9} totalPages={10} onPage={() => {}} />)
    expect(screen.getByRole('button', { name: '›' })).toBeDisabled()
  })
})
