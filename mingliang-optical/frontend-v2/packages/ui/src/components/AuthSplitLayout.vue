<script setup>
import { computed } from 'vue'

defineProps({
  scope: { type: String, default: 'console' },
  eyebrow: { type: String, default: '明亮视光' },
  title: { type: String, required: true },
  description: { type: String, default: '' },
  steps: { type: Array, default: () => [] }
})

/** 统一入口地址按当前主机动态拼接，避免部署换机后跳转失效；公网演示时回演示入口页 */
const portalUrl = computed(() => {
  const base = (typeof import.meta !== 'undefined' && import.meta.env && import.meta.env.BASE_URL) || '/'
  if (base !== '/') return '/'
  const protocol = typeof location !== 'undefined' && location.protocol ? location.protocol : 'http:'
  const host = typeof location !== 'undefined' && location.hostname ? location.hostname : 'localhost'
  return `${protocol}//${host}:5180`
})
</script>

<template>
  <div class="auth-page" :class="`ml-scope-${scope}`">
    <main class="auth-shell">
      <section class="auth-visual">
        <a class="auth-brand" :href="portalUrl">
          <span class="auth-mark" />明亮视光
        </a>
        <div class="auth-copy">
          <p class="auth-eyebrow">{{ eyebrow }}</p>
          <h1>{{ title }}</h1>
          <p v-if="description" class="auth-description">{{ description }}</p>
          <ol v-if="steps.length" class="auth-steps">
            <li v-for="(step, index) in steps" :key="step">
              <span>{{ String(index + 1).padStart(2, '0') }}</span>{{ step }}
            </li>
          </ol>
        </div>
        <a class="auth-back" :href="portalUrl">
          <el-icon><Back /></el-icon>统一服务入口
        </a>
      </section>
      <section class="auth-form-side">
        <div class="auth-form-wrap"><slot /></div>
      </section>
    </main>
  </div>
</template>

<script>
import { Back } from '@element-plus/icons-vue'
export default {
  components: { Back }
}
</script>

<style scoped>
.auth-page {
  min-height: 100vh;
  padding: 32px;
  display: grid;
  place-items: center;
  background: radial-gradient(circle at 85% 10%, #e3f1ed 0, transparent 34%), #f4f7f6;
}
.auth-shell {
  width: min(1080px, 100%);
  min-height: 620px;
  display: grid;
  grid-template-columns: 45% 55%;
  overflow: hidden;
  border: 1px solid rgba(16, 38, 34, 0.08);
  border-radius: 24px;
  background: #fff;
  box-shadow: 0 24px 70px rgba(16, 38, 34, 0.12);
}
.auth-visual {
  display: flex;
  flex-direction: column;
  padding: 36px 40px;
  color: #fff;
  background: radial-gradient(circle at 85% 20%, rgba(86, 163, 144, 0.28), transparent 35%), #102622;
}
.auth-brand { display: inline-flex; align-items: center; gap: 10px; color: #fff; text-decoration: none; font-size: 18px; font-weight: 600; letter-spacing: var(--ml-tracking-title); }
.auth-mark { width: 26px; height: 26px; border: 7px solid #75bba9; border-radius: 50%; box-shadow: inset 0 0 0 2px #102622; }
.auth-copy { margin: auto 0; }
.auth-eyebrow { margin: 0 0 14px; color: #9ed4c4; font-size: 13px; letter-spacing: var(--ml-tracking-eyebrow); }
.auth-copy h1 { margin: 0; max-width: 360px; font-size: 34px; line-height: 1.35; font-weight: 600; letter-spacing: -0.02em; }
.auth-description { margin: 18px 0 0; color: #bed2cc; font-size: 14px; line-height: 1.8; }
.auth-steps { list-style: none; margin: 36px 0 0; padding: 0; display: grid; gap: 16px; }
.auth-steps li { display: flex; align-items: center; gap: 12px; color: #e4efeb; font-size: 13px; }
.auth-steps span { color: #75bba9; font-family: var(--ml-font-num); font-size: 12px; }
.auth-back { display: inline-flex; align-items: center; gap: 6px; color: #9ed4c4; font-size: 13px; text-decoration: none; transition: color var(--ml-fast) var(--ml-ease); }
.auth-back:hover { color: #fff; }
.auth-form-side { display: flex; flex-direction: column; padding: 42px 56px; }
.auth-form-wrap { width: 100%; max-width: 390px; margin: auto; }
:deep(.login-title) { margin: 0; color: var(--ml-ink); font-size: 26px; font-weight: 650; letter-spacing: var(--ml-tracking-title); }
:deep(.login-subtitle) { margin: 8px 0 26px; color: var(--ml-ink-3); font-size: 13px; line-height: 1.6; }
:deep(.login-submit) { width: 100%; margin-top: 8px; }
:deep(.demo-accounts) { margin-top: 24px; padding-top: 20px; border-top: 1px solid var(--ml-line); }
:deep(.demo-title) { display: block; margin-bottom: 10px; color: var(--ml-ink-3); font-size: 12px; letter-spacing: var(--ml-tracking-eyebrow); }
:deep(.demo-list) { display: grid; gap: 8px; }
:deep(.demo-list button) {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  width: 100%; padding: 10px 12px; border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius); background: var(--ml-surface-2);
  color: var(--ml-ink-2); text-align: left; cursor: pointer;
  transition: border-color var(--ml-fast) var(--ml-ease), background-color var(--ml-fast) var(--ml-ease), transform var(--ml-fast) var(--ml-ease);
}
:deep(.demo-list button:hover) { border-color: var(--ml-brand-line); background: var(--ml-brand-soft); }
:deep(.demo-list button:active) { transform: scale(0.985); }
:deep(.demo-list button span) { color: var(--ml-ink-3); font-size: 12px; text-align: right; }
:deep(.role-denied) { margin-bottom: 18px; }
:deep(.role-denied .el-button) { margin-top: 10px; }
@media (max-width: 900px) {
  .auth-page { padding: 16px; }
  .auth-shell { grid-template-columns: 1fr; min-height: 0; }
  .auth-visual { min-height: 230px; padding: 26px 30px; }
  .auth-copy { margin: 32px 0; }
  .auth-copy h1 { font-size: 26px; }
  .auth-steps, .auth-back { display: none; }
  .auth-form-side { padding: 32px 28px; }
}
@media (max-height: 760px) and (min-width: 901px) {
  .auth-page { padding: 18px; }
  .auth-shell { min-height: 560px; }
  .auth-visual { padding: 28px 34px; }
  .auth-form-side { padding-top: 28px; }
  .auth-steps { margin-top: 24px; gap: 12px; }
}
</style>
