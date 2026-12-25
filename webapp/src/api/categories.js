import { api } from './client.js'

// Public list of active video categories (ADR-0048)
export const categoriesApi = {
  list: () => api.get('/video-stream/categories'),
}
