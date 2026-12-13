import { useQuery } from '@tanstack/react-query'
import * as appInfoApi from '../api/appInfo.js'

const unwrap = (res) => res?.data ?? res

/** Environment from the staging_env_enabled flag. Treated as prod while loading or on error. */
export function useAppInfo() {
  const q = useQuery({
    queryKey: ['app-info'],
    queryFn: async () => unwrap(await appInfoApi.getAppInfo()),
    staleTime: 60 * 60 * 1000,
    retry: false,
  })
  return { ...q, isStaging: q.data?.env === 'staging' }
}
