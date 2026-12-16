<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  Fold, Expand, House, Calendar, Aim, Checked, Box, ShoppingCartFull,
  Goods, Shop, User, CreditCard, TrendCharts, Operation, Menu, Lock,
  Document, Monitor, Avatar, DataAnalysis, Setting, Tickets, Bell
} from '@element-plus/icons-vue'

const props = defineProps({
  title: { type: String, default: '' },
  subtitle: { type: String, default: '' },
  nav: { type: Array, default: () => [] },
  brand: { type: String, default: '明亮视光' },
  scope: { type: String, default: 'console' }
})
const route = useRoute()
const collapsed = ref(localStorage.getItem(`ml.${props.scope}.sidebar`) === '1')
watch(collapsed, (value) => localStorage.setItem(`ml.${props.scope}.sidebar`, value ? '1' : '0'))
const iconMap = {
  Fold, Expand, House, Calendar, Aim, Checked, Box, ShoppingCartFull,
  Goods, Shop, User, CreditCard, TrendCharts, Operation, Menu, Lock,
  Document, Monitor, Avatar, DataAnalysis, Setting, Tickets, Bell,
  Workbench: House, Jobs: Operation, Review: Checked, Products: Goods,
  Stores: Shop, Staff: Avatar, Points: CreditCard, Sales: TrendCharts,
  Portal: House, Roles: Lock, Menus: Menu, APIs: Document,
  PermConfig: Setting, InterfacePerm: Document, DataPerm: Lock,
  Audit: Monitor, Redis: Monitor, Tasks: Tickets, Messages: Bell, Key: Lock
}
const groupedNav = computed(() => {
  const groups = []
  for (const item of props.nav) {
    const name = item.group || ''
    let group = groups.find((g) => g.name === name)
    if (!group) { group = { name, items: [] }; groups.push(group) }
    group.items.push(item)
  }
  return groups
})
function isActive(item) {
  return route.path === item.path || (item.path !== '/' && route.path.startsWith(`${item.path}/`))
}
</script>

