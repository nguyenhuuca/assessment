import React from 'react'
import { useTranslation } from 'react-i18next'
import ReelTile from '../explore/ReelTile.jsx'

/** One chat turn. Text is rendered as plain text only (React escapes it); cards reuse Explore's ReelTile. */
export default function AiChatMessage({ turn, streaming, onOpenVideo }) {
  const { t } = useTranslation('aiChat')
  const isUser = turn.role === 'user'
  const pending = !isUser && streaming && !turn.text
  const videos = turn.videos ?? []
  return (
    <div className={`aichat-msg ${isUser ? 'user' : 'assistant'}`}>
      {(turn.text || pending) && (
        <div className={`aichat-bubble${turn.failed ? ' failed' : ''}`}>
          {pending
            ? <span className="aichat-thinking" role="status">{t('thinking')}</span>
            : turn.text}
        </div>
      )}
      {videos.length > 0 && (
        <div className="aichat-cards">
          {videos.map(v => (
            <ReelTile key={v.id} video={v} onClick={() => onOpenVideo(v)} />
          ))}
        </div>
      )}
    </div>
  )
}
