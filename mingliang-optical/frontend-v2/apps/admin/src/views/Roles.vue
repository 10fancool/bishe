<script setup>
/**
 * 角色与菜单授权（平台视角）：FR-OPS-07 落点。
 *
 * 演示要点（答辩可直接用）：
 * 1. 在这里撤掉某角色的菜单授权 → 该角色账号重新登录后导航消失；
 * 2. 管理端路由守卫按 sys_menu.perm 拦截，直接输 URL 也进不去；
 * 3. SYS_ADMIN 角色行只读，避免把平台治理权限配坏。
 */
import { nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { roleName } from '@ml/shared'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const rows = ref([])

const drawerVisible = ref(false)
const currentRole = ref(null)
const menuTree = ref([])
const menuTreeRef = ref(null)
const checkedIds = ref([])
const saving = ref(false)

async function load() {
  loading.value = true
  failed.value = ''
  try {
    rows.value = (await api.roles.roles()) || []
  } catch (error) {
    failed.value = error?.message || '角色列表加载失败'
    rows.value = []
  } finally {
    loading.value = false
  }
}

onMounted(load)

function buildTree(menus) {
  const map = {}
  const roots = []
  for (const menu of menus) {
    map[menu.id] = { ...menu, children: [] }
  }
  for (const menu of menus) {
    const node = map[menu.id]
    if (menu.parentId && map[menu.parentId]) {
      map[menu.parentId].children.push(node)
    } else {
      roots.push(node)
    }
  }
  return roots
}

async function openMenus(row) {
  currentRole.value = row
  drawerVisible.value = true
  try {
    const [menus, ids] = await Promise.all([
      api.roles.menus(),
      api.roles.roleMenus(row.id)
    ])
    menuTree.value = buildTree(menus || [])
    checkedIds.value = ids || []
    // default-checked-keys 只在树首次渲染时生效，切换角色必须显式重设勾选，
    // 否则会带着上一个角色的勾选保存，误覆盖菜单授权。
    await nextTick()
    menuTreeRef.value?.setCheckedKeys(checkedIds.value)
  } catch (error) {
    ElMessage.error(error?.message || '菜单加载失败')
  }
}

async function save() {
  if (!currentRole.value) return
  try {
    await ElMessageBox.confirm(
      `确认把「${roleName(currentRole.value.code)}」的菜单授权更新为 ${checkedIds.value.length} 项？撤销后该角色账号重新登录即生效。`,
      '更新菜单授权',
      { type: 'warning', confirmButtonText: '确认更新' }
    )
  } catch {
    return
  }
  saving.value = true
  try {
    await api.roles.updateRoleMenus(currentRole.value.id, checkedIds.value)
    ElMessage.success('菜单授权已更新，下一次登录/刷新菜单即生效')
    drawerVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table v-else v-loading="loading" :data="rows" row-key="id" empty-text="暂无角色">
        <el-table-column label="角色码" width="150">
          <template #default="{ row }">
            <b class="ml-num">{{ row.code }}</b>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="名称" width="120" />
        <el-table-column prop="remark" label="职责说明" min-width="280" />
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-tooltip
              :disabled="row.code !== 'SYS_ADMIN'"
              content="系统管理员角色只读，避免平台治理权限被误配"
              placement="top"
            >
              <span class="action-wrap">
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :disabled="row.code === 'SYS_ADMIN'"
                  @click="openMenus(row)"
                >
                  菜单授权
                </el-button>
              </span>
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="drawerVisible" :title="`菜单授权：${roleName(currentRole?.code)}`" size="420px">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="勾选后保存即生效"
        description="菜单授权只决定导航可见性；接口权限由后端角色码把关。"
        style="margin-bottom: 14px"
      />
      <el-tree
        ref="menuTreeRef"
        :key="currentRole?.id"
        :data="menuTree"
        show-checkbox
        node-key="id"
        :default-checked-keys="checkedIds"
        :props="{ label: 'name', children: 'children' }"
        @check="(node, info) => { checkedIds = info.checkedKeys }"
      />
      <template #footer>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存授权</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.action-wrap {
  display: inline-flex;
  align-items: center;
}
</style>
