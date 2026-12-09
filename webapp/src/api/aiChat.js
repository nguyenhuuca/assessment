import { api, createHeaders, getBaseUrl } from './client.js'
import { openStream } from './sseStream.js'

export const aiChatApi = {
  /** Streams the answer; `onEvent({ event, data })` gets raw SSE events. Rejects { message, status, code, resetsAt }. */
  send: ({ message, history }, { signal, onEvent } = {}) =>
    openStream({
      url: `${getBaseUrl()}/ai-chat/messages`,
      method: 'POST',
      body: { message, history },
      headers: createHeaders({ Accept: 'text/event-stream' }),
      signal,
      onEvent,
    }),
  quota: () => api.get('/ai-chat/quota'),
  opened: (videoId) => api.post('/ai-chat/opened', { videoId }),
}
