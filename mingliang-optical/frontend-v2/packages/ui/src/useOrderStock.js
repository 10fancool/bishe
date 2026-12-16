import { computed, ref, shallowRef, watch } from 'vue'

export function useOrderStock(api, storeId, getItems, lensType) {
  const catalog = shallowRef(new Map())
  const stock = shallowRef(new Map())
  const loading = ref(false)
  const error = ref('')
  const quantities = computed(() => {
    const total = new Map()
    for (const item of getItems()) {
      const id = Number(item.skuId)
      total.set(id, (total.get(id) || 0) + Number(item.qty))
    }
    return total
  })
  const skuKey = computed(() => [...quantities.value.keys()].sort((a, b) => a - b).join(','))
  const requiresPrescription = computed(() => lensType.value === 'CUSTOM' ||
    [...quantities.value.keys()].some(id => catalog.value.get(id)?.category === 'LENS'))
  const problem = computed(() => {
    if (loading.value) return '正在核对门店库存'
    if (error.value) return error.value
    for (const [id, qty] of quantities.value) {
      const name = getItems().find(item => Number(item.skuId) === id)?.name || '该商品'
      if (!catalog.value.has(id)) return `${name}已下架，请从清单移除`
      const available = stock.value.get(id) || 0
      if (available < qty) return `${name}在所选门店仅剩 ${available} 件`
    }
    return ''
  })

  let sequence = 0
  async function refresh() {
    const request = ++sequence
    catalog.value = new Map()
    stock.value = new Map()
    error.value = ''
    const ids = [...quantities.value.keys()]
    loading.value = Boolean(storeId.value && ids.length)
    if (!loading.value) return
    const store = storeId.value
    const batches = []
    for (let start = 0; start < ids.length; start += 100) batches.push(ids.slice(start, start + 100))
    try {
      const [products, inventory] = await Promise.all([
        Promise.all(batches.map(batch => api.publicProduct.specifications(batch))),
        Promise.all(batches.map(batch => api.inventory.availability(store, batch)))
      ])
      if (request !== sequence) return
      catalog.value = new Map(products.flat().map(item => [Number(item.skuId), item]))
      stock.value = new Map(inventory.flat().map(item => [Number(item.skuId), Number(item.available)]))
    } catch {
      if (request === sequence) error.value = '暂时无法核对门店库存，请重试'
    } finally {
      if (request === sequence) loading.value = false
    }
  }

  watch([storeId, skuKey], refresh, { immediate: true, flush: 'sync' })
  return { catalog, requiresPrescription, problem, loading, error, refresh }
}
