import { api } from './client.js'

export const getAppInfo = () => api.get('/app-info')
