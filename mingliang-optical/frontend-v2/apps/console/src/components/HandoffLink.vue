<script setup>
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'

const props = defineProps({
  to: { type: Object, required: true },
  label: { type: String, required: true },
  canOpen: { type: Boolean, required: true },
  copyLabel: { type: String, required: true }
})
const router = useRouter()

async function copyLink() {
  const link = new URL(router.resolve(props.to).href, location.href).href
  try {
    await navigator.clipboard.writeText(link)
    ElMessage.success('单据链接已复制')
  } catch {
    await ElMessageBox.prompt('复制链接后交给负责处理该单据的同事。', props.copyLabel, {
      inputValue: link,
      showCancelButton: false,
      confirmButtonText: '关闭'
    }).catch(() => {})
  }
}
</script>

<template>
  <RouterLink v-if="canOpen" :to="to" class="handoff-link">{{ label }} →</RouterLink>
  <el-button v-else link type="primary" size="small" @click="copyLink">{{ copyLabel }}</el-button>
</template>

<style scoped>
.handoff-link { display: inline-block; color: var(--ml-brand); font-size: var(--ml-fs-sm); text-decoration: none; }
.handoff-link:hover { text-decoration: underline; }
</style>
