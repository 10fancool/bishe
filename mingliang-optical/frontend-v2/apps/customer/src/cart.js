import { computed, reactive } from 'vue'

/**
 * 配镜清单（本地购物车）。
 * 只存 skuId / 名称 / 规格 / 价格 / 门店，不存处方——
 * 处方必须在结算时从服务端按当前会员重新读取，避免拿到过期的本地副本。
 */
const KEY = 'ml.customer.cart'

function read() {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) || '[]')
    if (!Array.isArray(raw)) return []
    const bySku = new Map()
    for (const row of raw) {
      const skuId = Number(row?.skuId)
      const qty = Number(row?.qty)
      if (!Number.isSafeInteger(skuId) || skuId < 1 || !Number.isSafeInteger(qty) || qty < 1) continue
      const previous = bySku.get(skuId)
      bySku.set(skuId, { ...row, skuId, qty: (previous?.qty ?? 0) + qty })
    }
    return [...bySku.values()]
  } catch {
    return []
  }
}

export const cart = reactive({ items: read() })

function persist() {
  localStorage.setItem(KEY, JSON.stringify(cart.items))
}

export function addToCart(item) {
  const exist = cart.items.find((i) => i.skuId === item.skuId)
  if (exist) {
    exist.qty += 1
  } else {
    cart.items.push({ ...item, qty: 1 })
  }
  persist()
}

export function updateQty(skuId, qty) {
  const item = cart.items.find((i) => i.skuId === skuId)
  if (!item) return
  item.qty = Math.max(1, Number(qty) || 1)
  persist()
}

export function removeItem(skuId) {
  const index = cart.items.findIndex((i) => i.skuId === skuId)
  if (index >= 0) {
    cart.items.splice(index, 1)
    persist()
  }
}

export function clearCart() {
  cart.items = []
  persist()
}

export const cartCount = computed(() => cart.items.reduce((sum, i) => sum + i.qty, 0))
export const cartTotal = computed(() =>
  cart.items.reduce((sum, i) => sum + Number(i.price || 0) * i.qty, 0)
)
