import React, { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import ModalHeader from '../common/ModalHeader.jsx'

/** Reads a video's story / creator's notes (plain text, line breaks kept). Escape or the backdrop closes it. */
export default function StoryModal({ video, onClose }) {
  const { t } = useTranslation('feed')

  useEffect(() => {
    const onKey = e => { if (e.key === 'Escape') onClose() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  return (
    <div className="app-modal-backdrop" onClick={onClose}>
      <div className="app-modal lg" role="dialog" aria-modal="true" aria-label={t('storyTitle')}
        onClick={e => e.stopPropagation()}>
        <ModalHeader icon="auto_stories" title={t('storyTitle')} subtitle={video?.title || undefined} onClose={onClose} />
        <div className="app-modal-body">
          <p className="story-text">{video?.story}</p>
        </div>
      </div>
    </div>
  )
}
