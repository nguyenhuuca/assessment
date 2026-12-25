import React from 'react'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import i18n from '../../../i18n/index.js'
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent, within } from '@testing-library/react'
import ExploreView from '../ExploreView.jsx'
import { useVideos } from '../../../hooks/useVideos.js'
import { useCategories } from '../../../hooks/useCategories.js'

vi.mock('../../../hooks/useVideos.js', () => ({ useVideos: vi.fn() }))
vi.mock('../../../hooks/useCategories.js', async (importOriginal) => ({
  ...(await importOriginal()),
  useCategories: vi.fn(),
}))
vi.mock('../../../hooks/useWatchHistory.js', () => ({ useWatchHistorySummary: () => new Map() }))

const v = (id, o) => ({ id, title: `Clip ${id}`, fileId: `f${id}`, upvotes: 0, viewCount: 0, category: null, ...o })
const VIDEOS = [
  v(1, { upvotes: 9 }),            // hero (most liked)
  v(2, { upvotes: 5, viewCount: 1234 }),
  v(3, { upvotes: 3, viewCount: 28000 }),
  v(4, { upvotes: 1, viewCount: 5 }),
]

const CATEGORIES = [
  { id: 1, slug: 'funny', nameVi: 'Hài hước', nameEn: 'Funny', icon: 'mood', sortOrder: 10, active: true },
  { id: 3, slug: 'music', nameVi: 'Âm nhạc', nameEn: 'Music', icon: 'music_note', sortOrder: 30, active: true },
]

function renderView(onNavigateToVideo = vi.fn()) {
  useVideos.mockReturnValue({ data: VIDEOS, isLoading: false })
  useCategories.mockReturnValue({ data: CATEGORIES })
  render(<ExploreView onNavigateToVideo={onNavigateToVideo} />)
  return onNavigateToVideo
}

const tiles = () => screen.getAllByRole('button', { name: /, .* lượt xem$/ })

describe('ExploreView reels grid', () => {
  it('renders a portrait tile per video (except the hero) with a compact view count', () => {
    renderView()
    expect(tiles()).toHaveLength(3)
    expect(within(tiles()[0]).getByText('1,2 N')).toBeInTheDocument()
    expect(within(tiles()[1]).getByText('28 N')).toBeInTheDocument()
    expect(within(tiles()[2]).getByText('5')).toBeInTheDocument()
  })

  it('Most Viewed sorts tiles by view count', () => {
    renderView()
    fireEvent.click(screen.getByText('Nhiều lượt xem'))
    expect(tiles().map(t => t.getAttribute('title'))).toEqual(['Clip 2', 'Clip 4', 'Clip 1'])
  })

  it('clicking a tile opens that video in the feed', () => {
    const nav = renderView()
    fireEvent.click(tiles()[1])
    expect(nav).toHaveBeenCalledWith(2) // index of Clip 3 in the feed list
  })
})

describe('ExploreView categories (ADR-0048)', () => {
  it('shows All plus one card per active category, named in the UI language', async () => {
    await i18n.changeLanguage('vi')
    renderView()
    expect(screen.getByRole('button', { name: /Hài hước/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Âm nhạc/ })).toBeInTheDocument()
  })

  it('filters tiles by the assigned category slug and shows its name on the hero', async () => {
    await i18n.changeLanguage('vi')
    VIDEOS[2].category = 'music'
    VIDEOS[3].category = 'music'
    try {
      renderView()
      fireEvent.click(screen.getByRole('button', { name: /Âm nhạc/ }))
      // Clip 3 becomes the hero, Clip 4 the only tile
      expect(tiles().map(t => t.getAttribute('title'))).toEqual(['Clip 4'])
      expect(screen.getAllByText('Âm nhạc').length).toBeGreaterThan(1)
      fireEvent.click(screen.getByRole('button', { name: /Hài hước/ }))
      expect(screen.queryAllByRole('button', { name: /, .* lượt xem$/ })).toHaveLength(0)
    } finally {
      VIDEOS[2].category = null
      VIDEOS[3].category = null
    }
  })
})

describe('Explore filter bar on mobile (CSS)', () => {
  // jsdom ignores media queries, so read the stylesheet and check the mobile block directly
  const css = readFileSync(resolve(__dirname, '../../../styles/index.css'), 'utf8')
  const mobileBlock = () => {
    const starts = [...css.matchAll(/@media \(max-width: 768px\) \{/g)].map(m => m.index)
    for (const s of starts) {
      let depth = 0, i = css.indexOf('{', s)
      const begin = i
      for (; i < css.length; i++) {
        if (css[i] === '{') depth++
        else if (css[i] === '}' && --depth === 0) break
      }
      const block = css.slice(begin, i)
      if (block.includes('.explore-filter-bar')) return block
    }
    return ''
  }

  it('hides the no-op refine button and divider so the sort options fit the pill', () => {
    const block = mobileBlock()
    expect(block).toMatch(/\.explore-filter-refine,\s*\.explore-filter-divider\s*\{\s*display:\s*none;/)
  })

  it('lets the sort options shrink and scroll instead of spilling out', () => {
    const block = mobileBlock()
    expect(block).toMatch(/\.explore-filter-opts\s*\{[^}]*overflow-x:\s*auto/)
    expect(block).toMatch(/\.explore-filter-opts\s*\{[^}]*min-width:\s*0/)
    expect(block).toMatch(/\.explore-filter-opt\s*\{\s*font-size:\s*11px/)
  })
})

describe('ExploreView in English', () => {
  it('shows English chrome and English compact counts', async () => {
    await i18n.changeLanguage('en')
    renderView()
    expect(screen.getByText('Trending Now')).toBeInTheDocument()
    expect(screen.getByText('Most Viewed')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Clip 3, 28K views' })).toBeInTheDocument()
  })
})
