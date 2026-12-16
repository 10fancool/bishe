/**
 * @typedef {{ skuId: number, category: string, price: number }} CatalogSku
 * @typedef {{ skuId: number, available: number }} StockAvailability
 * @typedef {{ params: Record<string, string | number | undefined> }} Query
 * @typedef {{ get: (path: string, options: Query) => Promise<unknown> }} Http
 */

/**
 * @param {Http} http
 * @param {number[]} skuIds
 * @returns {Promise<CatalogSku[]>}
 */
export async function readSpecifications(http, skuIds) {
  const result = await http.get('/trade/public/products/specifications', { params: { skuIds: skuIds.join(',') } })
  if (!Array.isArray(result)) throw new TypeError('商品规格响应格式有误')
  return result.map((item) => {
    if (!Number.isSafeInteger(item?.skuId) || typeof item.category !== 'string' || typeof item.price !== 'number') {
      throw new TypeError('商品规格响应格式有误')
    }
    return { skuId: item.skuId, category: item.category, price: item.price }
  })
}

/**
 * @param {Http} http
 * @param {number | undefined} storeId
 * @param {number[] | undefined} skuIds
 * @returns {Promise<StockAvailability[]>}
 */
export async function readAvailability(http, storeId, skuIds) {
  const result = await http.get('/inventory/availability', { params: { storeId, skuIds: skuIds?.join(',') } })
  if (!Array.isArray(result)) throw new TypeError('库存响应格式有误')
  return result.map((item) => {
    if (!Number.isSafeInteger(item?.skuId) || !Number.isSafeInteger(item.available) || item.available < 0) {
      throw new TypeError('库存响应格式有误')
    }
    return { skuId: item.skuId, available: item.available }
  })
}
