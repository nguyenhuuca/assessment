import React, { useCallback, useEffect, useRef, useState } from 'react'
import { useSwipeable } from 'react-swipeable'
import { useTranslation } from 'react-i18next'
import { pathFor, shareUrl } from '../../utils/routes.js'
import VideoPlayer from './VideoPlayer.jsx'
import VoteButtons from './VoteButtons.jsx'
import { buildStreamUrl } from '../../utils/videoModel.js'
import SearchModal from '../modals/SearchModal.jsx'
import AddToCollectionModal from '../library/AddToCollectionModal.jsx'
import StoryModal from '../modals/StoryModal.jsx'
import { readInfoHidden, writeInfoHidden } from '../../utils/videoInfoPref.js'
import { enterFullscreen, exitFullscreen, fullscreenElement } from '../../utils/fullscreen.js'

const DIALOG_SELECTOR = '.mobile-search-modal, .app-modal-backdrop'
/** True while a modal dialog is on screen (the feed's own or any other one). */
const dialogOpen = () => document.querySelector('.app-modal-backdrop') !== null

export default function VideoSwiper({ videos = [], searchVideos = videos, initialIndex = 0, resume = null, muted = true, onMutedChange, mobileSearchOpen = false, onCloseMobileSearch, onShowComments, onDeleteVideo, currentUser, onActiveVideoChange }) {
  const { t } = useTranslation('feed')
  const [index, setIndex] = useState(() => Math.min(initialIndex, Math.max(0, videos.length - 1)))
  const [direction, setDirection] = useState('next')
  const [saveVideo, setSaveVideo] = useState(null)
  const [storyVideo, setStoryVideo] = useState(null)
  // Owned here (not in VideoPlayer) so the eye button stays put while the video slides, like mute
  const [infoHidden, setInfoHidden] = useState(readInfoHidden)
  // Fullscreen (landscape clips only): the card goes fullscreen, the action column stays behind
  const cardRef = useRef(null)
  const [frame, setFrame] = useState(null) // { id, width, height } of the clip on screen
  const [fullscreen, setFullscreen] = useState(false)
  useEffect(() => {
    const onChange = () => {
      const on = fullscreenElement() === cardRef.current && cardRef.current !== null
      setFullscreen(on)
      if (!on) exitFullscreen().catch(() => {})
    }
    document.addEventListener('fullscreenchange', onChange)
    document.addEventListener('webkitfullscreenchange', onChange)
    return () => {
      document.removeEventListener('fullscreenchange', onChange)
      document.removeEventListener('webkitfullscreenchange', onChange)
    }
  }, [])
  const toggleFullscreen = e => {
    e.stopPropagation()
    if (fullscreen) { exitFullscreen().catch(() => {}); return }
    const videoEl = cardRef.current?.querySelector('.video-card-inner video')
    enterFullscreen(cardRef.current, videoEl).catch(() => {})
  }
  const toggleInfo = e => {
    e.stopPropagation()
    setInfoHidden(prev => { writeInfoHidden(!prev); return !prev })
  }
  const total = videos.length
  // Resume point applies to the deep-linked video only, and is dropped once the user moves to another slide
  const [resumePoint, setResumePoint] = useState(resume)
  const [startIndex] = useState(index)
  if (resumePoint && index !== startIndex) setResumePoint(null)

  // Tell the parent which video is on screen (the shell puts it in the URL, ADR-0041)
  const activeVideo = videos[index]
  // Fires once per video change only (the callback identity changes on every shell render)
  useEffect(() => {
    if (activeVideo) onActiveVideoChange?.(activeVideo)
  }, [activeVideo?.id]) // eslint-disable-line react-hooks/exhaustive-deps

  const next = useCallback(() => {
    setDirection('next')
    setIndex(i => Math.min(i + 1, total - 1))
  }, [total])

  const prev = useCallback(() => {
    setDirection('prev')
    setIndex(i => Math.max(i - 1, 0))
  }, [])

  // Keyboard navigation (not while a dialog is open: its own content must get the keys)
  useEffect(() => {
    function onKey(e) {
      if (dialogOpen()) return
      if (e.key === 'ArrowDown' || e.key === 'ArrowRight') next()
      if (e.key === 'ArrowUp'   || e.key === 'ArrowLeft')  prev()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [next, prev])


 // Scroll wheel navigation
    useEffect(() => {
        const isScrolling = { current: false }

        function onWheel(e) {
            // Inside a dialog (story, save, search) the wheel scrolls the dialog, never switches videos
            if (dialogOpen() || e.target.closest?.(DIALOG_SELECTOR)) return
            e.preventDefault()
            if (isScrolling.current) return
            isScrolling.current = true

            if (e.deltaY > 0) next()
            else prev()

            setTimeout(() => { isScrolling.current = false }, 800)
        }

        window.addEventListener('wheel', onWheel, { passive: false })
        return () => window.removeEventListener('wheel', onWheel)
    }, [next, prev])


  const swipeHandlers = useSwipeable({
    onSwipedUp:    next,
    onSwipedDown:  prev,
    onSwipedLeft:  next,
    onSwipedRight: prev,
    preventScrollOnSwipe: true,
    trackMouse: false,
  })

  if (total === 0) {
    return (
      <div style={{
        display: 'flex', flexDirection: 'column',
        alignItems: 'center', gap: 12,
        color: 'var(--text-muted)',
        animation: 'fadeIn 0.3s ease',
      }}>
        <span className="material-symbols-outlined" style={{ fontSize: 64, opacity: 0.25 }}>
          video_library
        </span>
        <p style={{ fontSize: 14, fontWeight: 500 }}>{t('noVideos')}</p>
      </div>
    )
  }

  const video     = videos[index]
  const canDelete = video?.isPrivate && currentUser?.email === video?.userShared

  return (
    <div className="video-swiper" style={{
      position: 'relative',
      display: 'flex',
      alignItems: 'flex-end',
      gap: 20,
      height: '100%',
      padding: '20px 0',
      animation: 'fadeIn 0.25s ease',
    }}>
      {/* ── 9:16 Video ──
          Inner `key={index}` remounts for slide animation. Mute sits outside that layer so the control
          does not unmount between videos — on mobile (full-bleed reel + overlays) that flicker was very noticeable. */}
      <div
        className="video-card"
        {...swipeHandlers}
        // useSwipeable hands out its own ref: keep it and also remember the card for fullscreen
        ref={el => { cardRef.current = el; swipeHandlers.ref(el) }}
        style={{
          position: 'relative',
          height: '100%',
          aspectRatio: '9 / 16',
          maxHeight: 'calc(100vh - 40px)',
          borderRadius: 16,
          overflow: 'hidden',
          boxShadow: 'var(--video-card-shadow)',
          flexShrink: 0,
        }}
      >
        <div
          key={index}
          className={`video-card-inner slide-${direction}`}
          style={{
            position: 'absolute',
            inset: 0,
            borderRadius: 'inherit',
            overflow: 'hidden',
          }}
        >
          <VideoPlayer
            video={video}
            active
            onEnded={next}
            muted={muted}
            onMutedChange={onMutedChange}
            showMuteButton={false}
            showInfoButton={false}
            infoHidden={infoHidden}
            onFrameSize={setFrame}
            startAt={resumePoint && String(video?.id) === resumePoint.videoId ? resumePoint.startAt : undefined}
          />
        </div>
        <button
          type="button"
          className="video-mute-btn"
          data-no-toggle
          onClick={e => { e.stopPropagation(); onMutedChange?.(!muted) }}
          title={muted ? t('unmute') : t('mute')}
        >
          <span className="material-symbols-outlined" style={{ fontSize: 22, fontVariationSettings: "'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24" }}>
            {muted ? 'volume_off' : 'volume_up'}
          </span>
        </button>
        {/* Hide / show the info overlay so it does not cover subtitles; remembered across videos */}
        <button
          type="button"
          className="video-mute-btn video-info-btn"
          data-no-toggle
          onClick={toggleInfo}
          title={infoHidden ? t('showInfo') : t('hideInfo')}
          aria-label={infoHidden ? t('showInfo') : t('hideInfo')}
          aria-pressed={infoHidden}
        >
          <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 22, fontVariationSettings: "'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24" }}>
            {infoHidden ? 'visibility' : 'visibility_off'}
          </span>
        </button>
        {/* Landscape clip (wider than tall): fullscreen, rotating a phone to landscape (FB-like) */}
        {(fullscreen || (frame?.id === video?.id && frame.width > frame.height)) && (
          <button
            type="button"
            className="video-mute-btn video-fs-btn"
            data-no-toggle
            onClick={toggleFullscreen}
            title={fullscreen ? t('exitFullscreen') : t('fullscreen')}
            aria-label={fullscreen ? t('exitFullscreen') : t('fullscreen')}
          >
            <span className="material-symbols-outlined" aria-hidden="true" style={{ fontSize: 22 }}>
              {fullscreen ? 'fullscreen_exit' : 'fullscreen'}
            </span>
          </button>
        )}
      </div>

      {/* ── Right-side action column ── */}
      <div className="action-col" style={{
        display: 'flex', flexDirection: 'column',
        gap: 8, paddingBottom: 4, flexShrink: 0,
      }}>

        {/* Like / Dislike */}
        <VoteButtons video={video} />

        {/* Comments */}
        <button className="action-btn" onClick={() => onShowComments?.(video)} title={t('comment')} aria-label={t('comment')}>
          <span className="icon material-symbols-outlined" aria-hidden="true">comment</span>
        </button>

        {/* Story / creator's notes — only when the video has one */}
        {video?.story && (
          <button className="action-btn" onClick={() => setStoryVideo(video)} title={t('story')} aria-label={t('story')}>
            <span className="icon material-symbols-outlined" aria-hidden="true">auto_stories</span>
          </button>
        )}

        {/* Save to collection */}
        <button className="action-btn" onClick={() => setSaveVideo(video)} title={t('save')} aria-label={t('save')}>
          <span className="icon material-symbols-outlined" aria-hidden="true">bookmark_add</span>
        </button>

        {/* Share — /v/{id} deep-link URL (ADR-0041) */}
        <button
          className="action-btn"
          title={t('share')}
          aria-label={t('share')}
          onClick={() => {
            const url = shareUrl(pathFor('home', { videoId: video?.id }))
            if (navigator.share) {
              navigator.share({ title: video?.title, text: video?.desc, url }).catch(() => {})
            } else {
              navigator.clipboard?.writeText(url).catch(() => {})
            }
          }}
        >
          <span className="icon material-symbols-outlined" aria-hidden="true">share</span>
        </button>

        {/* Delete — only for private videos owned by current user */}
        {canDelete && (
          <button
            className="action-btn"
            style={{ color: '#ff6b6b' }}
            onClick={() => onDeleteVideo?.(video)}
            title={t('delete')}
            aria-label={t('delete')}
          >
            <span className="icon material-symbols-outlined" aria-hidden="true">delete</span>
          </button>
        )}

        {/* Navigate up / down — grouped together */}
        <div className="nav-arrows">
          <button className="action-btn" onClick={prev} disabled={index === 0} title={t('previous')} aria-label={t('previous')}>
            <span className="icon material-symbols-outlined" aria-hidden="true">keyboard_arrow_up</span>
          </button>
          <button className="action-btn" onClick={next} disabled={index === total - 1} title={t('next')} aria-label={t('next')}>
            <span className="icon material-symbols-outlined" aria-hidden="true">keyboard_arrow_down</span>
          </button>
        </div>

        {/* Counter */}
        <div style={{
          textAlign: 'center',
          fontSize: 11, fontWeight: 700,
          color: 'var(--text-muted)', letterSpacing: '0.05em',
        }}>
          {index + 1}/{total}
        </div>
      </div>

      {/* ── Preload next 2 videos ── */}
      {[1, 2].map(offset => {
        const v = videos[index + offset]
        // HLS videos stream segment by segment: a hidden full-file preload would defeat it (FR-10)
        const src = v && !v.hlsUrl ? buildStreamUrl(v.src) : null
        return src ? (
          <video
            key={v.id}
            src={src}
            preload="auto"
            muted
            playsInline
            style={{ display: 'none' }}
          />
        ) : null
      })}

      {saveVideo && <AddToCollectionModal video={saveVideo} onClose={() => setSaveVideo(null)} />}
      {storyVideo && <StoryModal video={storyVideo} onClose={() => setStoryVideo(null)} />}

      <SearchModal
        show={mobileSearchOpen}
        videos={searchVideos}
        currentIndex={searchVideos.findIndex(v => v.id === videos[index]?.id)}
        onClose={onCloseMobileSearch}
        onSelect={searchIndex => {
          // SearchModal returns an index into searchVideos; the slides may carry an extra deep-linked video
          const slideIndex = searchIndex >= 0 ? videos.findIndex(v => v.id === searchVideos[searchIndex]?.id) : -1
          if (slideIndex >= 0) {
            setDirection(slideIndex >= index ? 'next' : 'prev')
            setIndex(slideIndex)
          }
          onCloseMobileSearch?.()
        }}
      />
    </div>
  )
}
