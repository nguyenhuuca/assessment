import React, { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import ModalHeader from '../common/ModalHeader.jsx'
import AiChatMessage from './AiChatMessage.jsx'
import { aiChatApi } from '../../api/aiChat.js'
import { MAX_TEXT, useAiChat, useAiChatQuota } from '../../hooks/useAiChat.js'

const STARTERS = ['funny', 'cats', 'new']
const ADMIN_STARTERS = ['adminUsers', 'adminRevenue', 'adminJobs']

/**
 * Video assistant docked on the right like the search panel, without a backdrop: the page stays visible and
 * usable (desktop). On mobile it is a bottom sheet. Escape closes it; unmounting aborts the stream.
 */
export default function AiChatPanel({ onClose, onOpenVideo }) {
  const { t } = useTranslation('aiChat')
  const { turns, send, streaming, error, reset } = useAiChat()
  const { data: quota } = useAiChatQuota()
  const [text, setText] = useState('')
  const listRef = useRef(null)

  useEffect(() => {
    const el = listRef.current
    if (el) el.scrollTop = el.scrollHeight
  }, [turns])

  useEffect(() => {
    const onKey = e => { if (e.key === 'Escape') onClose() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onClose])

  function submit(value) {
    const message = value.trim()
    if (!message || streaming) return
    setText('')
    send(message)
  }

  function onKeyDown(e) {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent?.isComposing) {
      e.preventDefault()
      submit(text)
    }
  }

  function openVideo(video) {
    aiChatApi.opened(video.id)?.catch?.(() => {})
    onOpenVideo(video)
  }

  const quotaLine = quota?.exempt
    ? t('unlimited')
    : (typeof quota?.remaining === 'number' ? t('remaining', { count: quota.remaining }) : '')

  return (
    <aside className="aichat-dock" aria-label={t('title')}>
      <div className="aichat-panel">
        <ModalHeader icon="smart_toy" title={t('title')} subtitle={quotaLine} onClose={onClose} />
        <div className="aichat-list" ref={listRef}>
          {turns.length === 0 ? (
            <div className="aichat-starters">
              {(quota?.exempt === true ? [...STARTERS, ...ADMIN_STARTERS] : STARTERS).map(k => (
                <button key={k} type="button" className="aichat-starter" onClick={() => submit(t(`starters.${k}`))}>
                  {t(`starters.${k}`)}
                </button>
              ))}
            </div>
          ) : (
            turns.map((turn, i) => (
              <AiChatMessage
                key={turn.id}
                turn={turn}
                streaming={streaming && i === turns.length - 1}
                onOpenVideo={openVideo}
              />
            ))
          )}
        </div>
        {error && <div className="app-alert error aichat-error" role="alert">{t(error.key)}</div>}
        <div className="aichat-input-row">
          <button
            type="button"
            className="icon-btn aichat-new"
            onClick={reset}
            disabled={turns.length === 0}
            title={t('newChat')}
            aria-label={t('newChat')}
          >
            <span className="material-symbols-outlined" style={{ fontSize: 20 }} aria-hidden="true">add_comment</span>
          </button>
          <textarea
            className="app-input aichat-input"
            rows={1}
            value={text}
            maxLength={MAX_TEXT}
            placeholder={t('placeholder')}
            aria-label={t('placeholder')}
            disabled={streaming}
            onChange={e => setText(e.target.value)}
            onKeyDown={onKeyDown}
          />
          <button
            type="button"
            className="icon-btn aichat-send"
            onClick={() => submit(text)}
            disabled={streaming || !text.trim()}
            title={t('send')}
            aria-label={t('send')}
          >
            <span className="material-symbols-outlined" style={{ fontSize: 20 }} aria-hidden="true">send</span>
          </button>
        </div>
      </div>
    </aside>
  )
}
