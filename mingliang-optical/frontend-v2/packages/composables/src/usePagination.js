import { ref } from 'vue'

/** 公共分页状态：列表页只维护页码、页大小和总数。 */
export function usePagination({ initialPage = 1, initialSize = 10 } = {}) {
  const page = ref(initialPage)
  const size = ref(initialSize)
  const total = ref(0)
  const reset = () => { page.value = initialPage }
  const setTotal = (value) => { total.value = Number(value || 0) }
  return { page, size, total, reset, setTotal }
}
