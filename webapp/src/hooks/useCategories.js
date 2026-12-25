import { useQuery } from '@tanstack/react-query'
import { categoriesApi } from '../api/categories.js'

/** Active video categories, by sort order (ADR-0048). */
export function useCategories() {
  return useQuery({
    queryKey: ['categories'],
    queryFn: async () => {
      const res = await categoriesApi.list()
      const items = res?.data ?? res
      return Array.isArray(items) ? items : []
    },
    staleTime: 5 * 60 * 1000,
  })
}

/** Display name for the current UI language; Vietnamese for 'vi*', English otherwise. */
export function categoryName(category, language) {
  if (!category) return ''
  return String(language || '').startsWith('vi') ? category.nameVi : category.nameEn
}
