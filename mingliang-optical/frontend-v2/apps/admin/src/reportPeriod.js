import { computed, ref } from 'vue'
import { todayText } from '@ml/shared'

export function useReportPeriod(summary) {
  const range = ref([todayText(-29), todayText()])
  const params = computed(() => ({
    dateFrom: range.value?.[0] || todayText(-29),
    dateTo: range.value?.[1] || todayText()
  }))
  const days = computed(() => {
    const { dateFrom, dateTo } = summary.value || params.value
    return (Date.parse(dateTo) - Date.parse(dateFrom)) / 86400000 + 1
  })
  const daily = computed(() => [...(summary.value?.daily || [])].sort((a, b) => a.day.localeCompare(b.day)))
  return { range, params, days, daily }
}
