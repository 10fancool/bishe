<script setup>
defineProps({ authed: Boolean, loading: Boolean, cancelling: Boolean, error: String,
  loginTo: Object, records: Array, total: Number, size: Number, page: Number, cancelled: Number,
  hhmm: Function, storeNameOf: Function, optometristNameOf: Function, apptView: Function, canCancel: Function })
const emit = defineEmits(['retry', 'page', 'cancel'])
</script>

<template>
  <section class="panel mine">
    <div class="panel-head">
      <h2>我的预约</h2>
      <RouterLink to="/orders" class="mine-link">我的订单 →</RouterLink>
    </div>

    <p v-if="!authed" class="mine-state">
      登录后可查看你的预约。
      <RouterLink :to="loginTo" class="mine-link">去登录</RouterLink>
    </p>
    <p v-else-if="loading" class="mine-state">正在读取你的预约…</p>
    <p v-else-if="error" class="mine-state">
      预约读取失败：{{ error }}
      <el-button size="small" text type="primary" @click="emit('retry')">重试</el-button>
    </p>
    <p v-else-if="records.length === 0" class="mine-state">
      你还没有预约。选下面的门店和时段就能约上，预约成功后会出现在这里。
    </p>
    <ul v-else class="mine-list">
      <li v-for="a in records" :key="a.id" class="mine-item">
        <div class="mine-when">
          <strong class="ml-num">{{ a.appointDate }}</strong>
          <span class="mine-time ml-num">{{ hhmm(a.startTime) }}</span>
        </div>
        <div class="mine-where">
          <strong>{{ storeNameOf(a.storeId) }}</strong>
          <span class="mine-sub">
            {{ optometristNameOf(a.storeId, a.optometristId) }} · 预约号
            <span class="ml-num">{{ a.appointmentNo }}</span>
          </span>
        </div>
        <span class="mine-tag" :data-tone="apptView(a).tone">{{ apptView(a).label }}</span>
        <el-button v-if="canCancel(a)" :disabled="cancelling" size="small" text type="danger" @click="emit('cancel', a)">
          取消预约
        </el-button>
        <span v-else class="mine-holder" />
      </li>
    </ul>
    <div v-if="total > size" class="mine-pager">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        layout="prev, pager, next, total"
        size="small"
        @current-change="emit('page', $event)"
      />
    </div>
    <p v-if="cancelled" class="mine-more">本页另有 {{ cancelled }} 条已取消预约</p>
  </section>
</template>

<style scoped>
.panel {
  background: var(--ml-surface);
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  overflow: hidden;
}
/* ---------------- 我的预约 ---------------- */
.mine {
  margin: var(--ml-gap-4) 0;
  padding: var(--ml-gap-4);
}

.mine .panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ml-gap-3);
}

.mine .panel-head h2 {
  margin: 0;
  font-size: var(--ml-fs-lg);
  font-weight: 600;
}

.mine-link {
  font-size: var(--ml-fs-sm);
  color: var(--ml-brand);
  text-decoration: none;
}

.mine-link:hover {
  text-decoration: underline;
}

.mine-state {
  margin: var(--ml-gap-3) 0 0;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.mine-list {
  list-style: none;
  margin: var(--ml-gap-3) 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--ml-gap-2);
}

.mine-item {
  display: grid;
  grid-template-columns: 116px minmax(0, 1fr) auto 92px;
  align-items: center;
  gap: var(--ml-gap-3);
  padding: 10px 12px;
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius);
  background: var(--ml-surface-2);
}

.mine-when {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.mine-when strong {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-2);
}

.mine-time {
  font-size: var(--ml-fs-lg);
  font-weight: 600;
  color: var(--ml-ink);
  line-height: 1.2;
}

.mine-where {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.mine-where strong {
  font-size: var(--ml-fs-base);
  font-weight: 500;
  color: var(--ml-ink);
}

.mine-sub {
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.mine-tag {
  justify-self: start;
  padding: 2px 10px;
  border-radius: var(--ml-radius-pill);
  border: 1px solid var(--ml-line);
  background: var(--ml-surface);
  color: var(--ml-ink-2);
  font-size: var(--ml-fs-xs);
  white-space: nowrap;
}

.mine-tag[data-tone='wait'] {
  background: var(--ml-brand-soft);
  border-color: var(--ml-brand-line);
  color: var(--ml-brand);
}

.mine-tag[data-tone='live'] {
  background: var(--ml-success-soft);
  border-color: #bbe3c6;
  color: var(--ml-success);
}

.mine-tag[data-tone='done'],
.mine-tag[data-tone='off'] {
  color: var(--ml-ink-3);
}

.mine-holder {
  width: 92px;
}

.mine-more {
  margin: var(--ml-gap-3) 0 0;
  font-size: var(--ml-fs-xs);
  color: var(--ml-ink-3);
}

.mine-pager {
  display: flex;
  justify-content: center;
  padding-top: var(--ml-gap-3);
}

@media (max-width: 760px) {
  .mine-item {
    grid-template-columns: minmax(86px, 1fr) auto auto;
  }

  .mine-where {
    grid-column: 1 / -1;
    grid-row: 2;
  }

  .mine-holder {
    display: none;
  }
}
</style>
