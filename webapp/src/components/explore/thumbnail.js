import { thumbnailUrl } from '../../utils/videoModel.js'

export function getThumbnail(video) {
  if (!video) return ''
  return thumbnailUrl(video.fileId) || video.poster || ''
}
