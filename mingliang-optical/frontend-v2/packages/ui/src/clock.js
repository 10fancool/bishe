import { ref, onMounted, onUnmounted } from 'vue'

export function useClock(interval = 1000) {
  const now = ref(Date.now())
  let timer
  onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, interval) })
  onUnmounted(() => clearInterval(timer))
  return now
}

// 仅在页面可见且仍有待处理记录时读取，慢请求不会堆叠。
export function usePolling(active, refresh, interval = 5000) {
  let timer
  let stopped = false
  async function tick() {
    try {
      if (!document.hidden && active()) await refresh()
    } finally {
      if (!stopped) timer = setTimeout(tick, interval)
    }
  }
  onMounted(() => { timer = setTimeout(tick, interval) })
  onUnmounted(() => { stopped = true; clearTimeout(timer) })
}
