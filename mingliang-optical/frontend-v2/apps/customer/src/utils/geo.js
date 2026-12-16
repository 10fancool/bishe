/**
 * 地理计算与坐标系处理。
 *
 * 浏览器 Geolocation 返回 WGS84（GPS 原始坐标），高德/腾讯地图使用 GCJ-02（火星坐标）。
 * 直接把 WGS84 画到 GCJ-02 地图上，点位会偏移数百米——在厦门约 300~500 米，
 * 足以把「最近的店」算成隔壁那家。所以显示与测距前必须统一到 GCJ-02。
 */

const PI = Math.PI
const A = 6378245.0
const EE = 0.00669342162296594323

/** 粗略判断是否在中国境外：境外不做偏移 */
function outOfChina(lng, lat) {
  return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
}

function transformLat(x, y) {
  let ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(y * PI) + 40.0 * Math.sin((y / 3.0) * PI)) * 2.0) / 3.0
  ret += ((160.0 * Math.sin((y / 12.0) * PI) + 320 * Math.sin((y * PI) / 30.0)) * 2.0) / 3.0
  return ret
}

function transformLng(x, y) {
  let ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(x * PI) + 40.0 * Math.sin((x / 3.0) * PI)) * 2.0) / 3.0
  ret += ((150.0 * Math.sin((x / 12.0) * PI) + 300.0 * Math.sin((x / 30.0) * PI)) * 2.0) / 3.0
  return ret
}

/** WGS84 → GCJ-02 */
export function wgs84ToGcj02(lng, lat) {
  if (outOfChina(lng, lat)) return [lng, lat]
  let dLat = transformLat(lng - 105.0, lat - 35.0)
  let dLng = transformLng(lng - 105.0, lat - 35.0)
  const radLat = (lat / 180.0) * PI
  let magic = Math.sin(radLat)
  magic = 1 - EE * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180.0) / (((A * (1 - EE)) / (magic * sqrtMagic)) * PI)
  dLng = (dLng * 180.0) / ((A / sqrtMagic) * Math.cos(radLat) * PI)
  return [lng + dLng, lat + dLat]
}

/** 球面距离（米）。用 GCJ-02 或统一 WGS84 计算均可，前提是两点同系 */
export function distanceMeters(lng1, lat1, lng2, lat2) {
  const R = 6371000
  const toRad = (v) => (v * PI) / 180
  const dLat = toRad(lat2 - lat1)
  const dLng = toRad(lng2 - lng1)
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)))
}

export function formatDistance(meters) {
  if (meters === null || meters === undefined || Number.isNaN(meters)) return '—'
  if (meters < 1000) return `${Math.round(meters)} m`
  return `${(meters / 1000).toFixed(1)} km`
}

/**
 * 浏览器定位。统一返回结构化结果，让调用方自己决定降级方式：
 * - denied：用户拒绝或浏览器禁用了定位
 * - unavailable：设备不支持或无信号
 * - timeout：超时
 */
export function locate(options = {}) {
  return new Promise((resolve) => {
    if (!('geolocation' in navigator)) {
      resolve({ ok: false, reason: 'unavailable', message: '当前浏览器不支持定位' })
      return
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const [lng, lat] = wgs84ToGcj02(pos.coords.longitude, pos.coords.latitude)
        resolve({
          ok: true,
          lng,
          lat,
          accuracy: pos.coords.accuracy,
          source: [pos.coords.longitude, pos.coords.latitude]
        })
      },
      (err) => {
        const map = {
          1: { reason: 'denied', message: '你拒绝了定位授权，可以手动从列表选择门店' },
          2: { reason: 'unavailable', message: '暂时无法获取位置，可以手动从列表选择门店' },
          3: { reason: 'timeout', message: '定位超时，可以手动从列表选择门店' }
        }
        resolve({ ok: false, ...(map[err.code] || map[2]) })
      },
      {
        enableHighAccuracy: false,
        timeout: options.timeout || 8000,
        maximumAge: options.maximumAge || 60000
      }
    )
  })
}
