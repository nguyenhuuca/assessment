import { describe, it, expect } from 'vitest'
import { parsePath, pathFor, legacyRedirect } from '../routes.js'

describe('parsePath', () => {
  it('maps / and unknown paths to Explore', () => {
    expect(parsePath('/').nav).toBe('explore')
    expect(parsePath('/nope/x').nav).toBe('explore')
  })

  it('maps /feed and /v/<id> to the feed', () => {
    expect(parsePath('/feed')).toMatchObject({ nav: 'home', videoId: null })
    expect(parsePath('/v/42')).toMatchObject({ nav: 'home', videoId: '42' })
  })

  it('reads the collection, admin tab and donate tab', () => {
    expect(parsePath('/library/7')).toMatchObject({ nav: 'library', collectionId: '7', collectionPlay: false })
    expect(parsePath('/library/7/play')).toMatchObject({ nav: 'library', collectionId: '7', collectionPlay: true, collectionVideoId: null })
    expect(parsePath('/library/7/v/9')).toMatchObject({ nav: 'library', collectionId: '7', collectionPlay: true, collectionVideoId: '9' })
    expect(parsePath('/admin/import-video')).toMatchObject({ nav: 'admin', adminTab: 'IMPORT_VIDEO' })
    expect(parsePath('/donate/premium')).toMatchObject({ nav: 'donate', donateTab: 'premium' })
    expect(parsePath('/donate')).toMatchObject({ nav: 'donate', donateTab: 'donate' })
  })
})

describe('pathFor', () => {
  it('round-trips with parsePath', () => {
    for (const [nav, opts] of [
      ['explore', {}], ['home', {}], ['home', { videoId: '5' }], ['library', { collectionId: '3' }],
      ['admin', { adminTab: 'SCHEDULED_JOBS' }], ['donate', { donateTab: 'premium' }], ['history', {}], ['settings', {}], ['report', {}],
    ]) {
      const r = parsePath(pathFor(nav, opts))
      expect(r.nav).toBe(nav)
      if (opts.videoId) expect(r.videoId).toBe(opts.videoId)
      if (opts.collectionId) expect(r.collectionId).toBe(opts.collectionId)
      if (opts.adminTab) expect(r.adminTab).toBe(opts.adminTab)
    }
  })

  it('builds the collection player paths', () => {
    expect(pathFor('library', { collectionId: '7', play: true })).toBe('/library/7/play')
    expect(pathFor('library', { collectionId: '7', videoId: '9' })).toBe('/library/7/v/9')
  })

  it('encodes ids', () => {
    expect(pathFor('home', { videoId: 'a/b' })).toBe('/v/a%2Fb')
    expect(parsePath('/v/a%2Fb').videoId).toBe('a/b')
  })
})

describe('legacyRedirect', () => {
  it('rewrites old share links', () => {
    expect(legacyRedirect('?v=7&c=r5')).toBe('/v/7?c=r5')
    expect(legacyRedirect('?v=7')).toBe('/v/7')
    expect(legacyRedirect('?l=3')).toBe('/library/3')
    expect(legacyRedirect('')).toBeNull()
    expect(legacyRedirect('?token=x')).toBeNull()
  })
})
