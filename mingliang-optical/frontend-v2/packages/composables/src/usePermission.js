import { computed } from 'vue'

/** 前端只做展示层权限判断，最终裁决仍在服务端。 */
export function usePermission(roles) {
  const roleList = () => {
    const source = typeof roles === 'function' ? roles() : roles?.value ?? roles
    return Array.isArray(source) ? source : []
  }
  const hasAnyRole = (...wanted) => wanted.some((role) => roleList().includes(role))
  const can = computed(() => ({
    any: (...wanted) => hasAnyRole(...wanted),
    all: (...wanted) => wanted.every((role) => roleList().includes(role))
  }))
  return { hasAnyRole, can }
}
