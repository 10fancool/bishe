<script setup>
/** 空状态 / 加载态 / 错误态的统一表达：图形先行，文字只保留必要的动作引导 */
defineProps({
  state: { type: String, default: 'empty' }, // empty | loading | error
  title: { type: String, default: '' },
  desc: { type: String, default: '' }
})
</script>

<template>
  <div class="state" :class="state">
    <div class="glyph" aria-hidden="true">
      <span v-if="state === 'loading'" class="spinner" />
      <el-icon v-else-if="state === 'error'"><Warning /></el-icon>
      <el-icon v-else><Files /></el-icon>
    </div>
    <p class="title">{{ title || (state === 'loading' ? '正在加载' : state === 'error' ? '加载失败' : '暂无数据') }}</p>
    <p v-if="desc" class="desc">{{ desc }}</p>
    <div v-if="$slots.default" class="extra"><slot /></div>
  </div>
</template>

<script>
import { Files, Warning } from '@element-plus/icons-vue'
export default {
  components: { Files, Warning }
}
</script>

<style scoped>
.state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 64px var(--ml-gap-4);
  text-align: center;
}

.glyph {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
  font-size: 22px;
}

.spinner {
  width: 18px;
  height: 18px;
  border: 2px solid var(--ml-brand-line);
  border-top-color: var(--ml-brand);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.title {
  margin: 4px 0 0;
  font-size: var(--ml-fs-lg);
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
  color: var(--ml-ink-2);
}

.desc {
  margin: 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
  max-width: 420px;
}

.error .glyph { background: var(--ml-danger-soft); color: var(--ml-danger); }
.error .title { color: var(--ml-danger); }

.extra {
  margin-top: 8px;
}
</style>
