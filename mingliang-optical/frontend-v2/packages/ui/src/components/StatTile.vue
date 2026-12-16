<script setup>
/** 数字卡片：数字是主角，标签退为副行；悬停轻抬、按压下沉 */
defineProps({
  label: { type: String, required: true },
  value: { type: [String, Number], default: 0 },
  tone: { type: String, default: 'default' } // default | warning | danger
})
</script>

<template>
  <component :is="$attrs.to ? 'RouterLink' : 'div'" v-bind="$attrs" class="tile" :class="`tone-${tone}`">
    <strong class="value ml-num">{{ value }}</strong>
    <span class="label">{{ label }}</span>
  </component>
</template>

<style scoped>
.tile {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--ml-gap-4) var(--ml-gap-5);
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  text-decoration: none;
  color: inherit;
  transition: transform var(--ml-fast) var(--ml-ease),
    border-color var(--ml-fast) var(--ml-ease),
    box-shadow var(--ml-fast) var(--ml-ease);
}

.tile:hover {
  transform: translateY(-1px);
  border-color: var(--ml-brand-line);
  box-shadow: var(--ml-shadow-2);
}

.tile:active {
  transform: scale(0.985);
}

.value {
  font-size: 30px;
  font-weight: 600;
  letter-spacing: var(--ml-tracking-title);
  line-height: 1.1;
}

.label {
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.tone-warning .value { color: var(--ml-warning); }
.tone-danger .value { color: var(--ml-danger); }
</style>
