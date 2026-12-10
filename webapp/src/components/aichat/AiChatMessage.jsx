import React from 'react'
import { useTranslation } from 'react-i18next'
import ReelTile from '../explore/ReelTile.jsx'

/** `**bold**` becomes <strong>; everything else stays literal text (React escapes it). */
function inline(text) {
  return text.split(/(\*\*[^*]+\*\*)/g).map((part, i) =>
    /^\*\*[^*]+\*\*$/.test(part) ? <strong key={i}>{part.slice(2, -2)}</strong> : part)
}

const splitRow = (line) => line.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map(c => c.trim())
const isRow = (line) => line.includes('|') && line.trim().length > 1
const isSeparator = (line) => /^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$/.test(line) && line.includes('|')

/**
 * Splits answer text into plain-text chunks and GitHub-style tables. A table needs a header row followed by a
 * separator row; until the separator has streamed in, the lines stay text.
 */
function parseBlocks(text) {
  const lines = text.split('\n')
  const blocks = []
  let buf = []
  const flush = () => { if (buf.length) { blocks.push({ type: 'text', text: buf.join('\n') }); buf = [] } }
  for (let i = 0; i < lines.length; i++) {
    if (isRow(lines[i]) && i + 1 < lines.length && isSeparator(lines[i + 1]) && !isSeparator(lines[i])) {
      flush()
      const header = splitRow(lines[i])
      const rows = []
      i += 2
      while (i < lines.length && isRow(lines[i])) rows.push(splitRow(lines[i++]))
      i--
      blocks.push({ type: 'table', header, rows })
    } else {
      buf.push(lines[i])
    }
  }
  flush()
  return blocks
}

function Table({ header, rows }) {
  return (
    <div className="aichat-table-wrap">
      <table className="aichat-table">
        <thead><tr>{header.map((h, i) => <th key={i}>{inline(h)}</th>)}</tr></thead>
        <tbody>
          {rows.map((r, ri) => (
            <tr key={ri}>{header.map((_, ci) => <td key={ci}>{inline(r[ci] ?? '')}</td>)}</tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function AnswerText({ text }) {
  const blocks = parseBlocks(text)
  if (!blocks.some(b => b.type === 'table')) return inline(text)
  return blocks.map((b, i) => (b.type === 'table'
    ? <Table key={i} header={b.header} rows={b.rows} />
    : <React.Fragment key={i}>{inline(b.text)}</React.Fragment>))
}

/** One chat turn. Text is rendered without HTML (React escapes it); cards reuse Explore's ReelTile. */
export default function AiChatMessage({ turn, streaming, onOpenVideo }) {
  const { t } = useTranslation('aiChat')
  const isUser = turn.role === 'user'
  const fetching = !isUser && streaming && !!turn.pendingTool
  const pending = !isUser && streaming && !turn.text && !fetching
  const videos = turn.videos ?? []
  return (
    <div className={`aichat-msg ${isUser ? 'user' : 'assistant'}`}>
      {(turn.text || pending) && (
        <div className={`aichat-bubble${turn.failed ? ' failed' : ''}`}>
          {pending
            ? <span className="aichat-thinking" role="status">{t('thinking')}</span>
            : (isUser ? turn.text : <AnswerText text={turn.text} />)}
        </div>
      )}
      {fetching && <span className="aichat-status" role="status">{t('fetchingData')}</span>}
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
