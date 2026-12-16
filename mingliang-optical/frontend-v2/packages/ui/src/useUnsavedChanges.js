import { computed, onMounted, onUnmounted, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'

export function useUnsavedChanges(snapshot, confirmLeave) {
  const saved = ref(JSON.stringify(snapshot()))
  const dirty = computed(() => saved.value !== JSON.stringify(snapshot()))
  const markSaved = () => { saved.value = JSON.stringify(snapshot()) }
  const confirmDiscard = async () => {
    if (!dirty.value) return true
    try {
      await confirmLeave()
      return true
    } catch {
      return false
    }
  }
  function onBeforeUnload(event) {
    if (!dirty.value) return
    event.preventDefault()
    event.returnValue = ''
  }
  onBeforeRouteLeave(confirmDiscard)
  onMounted(() => window.addEventListener('beforeunload', onBeforeUnload))
  onUnmounted(() => window.removeEventListener('beforeunload', onBeforeUnload))
  return { markSaved, confirmDiscard }
}