<template>
  <div class="ml-shell" :class="[`ml-scope-${scope}`, { 'is-collapsed': collapsed }]">
    <aside class="ml-side">
      <RouterLink class="ml-side-brand" to="/">
        <span class="ml-logo" />
        <span v-show="!collapsed" class="ml-side-brand-name">{{ brand }}</span>
      </RouterLink>
      <nav class="ml-nav" :class="{ collapsed }">
        <section v-for="group in groupedNav" :key="group.name || 'default'" class="ml-nav-group">
          <p v-if="group.name && !collapsed" class="ml-nav-group-name">{{ group.name }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.key || item.path"
            :to="item.path"
            class="ml-nav-item"
            :class="{ active: isActive(item) }"
            :aria-label="item.label"
            :title="collapsed ? item.label : undefined"
          >
            <el-icon class="ml-nav-icon"><component :is="iconMap[item.icon] || Document" /></el-icon>
            <span class="ml-nav-label">{{ item.label }}</span>
          </RouterLink>
        </section>
      </nav>
      <button
        class="ml-collapse"
        :aria-label="collapsed ? '展开导航' : '折叠导航'"
        @click="collapsed = !collapsed"
      >
        <el-icon><Expand v-if="collapsed" /><Fold v-else /></el-icon>
      </button>
    </aside>

    <div class="ml-workspace">
      <header class="ml-toolbar">
        <div class="ml-head">
          <h1>{{ title }}</h1>
          <p v-if="subtitle" class="ml-subtitle">{{ subtitle }}</p>
        </div>
        <div class="ml-toolbar-actions">
          <div v-if="$slots.actions" class="ml-actions"><slot name="actions" /></div>
          <div v-if="$slots['top-actions']" class="ml-top-actions"><slot name="top-actions" /></div>
        </div>
      </header>
      <main class="ml-main"><slot /></main>
    </div>
  </div>
</template>

<style scoped>
.ml-shell { --ml-side-width: 212px; min-height: 100vh; background: var(--ml-bg); }
.ml-shell.is-collapsed { --ml-side-width: 68px; }
.ml-side {
  position: fixed; inset: 0 auto 0 0; z-index: 30; width: var(--ml-side-width);
  display: flex; flex-direction: column;
  background: var(--ml-glass);
  backdrop-filter: var(--ml-blur);
  -webkit-backdrop-filter: var(--ml-blur);
  border-right: 1px solid var(--ml-line);
  transition: width var(--ml-mid) var(--ml-ease);
}
.ml-side-brand {
  height: 60px; flex: 0 0 60px; display: flex; align-items: center; gap: 12px;
  padding: 0 20px; color: inherit; text-decoration: none; overflow: hidden;
}
.ml-logo { width: 26px; height: 26px; flex: 0 0 26px; border: 7px solid var(--ml-brand); border-radius: 50%; box-shadow: inset 0 0 0 2px #fff; }
.ml-side-brand-name { font-size: 16px; font-weight: 600; letter-spacing: var(--ml-tracking-title); white-space: nowrap; }
.ml-nav { flex: 1; overflow-y: auto; padding: 12px 10px; }
.ml-nav-group + .ml-nav-group { margin-top: 18px; }
.ml-nav-group-name { margin: 0 12px 6px; color: var(--ml-ink-3); font-size: 11px; line-height: 18px; letter-spacing: var(--ml-tracking-eyebrow); }
.ml-nav-item {
  position: relative; display: flex; align-items: center; gap: 11px;
  min-height: 40px; margin: 1px 0; padding: 0 12px;
  border-radius: var(--ml-radius); color: var(--ml-ink-2);
  text-decoration: none; font-size: 13px; white-space: nowrap;
  transition: background-color var(--ml-fast) var(--ml-ease), color var(--ml-fast) var(--ml-ease);
}
.ml-nav-item:hover { background: var(--ml-surface-2); color: var(--ml-ink); }
.ml-nav-item:active { background: var(--ml-brand-soft); }
.ml-nav-item.active { background: var(--ml-brand-soft); color: var(--ml-brand); font-weight: 600; }
.ml-nav-item.active::before {
  content: ''; position: absolute; left: -10px; top: 9px; bottom: 9px;
  width: 3px; border-radius: 2px; background: var(--ml-brand);
}
.ml-nav-icon { width: 18px; flex: 0 0 18px; font-size: 17px; }
.ml-nav-label { overflow: hidden; text-overflow: ellipsis; }
.is-collapsed .ml-nav-item { justify-content: center; padding: 0; }
.is-collapsed .ml-nav-label { display: none; }
.is-collapsed .ml-nav-item.active::before { left: -10px; }
.ml-collapse {
  display: grid; place-items: center; height: 46px; border: 0;
  border-top: 1px solid var(--ml-line); background: transparent;
  color: var(--ml-ink-3); font-size: 15px; cursor: pointer;
  transition: color var(--ml-fast) var(--ml-ease);
}
.ml-collapse:hover { color: var(--ml-brand); }
.ml-workspace { min-height: 100vh; margin-left: var(--ml-side-width); transition: margin-left var(--ml-mid) var(--ml-ease); }

/* 单一工具栏：标题在左，动作在右（HIG toolbar 三分区） */
.ml-toolbar {
  position: sticky; top: 0; z-index: 20;
  display: flex; align-items: center; justify-content: space-between; gap: 20px;
  min-height: 64px; padding: 0 24px;
  background: var(--ml-glass);
  backdrop-filter: var(--ml-blur);
  -webkit-backdrop-filter: var(--ml-blur);
  border-bottom: 1px solid var(--ml-line);
}
.ml-head { min-width: 0; }
.ml-head h1 { margin: 0; font-size: 18px; font-weight: 650; letter-spacing: var(--ml-tracking-title); line-height: 1.35; }
.ml-subtitle { margin: 2px 0 0; color: var(--ml-ink-3); font-size: 12px; line-height: 1.5; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ml-toolbar-actions { display: flex; align-items: center; gap: 12px; min-width: 0; }
.ml-actions { display: flex; align-items: center; justify-content: flex-end; gap: 8px; flex-wrap: nowrap; }
.ml-top-actions { display: flex; align-items: center; gap: 10px; padding-left: 12px; border-left: 1px solid var(--ml-line); flex: 0 0 auto; }
.ml-main { width: min(1180px, calc(100% - 48px)); margin: 22px auto; padding-bottom: 40px; }

@media (max-width: 960px) {
  .ml-shell { --ml-side-width: 68px; }
  .ml-side-brand-name, .ml-nav-label, .ml-nav-group-name { display: none; }
  .ml-nav-item { justify-content: center; padding: 0; }
  .ml-toolbar { padding: 8px 16px; flex-wrap: wrap; gap: 8px; }
  .ml-toolbar-actions, .ml-actions, .ml-top-actions { flex-wrap: wrap; max-width: 100%; justify-content: flex-start; }
  .ml-actions :deep(.el-button) { margin: 0; }
  .ml-main { width: calc(100% - 24px); }
  .ml-top-actions { border-left: 0; padding-left: 0; }
}
@media (max-width: 640px) {
  .ml-toolbar { position: static; align-items: flex-start; flex-direction: column; justify-content: center; padding: 12px 16px; }
  .ml-toolbar-actions { width: 100%; flex-wrap: wrap; }
}
</style>
