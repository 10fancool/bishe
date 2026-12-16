<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * 门店地图。
 *
 * 地图服务：高德地图 JS API 2.0（国内合规底图，GCJ-02 坐标系）。
 * Key 由使用者在本地 .env 配置 VITE_AMAP_KEY；代码里不预置任何可用 Key。
 * 未配置 Key、SDK 加载失败或底图瓦片超时未就绪时，自动降级为按经纬度
 * 比例绘制的示意图，门店、顾客位置与距离仍然可用——预约流程不因地图不可用而中断。
 */
const AMAP_KEY = import.meta.env.VITE_AMAP_KEY || '请到高德开放平台申请 Web端(JS API) Key 后替换此占位符'
const AMAP_SECURITY = import.meta.env.VITE_AMAP_SECURITY_CODE || ''

const props = defineProps({
  stores: { type: Array, default: () => [] },
  user: { type: Object, default: null },
  locating: { type: Boolean, default: false },
  height: { type: String, default: '320px' }
})
const emit = defineEmits(['pick', 'locate'])

const mapEl = ref(null)
const sdkReady = ref(false)
const fallback = ref(false)
const sdkError = ref('')
const staticFailed = ref(false)

let map = null
let overlays = []
let tileTimer = null
let sdkPromise = null

const hasKey = computed(() => Boolean(AMAP_KEY) && !AMAP_KEY.includes('请') && AMAP_KEY.length > 12)
const useRealMap = computed(() => hasKey.value && sdkReady.value && !fallback.value)

function hasCoord(s) {
  return s && s.longitude != null && s.latitude != null
}

/** 门店名去掉品牌前缀，地图标签只需要「中华城店」 */
function shortName(name) {
  if (!name) return ''
  const cut = String(name).split('·')
  return (cut.length > 1 ? cut[cut.length - 1] : String(name)).trim()
}

function esc(text) {
  return String(text ?? '').replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;'
  }[c]))
}

/**
 * 高德 SDK 只加载一次。
 * 安全密钥必须在 SDK 之前挂到 window._AMapSecurityConfig，否则服务类请求返回 INVALID_USER_SCODE。
 */
