import React from 'react'
import { useTranslation } from 'react-i18next'
import { compactNumber } from '../../i18n/format.js'
import { getThumbnail } from './thumbnail.js'
import WatchedBadge from '../video/WatchedBadge.jsx'

const formatViews = n => compactNumber(n || 0)

export default function ReelTile({ video, onClick }) {
  const { t } = useTranslation('feed')
  const thumb = getThumbnail(video)
  const title = video.title || t('untitled')
  return (
    <div
      className="explore-reel"
      onClick={onClick}
      role="button"
      tabIndex={0}
      title={title}
      aria-label={t('tileAria', { title, views: formatViews(video.viewCount) })}
      onKeyDown={e => e.key === 'Enter' && onClick?.()}
    >
      {thumb
        ? <img src={thumb} alt="" className="explore-reel-img" loading="lazy" />
        : <div className="explore-reel-fallback"><span className="material-symbols-outlined" style={{ fontSize: 36 }}>movie</span></div>
      }
      <div className="explore-reel-scrim" />
      <WatchedBadge videoId={video.id} />
      <span className="explore-reel-title above-views">{title}</span>
      <span className="explore-reel-views">
        <span className="material-symbols-outlined" style={{ fontSize: 18, fontVariationSettings: "'FILL' 1" }}>visibility</span>
        {formatViews(video.viewCount)}
      </span>
    </div>
  )
}
