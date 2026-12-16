import { ref } from 'vue'

/**
 * 顾客选中的取镜 / 选品门店。
 *
 * 门店是下单与库存查询的必要参数，之前 Shop 写死 storeId=1，
 * 换了门店商品库存也不会变。这里统一持久化到 localStorage：
 * 选镜页与结算页读同一个 key，避免两页选的门店不一致。
 */
export const STORE_KEY = 'ml.customer.store'

export function readStoreId() {
  try {
    const id = Number(localStorage.getItem(STORE_KEY))
    return Number.isFinite(id) && id > 0 ? id : null
  } catch {
    return null
  }
}

export function saveStoreId(id) {
  const value = Number(id)
  if (!Number.isFinite(value) || value <= 0) return
  try {
    localStorage.setItem(STORE_KEY, String(value))
  } catch {
    // 隐私模式下 localStorage 可能不可写，门店选择只影响本次会话，不阻断下单
  }
}

/**
 * 全局当前门店。顶栏、选镜页、首页共用同一个 ref：
 * 在顶栏切换门店后，选镜页的商品与库存会立即跟着刷新，
 * 不会再出现「顶栏显示 A 店、页面还在看 B 店库存」。
 */
export const selectedStoreId = ref(readStoreId())

export function selectStore(id) {
  const value = Number(id)
  if (!Number.isFinite(value) || value <= 0) return
  selectedStoreId.value = value
  saveStoreId(value)
}

/** 在门店列表中挑默认门店：优先上次选择，其次第一家 */
export function resolveStoreId(stores, preferredId = readStoreId()) {
  if (!Array.isArray(stores) || stores.length === 0) return null
  if (preferredId && stores.some((s) => Number(s.id) === Number(preferredId))) {
    return Number(preferredId)
  }
  return Number(stores[0].id)
}