function loadSdk() {
  if (window.AMap) return Promise.resolve(window.AMap)
  if (sdkPromise) return sdkPromise

  sdkPromise = new Promise((resolve, reject) => {
    if (AMAP_SECURITY) {
      window._AMapSecurityConfig = { securityJsCode: AMAP_SECURITY }
    }
    const script = document.createElement('script')
    script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(AMAP_KEY)}&plugin=AMap.Scale`
    script.async = true
    script.onload = () => (window.AMap ? resolve(window.AMap) : reject(new Error('高德地图 SDK 未就绪')))
    script.onerror = () => {
      sdkPromise = null
      reject(new Error('高德地图 SDK 加载失败，请检查网络或 Key 是否有效'))
    }
    document.head.appendChild(script)
  })
  return sdkPromise
}

async function initMap() {
  if (!hasKey.value) {
    fallback.value = true
    return
  }
  try {
    await loadSdk()
    sdkReady.value = true
    await nextTick()
    buildMap()
  } catch (e) {
    fallback.value = true
    sdkError.value = e.message
  }
}

function center() {
  if (props.user) return { lng: props.user.lng, lat: props.user.lat }
  const first = props.stores.find(hasCoord)
  return first
    ? { lng: Number(first.longitude), lat: Number(first.latitude) }
    : { lng: 118.0894, lat: 24.4798 } // 厦门本岛中心（筼筜湖一带），兜底视野
}

function buildMap() {
  if (!mapEl.value || map) return
  const AMap = window.AMap
  const c = center()

  map = new AMap.Map(mapEl.value, {
    zoom: 12,
    center: [c.lng, c.lat],
    viewMode: '2D',
    resizeEnable: true,
    showLabel: true
  })

  // 瓦片正常铺开后会触发 complete；迟迟不触发说明 Key 平台类型不符或域名白名单未放行
  map.on('complete', () => {
    if (tileTimer) {
      clearTimeout(tileTimer)
      tileTimer = null
    }
  })
  tileTimer = setTimeout(() => {
    if (!map) return
    fallback.value = true
    sdkError.value = '高德底图未加载：请确认 Key 类型为「Web端(JS API)」且已配置域名白名单'
    destroyMap()
  }, 8000)

  try {
    map.addControl(new AMap.Scale({ position: 'LB' }))
  } catch {
    // 比例尺属于增强项，缺失不影响主流程
  }

  render()
}

function clearOverlays() {
  overlays.forEach((o) => o.setMap && o.setMap(null))
  overlays = []
}

/** 标签在上、圆点在下，anchor 取 bottom-center 让圆点正好压住门店坐标 */
function pinHtml(store) {
  const nearest = Boolean(store.isNearest)
  const color = nearest ? '#b45309' : '#0f766e'
  const dist = store.distanceText && store.distanceText !== '—' ? esc(store.distanceText) : ''
  const badge = nearest
    ? '<span style="padding:0 4px;border-radius:4px;background:#fef3c7;color:#b45309;font-size:10px;">最近</span>'
    : ''

  return `
    <div style="display:flex;flex-direction:column;align-items:center;">
      <div style="display:flex;align-items:center;gap:3px;padding:2px 7px;border-radius:999px;background:#fff;
                  border:1px solid ${nearest ? '#f59e0b' : '#d6d3d1'};box-shadow:0 2px 6px rgba(0,0,0,.14);
                  font-size:11px;line-height:1.6;color:#1c1917;white-space:nowrap;">
        ${badge}<span style="font-weight:${nearest ? 600 : 400}">${esc(shortName(store.storeName))}</span>
        ${dist ? `<span style="color:#78716c">${dist}</span>` : ''}
      </div>
      <div style="width:2px;height:5px;background:${color};opacity:.5;"></div>
      <div style="width:${nearest ? 16 : 13}px;height:${nearest ? 16 : 13}px;border-radius:50%;background:${color};
                  border:2px solid #fff;box-shadow:0 1px 4px rgba(0,0,0,.28);"></div>
    </div>`
}

/**
 * 「我的位置」标注：门店是白底细边框的胶囊，自己是实心蓝底胶囊，
 * 一眼就能分开「我在哪」和「店在哪」。小圆点带一圈淡蓝底色，
 * 与定位精度圈同色，不用图例解释。
 */
function meHtml() {
  return `
    <div style="display:flex;flex-direction:column;align-items:center;">
      <div style="padding:2px 9px;border-radius:999px;background:#1d4ed8;color:#fff;
                  box-shadow:0 2px 6px rgba(29,78,216,.3);font-size:11px;font-weight:600;
                  line-height:1.6;white-space:nowrap;">我的位置</div>
      <div style="width:2px;height:5px;background:#1d4ed8;opacity:.55;"></div>
      <div style="position:relative;width:20px;height:20px;">
        <div style="position:absolute;inset:0;border-radius:50%;background:rgba(29,78,216,.16);"></div>
        <div style="position:absolute;inset:4px;border-radius:50%;background:#1d4ed8;
                    border:2px solid #fff;box-shadow:0 1px 4px rgba(0,0,0,.3);"></div>
      </div>
    </div>`
}

function render() {
  if (!map) return
  const AMap = window.AMap
  clearOverlays()

  const stores = props.stores.filter(hasCoord)
  // 只把标注点交给 setFitView：Circle 参与取景会把视野放大到精度圈范围
  const fitTargets = []

  stores.forEach((s) => {
    const marker = new AMap.Marker({
      position: [Number(s.longitude), Number(s.latitude)],
      anchor: 'bottom-center',
      zIndex: s.isNearest ? 120 : 100,
      content: pinHtml(s),
      title: s.storeName,
      extData: { storeId: s.storeId }
    })
    marker.on('click', () => emit('pick', s.storeId))
    marker.setMap(map)
    overlays.push(marker)
    fitTargets.push(marker)
  })

  if (props.user) {
    if (props.user.accuracy) {
      const ring = new AMap.Circle({
        center: [props.user.lng, props.user.lat],
        radius: Math.min(Number(props.user.accuracy), 500),
        strokeColor: '#1d4ed8',
        strokeOpacity: 0.35,
        strokeWeight: 1,
        fillColor: '#1d4ed8',
        fillOpacity: 0.08
      })
      ring.setMap(map)
      overlays.push(ring)
    }

    // 与门店标注同样用 bottom-center：圆点压在坐标上，标签浮在上方
    const me = new AMap.Marker({
      position: [props.user.lng, props.user.lat],
      anchor: 'bottom-center',
      zIndex: 150,
      title: '我的位置',
      content: meHtml()
    })
    me.setMap(map)
    overlays.push(me)
    fitTargets.push(me)
  }

  // 视野覆盖全部门店与顾客；maxZoom 防止两家店很近时直接怼到街道级别
  if (fitTargets.length) {
    map.setFitView(fitTargets, false, [60, 60, 60, 60], 14)
  }
}

function destroyMap() {
  if (tileTimer) {
    clearTimeout(tileTimer)
    tileTimer = null
  }
  clearOverlays()
  if (map) {
    map.destroy()
    map = null
  }
}

/**
 * 静态地图兜底：JS API 不可用时（常见原因是 Key 的平台类型是「Web服务」而非「Web端(JS API)」），
 * 用同一把 Key 调高德静态地图，至少给出真实底图与门店位置，而不是一张网格示意图。
 * 代价是不可交互，因此门店选择仍以列表为准。
 */
const staticUrl = computed(() => {
  if (!hasKey.value) return ''
  const stores = props.stores.filter(hasCoord)
  if (stores.length === 0) return ''

  const nearestId = props.stores.find((s) => s.isNearest)?.storeId
  const labels = ['A', 'B', 'C', 'D', 'E', 'F']
  // 最近门店排第一位，标签固定为 A，和列表里的「最近可约」对得上
  const ordered = [...stores].sort((a, b) => {
    if (a.storeId === nearestId) return -1
    if (b.storeId === nearestId) return 1
    return 0
  })

  const markers = ordered
    .slice(0, labels.length)
    .map((s, i) => {
      const near = s.storeId === nearestId
      const size = near ? 'large' : 'mid'
      const color = near ? '0xb45309' : '0x0f766e'
      return `${size},${color},${labels[i]}:${Number(s.longitude).toFixed(6)},${Number(s.latitude).toFixed(6)}`
    })

  // 静态图里没有 DOM，只能给单字标签：「我」与可缩放地图上的「我的位置」对得上
  if (props.user) {
    markers.push(`mid,0x1d4ed8,我:${Number(props.user.lng).toFixed(6)},${Number(props.user.lat).toFixed(6)}`)
  }

  const lngs = stores.map((s) => Number(s.longitude))
  const lats = stores.map((s) => Number(s.latitude))
  if (props.user) {
    lngs.push(props.user.lng)
    lats.push(props.user.lat)
  }
  const minLng = Math.min(...lngs)
  const maxLng = Math.max(...lngs)
  const minLat = Math.min(...lats)
  const maxLat = Math.max(...lats)
  const centerLng = ((minLng + maxLng) / 2).toFixed(6)
  const centerLat = ((minLat + maxLat) / 2).toFixed(6)

  // 静态图不能自动取景，只能自己算缩放：让所有点位落在画布 80% 范围内。
  // 固定 zoom 会把 SM广场、集美万达这类跨区门店裁出画面。
  // 实测高德静态图同一 zoom 的覆盖范围比 Web 墨卡托理论值更小，故再降一级留出余量。
  const latRad = (Number(centerLat) * Math.PI) / 180
  const spanLatM = (maxLat - minLat) * 111320
  const spanLngM = (maxLng - minLng) * 111320 * Math.cos(latRad)
  const needMetersPerPx = Math.max(spanLatM / (400 * 0.8), spanLngM / (750 * 0.8))
  const fitZoom = Math.floor(
    Math.log2((156543 * Math.cos(latRad)) / Math.max(needMetersPerPx, 1))
  )
  const zoom = Math.max(9, Math.min(13, fitZoom - 1))

  return (
    'https://restapi.amap.com/v3/staticmap' +
    `?location=${centerLng},${centerLat}&zoom=${zoom}&size=750*400&scale=2` +
    `&markers=${encodeURIComponent(markers.join('|'))}` +
    `&key=${encodeURIComponent(AMAP_KEY)}`
  )
})

/** 示意图坐标：按经纬度包围盒映射成百分比，保持相对方位 */
const schematic = computed(() => {
  const stores = props.stores.filter(hasCoord)
  if (stores.length === 0) return []
  const lngs = stores.map((s) => Number(s.longitude))
  const lats = stores.map((s) => Number(s.latitude))
  if (props.user) {
    lngs.push(props.user.lng)
    lats.push(props.user.lat)
  }
  const minLng = Math.min(...lngs)
  const maxLng = Math.max(...lngs)
  const minLat = Math.min(...lats)
  const maxLat = Math.max(...lats)
  const spanLng = maxLng - minLng || 0.01
  const spanLat = maxLat - minLat || 0.01

  const items = stores.map((s) => ({
    id: s.storeId,
    name: shortName(s.storeName),
    dist: s.distanceText && s.distanceText !== '—' ? s.distanceText : '',
    nearest: Boolean(s.isNearest),
    x: 12 + ((Number(s.longitude) - minLng) / spanLng) * 76,
    y: 82 - ((Number(s.latitude) - minLat) / spanLat) * 64
  }))

  if (props.user) {
    items.push({
      id: 'me',
      name: '我的位置',
      dist: '',
      me: true,
      x: 12 + ((props.user.lng - minLng) / spanLng) * 76,
      y: 82 - ((props.user.lat - minLat) / spanLat) * 64
    })
  }
  return items
})

onMounted(initMap)
watch(() => [props.stores, props.user], () => render(), { deep: true })
onBeforeUnmount(destroyMap)

/** 底图状态用一句话说清楚，避免用户以为是网络问题 */
const hintText = computed(() => {
  if (!hasKey.value) return '示意地图：配置 VITE_AMAP_KEY 后显示真实地图'
  if (!fallback.value) {
    return staticUrl.value ? '可以先看这张图，可缩放的地图正在加载…' : '地图加载中…'
  }
  if (staticUrl.value && !staticFailed.value) {
    return props.user
      ? '静态地图：「我」是你的位置；Key 需为「Web端(JS API)」类型才可缩放拖动'
      : '静态地图：Key 需为「Web端(JS API)」类型才可缩放拖动'
  }
  return sdkError.value || '高德底图不可用，已降级为示意图'
})
</script>

<template>
  <div class="map-wrap" :style="{ height }">
    <div v-if="useRealMap" ref="mapEl" class="map" />
    <div v-else-if="staticUrl && !staticFailed" class="static-map">
      <img loading="lazy" decoding="async" :src="staticUrl" alt="门店分布静态地图" @error="staticFailed = true" />
      <p v-if="staticFailed" class="static-tip">静态底图也不可用，请检查 Key 与网络</p>
    </div>
    <div v-else class="schematic">
      <div class="grid" />
      <component
        :is="p.me ? 'div' : 'button'"
        v-for="p in schematic"
        :key="p.id"
        class="pin"
        :class="{ nearest: p.nearest, me: p.me }"
        :style="{ left: `${p.x}%`, top: `${p.y}%` }"
        :title="p.name"
        @click="!p.me && emit('pick', p.id)"
      >
        <span class="label">
          <span v-if="p.nearest" class="badge">最近</span>{{ p.name }}
          <em v-if="p.dist">{{ p.dist }}</em>
        </span>
        <span class="dot" />
      </component>
      <p v-if="schematic.length === 0" class="empty">暂无门店坐标</p>
    </div>

    <!-- 没有定位时地图里给一个入口：定位入口不该只藏在页面顶栏 -->
    <button v-if="!user" type="button" class="locate" :disabled="locating" @click="emit('locate')">
      <svg viewBox="0 0 16 16" width="13" height="13" aria-hidden="true">
        <circle cx="8" cy="8" r="3.2" fill="none" stroke="currentColor" stroke-width="1.5" />
        <path
          d="M8 1.2v2.1M8 12.7v2.1M1.2 8h2.1M12.7 8h2.1"
          stroke="currentColor"
          stroke-width="1.5"
          stroke-linecap="round"
        />
      </svg>
      <span>{{ locating ? '定位中…' : '显示我的位置' }}</span>
    </button>

    <div v-if="!useRealMap" class="hint">{{ hintText }}</div>
  </div>
</template>

<style scoped>
.map-wrap {
  position: relative;
  width: 100%;
  border: 1px solid var(--ml-line);
  border-radius: var(--ml-radius-lg);
  overflow: hidden;
  background: var(--ml-surface-2);
}

.map {
  width: 100%;
  height: 100%;
}

.static-map {
  position: relative;
  width: 100%;
  height: 100%;
  background: #eef2f1;
}

.static-map img {
  width: 100%;
  height: 100%;
  /* 静态图比例（2:1）和地图框不一致：contain 会留出浅色边，但保证「我」和门店
     不会被 cover 裁掉——静态图本来就不能缩放，再裁掉点位等于看不见 */
  object-fit: contain;
  display: block;
}

.static-tip {
  position: absolute;
  inset: 0;
  margin: 0;
  display: grid;
  place-items: center;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}

.schematic {
  position: relative;
  width: 100%;
  height: 100%;
}

.grid {
  position: absolute;
  inset: 0;
  background-image: linear-gradient(var(--ml-line) 1px, transparent 1px),
    linear-gradient(90deg, var(--ml-line) 1px, transparent 1px);
  background-size: 40px 40px;
  opacity: 0.5;
}

.pin {
  position: absolute;
  transform: translate(-50%, -100%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  border: none;
  background: none;
  padding: 0;
  cursor: pointer;
  transition: transform var(--ml-fast) var(--ml-ease);
}

.pin:not(.me):hover {
  transform: translate(-50%, -100%) translateY(-2px);
}

.pin:not(.me):active {
  transform: translate(-50%, -100%) scale(0.95);
}

.pin.me {
  cursor: default;
}

.dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: var(--ml-brand);
  border: 2px solid #fff;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.2);
}

.pin.nearest .dot {
  width: 16px;
  height: 16px;
  background: var(--ml-warning);
}

.pin.me .dot {
  background: var(--ml-info);
}

/* 示意图里「我的位置」也用实心蓝底，与可缩放地图上的标注保持同一套视觉 */
.pin.me .label {
  background: var(--ml-info);
  border-color: var(--ml-info);
  color: var(--ml-ink-inverse);
  font-weight: 600;
}

.label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: var(--ml-ink-2);
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--ml-line);
  padding: 1px 6px;
  border-radius: 999px;
  white-space: nowrap;
}

.badge {
  padding: 0 4px;
  border-radius: 4px;
  background: #fef3c7;
  color: #b45309;
  font-size: 10px;
}

.label em {
  font-style: normal;
  color: var(--ml-ink-3);
}

.hint {
  position: absolute;
  left: 10px;
  bottom: 10px;
  font-size: 11px;
  color: var(--ml-ink-3);
  background: rgba(255, 255, 255, 0.9);
  padding: 3px 8px;
  border-radius: 4px;
}

/* 地图内的定位入口：右上角，避开左下角的高德比例尺与版权信息 */
.locate {
  position: absolute;
  top: 10px;
  right: 10px;
  /* 高德把标注层放在 z-index 120，入口要压在标注之上，否则被门店标签盖住点不到 */
  z-index: 200;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 12px;
  border: 1px solid var(--ml-line-strong);
  border-radius: var(--ml-radius-pill);
  background: var(--ml-surface);
  color: var(--ml-info);
  font-size: var(--ml-fs-xs);
  font-weight: 500;
  cursor: pointer;
  box-shadow: var(--ml-shadow-1);
  transition: background-color var(--ml-fast) var(--ml-ease),
    transform var(--ml-fast) var(--ml-ease);
}

.locate:hover:not(:disabled) {
  background: var(--ml-info-soft);
}

.locate:active:not(:disabled) {
  transform: scale(0.97);
}

.locate:disabled {
  color: var(--ml-ink-3);
  cursor: default;
}

.empty {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  font-size: var(--ml-fs-sm);
  color: var(--ml-ink-3);
}
</style>
