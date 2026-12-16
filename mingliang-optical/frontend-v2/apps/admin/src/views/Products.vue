<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { api } from '@/session'

const loading = ref(false)
const failed = ref('')
const rows = ref([])
const page = ref(1)
const pageSize = 20
const total = ref(0)
/** 行内异步操作去重：按 spu / sku id 记录进行中的请求，避免重复点击 */
const pending = ref(new Set())
const isPending = (id) => id != null && pending.value.has(id)

const categoryLabel = (code) => ({ FRAME: '镜架', LENS: '镜片' }[code] || code || '—')

const spuVisible = ref(false)
const spuSaving = ref(false)
const uploading = ref(false)
const spuFormRef = ref(null)
const spuForm = reactive(emptySpu())

const spuRules = {
  name: [{ required: true, message: '请填写商品名称', trigger: 'blur' }],
  category: [{ required: true, message: '请选择品类', trigger: 'change' }]
}

const skuDrawer = ref(false)
const skuLoading = ref(false)
const skuFailed = ref('')
const skuSpu = ref(null)
const skuList = ref([])

const skuVisible = ref(false)
const skuSaving = ref(false)
const skuFormRef = ref(null)
const skuForm = reactive(emptySku())

const skuRules = {
  skuCode: [{ required: true, message: '请填写 SKU 编码', trigger: 'blur' }],
  price: [{ required: true, message: '请填写价格', trigger: 'blur' }]
}

const isFrame = computed(() => spuForm.category === 'FRAME')

function emptySpu() {
  return {
    id: null,
    name: '',
    brand: '',
    category: 'FRAME',
    image: '',
    material: '',
    frameShape: '',
    faceFit: '',
    weightG: null,
    frameWidthA: null,
    frameBridgeDbl: null,
    frameHeightB: null,
    status: 1
  }
}

function emptySku() {
  return {
    id: null,
    spuId: null,
    skuCode: '',
    spec: '',
    refractiveIndex: '',
    price: 0,
    status: 1
  }
}

function sizeText(spu) {
  if (!spu) return '—'
  const parts = [spu.frameWidthA, spu.frameBridgeDbl, spu.frameHeightB]
  if (parts.every((value) => value === null || value === undefined || value === '')) return '—'
  return parts.map((value) => (value === null || value === undefined || value === '' ? '—' : value)).join(' / ')
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const data = await api.product.list({ includeOffline: true, page: page.value, size: pageSize })
    rows.value = Array.isArray(data) ? data : data?.list || []
    total.value = Number(data?.total || rows.value.length)
  } catch (error) {
    failed.value = error?.message || '商品加载失败'
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function openSpu(spu) {
  Object.assign(spuForm, emptySpu(), spu ? { ...spu } : {})
  spuForm.status = spu?.status ?? 1
  spuVisible.value = true
}

async function uploadImage(options) {
  const file = options?.file
  if (!file) return
  if (!String(file.type || '').startsWith('image/')) {
    ElMessage.warning('请选择图片文件')
    options?.onError?.(new Error('invalid image'))
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('图片不能超过 5MB')
    options?.onError?.(new Error('too large'))
    return
  }
  uploading.value = true
  try {
    const url = await api.product.uploadImage(file)
    spuForm.image = url
    ElMessage.success('图片已上传')
    options?.onSuccess?.(url)
  } catch (error) {
    ElMessage.error(error?.message || '图片上传失败')
    options?.onError?.(error)
  } finally {
    uploading.value = false
  }
}

async function submitSpu() {
  if (spuSaving.value) return
  const form = spuFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  spuSaving.value = true
  try {
    const payload = {
      name: spuForm.name.trim(),
      brand: spuForm.brand?.trim() || null,
      category: spuForm.category,
      image: spuForm.image || null,
      material: spuForm.material?.trim() || null,
      frameShape: spuForm.frameShape?.trim() || null,
      faceFit: spuForm.faceFit?.trim() || null,
      weightG: spuForm.weightG ?? null,
      frameWidthA: spuForm.category === 'FRAME' ? spuForm.frameWidthA ?? null : null,
      frameBridgeDbl: spuForm.category === 'FRAME' ? spuForm.frameBridgeDbl ?? null : null,
      frameHeightB: spuForm.category === 'FRAME' ? spuForm.frameHeightB ?? null : null,
      status: spuForm.status
    }
    if (spuForm.id) {
      await api.product.update(spuForm.id, payload)
    } else {
      await api.product.create(payload)
    }
    ElMessage.success(spuForm.id ? '商品已更新' : '商品已创建')
    spuVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    spuSaving.value = false
  }
}

async function toggleSpu(row) {
  const spu = row?.spu
  if (!spu || isPending(spu.id)) return
  const next = spu.status === 1 ? 0 : 1
  pending.value.add(spu.id)
  try {
    await ElMessageBox.confirm(
      `确认${next === 1 ? '上架' : '下架'}「${spu.name}」？${next === 0 ? '下架后顾客端不可见。' : ''}`,
      next === 1 ? '上架商品' : '下架商品',
      { type: 'warning', confirmButtonText: next === 1 ? '上架' : '下架' }
    )
  } catch {
    pending.value.delete(spu.id)
    return
  }
  try {
    await api.product.toggle(spu.id, next)
    ElMessage.success(next === 1 ? '商品已上架' : '商品已下架')
    await load()
    if (skuDrawer.value && skuSpu.value?.id === spu.id) {
      skuSpu.value = { id: spu.id, name: spu.name }
      await loadSkus()
    }
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(spu.id)
  }
}

async function openSkus(row) {
  const spu = row?.spu
  if (!spu) return
  skuSpu.value = { id: spu.id, name: spu.name }
  skuDrawer.value = true
  await loadSkus()
}

async function loadSkus() {
  const spuId = skuSpu.value?.id
  if (!spuId) return
  skuLoading.value = true
  skuFailed.value = ''
  try {
    // api.product.skus 只取在售规格（参数名为 storeId，不含 includeOffline），
    // 这里再合并后台列表里带回来的下架规格，保证下架后仍能在抽屉里重新上架。
    const online = await api.product.skus(spuId)
    const cached = rows.value.find((row) => row?.spu?.id === spuId)?.skus || []
    const merged = new Map()
    for (const sku of [...cached, ...(online || [])]) {
      if (sku && sku.id != null) merged.set(sku.id, sku)
    }
    skuList.value = [...merged.values()].sort((a, b) => Number(a.id) - Number(b.id))
  } catch (error) {
    skuFailed.value = error?.message || '规格加载失败'
    skuList.value = []
  } finally {
    skuLoading.value = false
  }
}

function openSku(sku) {
  Object.assign(skuForm, emptySku(), { spuId: skuSpu.value?.id ?? null }, sku ? { ...sku } : {})
  skuForm.price = sku?.price != null ? Number(sku.price) : 0
  skuVisible.value = true
}

async function submitSku() {
  if (skuSaving.value) return
  const form = skuFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  skuSaving.value = true
  try {
    const payload = {
      spuId: skuForm.spuId,
      skuCode: skuForm.skuCode.trim(),
      spec: skuForm.spec?.trim() || null,
      refractiveIndex: skuForm.refractiveIndex?.trim() || null,
      price: Number(skuForm.price),
      status: skuForm.status
    }
    if (skuForm.id) {
      await api.product.updateSku(skuForm.id, payload)
    } else {
      await api.product.createSku(skuForm.spuId, payload)
    }
    ElMessage.success(skuForm.id ? '规格已更新' : '规格已创建')
    skuVisible.value = false
    await load()
    await loadSkus()
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    skuSaving.value = false
  }
}

async function toggleSku(sku) {
  if (!sku || isPending(sku.id)) return
  const next = sku.status === 1 ? 0 : 1
  pending.value.add(sku.id)
  try {
    await ElMessageBox.confirm(
      `确认${next === 1 ? '上架' : '下架'}规格「${sku.skuCode}」？`,
      next === 1 ? '上架规格' : '下架规格',
      { type: 'warning' }
    )
  } catch {
    pending.value.delete(sku.id)
    return
  }
  try {
    await api.product.toggleSku(sku.id, next)
    ElMessage.success(next === 1 ? '规格已上架' : '规格已下架')
    await load()
    await loadSkus()
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  } finally {
    pending.value.delete(sku.id)
  }
}

onMounted(load)
</script>

<template>
  <div class="admin-page">
    <div class="admin-toolbar">
      <div class="admin-actions">
        <el-button :loading="loading" @click="load">刷新</el-button>
        <el-button type="primary" @click="openSpu()">新增商品</el-button>
      </div>
    </div>

    <div class="admin-panel">
      <StateBlock v-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>

      <el-table
        v-else
        v-loading="loading"
        :data="rows"
        row-key="spu.id"
        empty-text="暂无商品"
      >
        <el-table-column label="图片" width="76">
          <template #default="{ row }">
            <img v-if="row.spu?.image" loading="lazy" decoding="async" :src="row.spu.image" class="admin-thumb" alt="" />
            <div v-else class="admin-thumb admin-thumb-empty">无图</div>
          </template>
        </el-table-column>
        <el-table-column label="商品" min-width="200">
          <template #default="{ row }">
            <b>{{ row.spu?.name || '—' }}</b>
            <div class="admin-sub">品牌：{{ row.spu?.brand || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="品类" width="86">
          <template #default="{ row }">{{ categoryLabel(row.spu?.category) }}</template>
        </el-table-column>
        <el-table-column label="材质 / 框型" min-width="150">
          <template #default="{ row }">
            {{ row.spu?.material || '—' }}
            <span class="admin-muted"> / {{ row.spu?.frameShape || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="A / DBL / B (mm)" width="146">
          <template #default="{ row }">
            <span class="ml-num">{{ sizeText(row.spu) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="规格" width="80">
          <template #default="{ row }"><span class="ml-num">{{ row.skus?.length || 0 }}</span> 个</template>
        </el-table-column>
        <el-table-column label="状态" width="86">
          <template #default="{ row }">
            <el-tag :type="row.spu?.status === 1 ? 'success' : 'info'" size="small">
              {{ row.spu?.status === 1 ? '在售' : '下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="232" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openSpu(row.spu)">编辑</el-button>
            <el-button link size="small" @click="openSkus(row)">规格</el-button>
            <el-button
              link
              :type="row.spu?.status === 1 ? 'danger' : 'success'"
              size="small"
              :loading="isPending(row.spu?.id)"
              @click="toggleSpu(row)"
            >
              {{ row.spu?.status === 1 ? '下架' : '上架' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          layout="prev, pager, next, total"
          size="small"
          :page-size="pageSize"
          :current-page="page"
          :total="total"
          :disabled="loading"
          @current-change="(p) => { page = p; load() }"
        />
      </div>
    </div>

    <el-dialog
      v-model="spuVisible"
      :title="spuForm.id ? '编辑商品' : '新增商品'"
      width="620px"
      destroy-on-close
    >
      <el-form ref="spuFormRef" :model="spuForm" :rules="spuRules" label-width="96px">
        <el-form-item label="商品名称" prop="name">
          <el-input v-model="spuForm.name" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="品牌">
          <el-input v-model="spuForm.brand" maxlength="60" placeholder="如 依视路 / 暴龙" />
        </el-form-item>
        <el-form-item label="商品图片">
          <div class="image-field">
            <el-upload
              class="image-upload"
              :show-file-list="false"
              accept="image/jpeg,image/png,image/webp,image/gif"
              :disabled="uploading"
              :http-request="uploadImage"
            >
              <div v-if="spuForm.image" class="image-preview">
                <img :src="spuForm.image" alt="商品图片预览" />
                <span>{{ uploading ? '上传中…' : '点击替换' }}</span>
              </div>
              <div v-else class="image-placeholder">
                {{ uploading ? '上传中…' : '上传商品图片 · jpg / png / webp / gif · ≤5MB' }}
              </div>
            </el-upload>
            <el-button v-if="spuForm.image" link type="danger" @click="spuForm.image = ''">
              移除图片
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="品类" prop="category">
          <el-radio-group v-model="spuForm.category">
            <el-radio value="FRAME">镜架</el-radio>
            <el-radio value="LENS">镜片</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="材质">
          <el-input v-model="spuForm.material" maxlength="60" placeholder="纯钛 / TR90 / 板材 / 合金" />
        </el-form-item>
        <el-form-item v-if="isFrame" label="框型">
          <el-input v-model="spuForm.frameShape" maxlength="60" placeholder="全框方框 / 半框 / 无框" />
        </el-form-item>
        <el-form-item label="适合脸型">
          <el-input v-model="spuForm.faceFit" maxlength="60" placeholder="圆脸 / 方脸 / 长脸 / 鹅蛋脸" />
        </el-form-item>
        <el-form-item label="重量(g)">
          <el-input-number v-model="spuForm.weightG" :min="0" :max="200" :precision="0" />
        </el-form-item>
        <template v-if="isFrame">
          <el-form-item label="镜圈宽 A">
            <el-input-number v-model="spuForm.frameWidthA" :min="0" :max="90" :precision="0" />
            <span class="unit">mm</span>
          </el-form-item>
          <el-form-item label="鼻梁 DBL">
            <el-input-number v-model="spuForm.frameBridgeDbl" :min="0" :max="40" :precision="0" />
            <span class="unit">mm</span>
          </el-form-item>
          <el-form-item label="框高 B">
            <el-input-number v-model="spuForm.frameHeightB" :min="0" :max="70" :precision="0" />
            <span class="unit">mm</span>
          </el-form-item>
        </template>
        <el-form-item label="状态">
          <el-switch
            v-model="spuForm.status"
            :active-value="1"
            :inactive-value="0"
            active-text="在售"
            inactive-text="下架"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="spuVisible = false">取消</el-button>
        <el-button type="primary" :loading="spuSaving" @click="submitSpu">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="skuDrawer" :title="`规格 · ${skuSpu?.name || ''}`" size="620px">
      <div class="drawer-toolbar">
        <span class="admin-muted">SPU <span class="ml-num">#{{ skuSpu?.id }}</span> · 共 <span class="ml-num">{{ skuList.length }}</span> 个规格</span>
        <el-button size="small" type="primary" @click="openSku()">新增规格</el-button>
      </div>

      <StateBlock v-if="skuFailed" state="error" :desc="skuFailed">
        <el-button size="small" @click="loadSkus">重试</el-button>
      </StateBlock>
      <el-table
        v-else
        v-loading="skuLoading"
        :data="skuList"
        size="small"
        empty-text="暂无规格"
      >
        <el-table-column prop="skuCode" label="SKU 编码" min-width="150" />
        <el-table-column prop="spec" label="规格" min-width="120">
          <template #default="{ row }">{{ row.spec || '—' }}</template>
        </el-table-column>
        <el-table-column prop="refractiveIndex" label="折射率" width="82">
          <template #default="{ row }">{{ row.refractiveIndex || '—' }}</template>
        </el-table-column>
        <el-table-column label="价格" width="96">
          <template #default="{ row }">
            <span class="ml-num">¥{{ Number(row.price || 0).toFixed(2) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="76">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '在售' : '下架' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="128" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openSku(row)">改价</el-button>
            <el-button
              link
              :type="row.status === 1 ? 'danger' : 'success'"
              size="small"
              :loading="isPending(row.id)"
              @click="toggleSku(row)"
            >
              {{ row.status === 1 ? '下架' : '上架' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog
      v-model="skuVisible"
      :title="skuForm.id ? '编辑规格 / 改价' : '新增规格'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="skuFormRef" :model="skuForm" :rules="skuRules" label-width="92px">
        <el-form-item label="SKU 编码" prop="skuCode">
          <el-input v-model="skuForm.skuCode" placeholder="如 LENS-167-350 / FRAME-5218" />
        </el-form-item>
        <el-form-item label="规格">
          <el-input v-model="skuForm.spec" placeholder="镜片 -3.50/-1.25，镜架 52□18-145" />
        </el-form-item>
        <el-form-item label="折射率">
          <el-input v-model="skuForm.refractiveIndex" placeholder="镜片填 1.60 / 1.67，镜架留空" />
        </el-form-item>
        <el-form-item label="价格" prop="price">
          <el-input-number v-model="skuForm.price" :min="0.01" :max="99999" :precision="2" :step="10" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch
            v-model="skuForm.status"
            :active-value="1"
            :inactive-value="0"
            active-text="在售"
            inactive-text="下架"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="skuVisible = false">取消</el-button>
        <el-button type="primary" :loading="skuSaving" @click="submitSku">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.image-field {
  width: 100%;
}

.image-upload {
  width: 100%;
}

.image-upload :deep(.el-upload),
.image-upload :deep(.el-upload-dragger) {
  width: 100%;
}

.image-preview {
  position: relative;
  width: 100%;
  height: 170px;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--ml-line);
}

.image-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.image-preview span {
  position: absolute;
  right: 10px;
  bottom: 10px;
  padding: 3px 8px;
  border-radius: 6px;
  background: rgba(16, 24, 40, 0.68);
  color: #fff;
  font-size: 11px;
}

.image-placeholder {
  display: grid;
  place-items: center;
  width: 100%;
  height: 92px;
  border: 1px dashed var(--ml-line-strong);
  border-radius: 10px;
  background: var(--ml-surface-2);
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}

.unit {
  margin-left: 8px;
  color: var(--ml-ink-3);
  font-size: var(--ml-fs-xs);
}

.drawer-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--ml-gap-3);
}
.pager {
  display: flex;
  justify-content: flex-end;
  padding: var(--ml-gap-3) var(--ml-gap-4);
}
</style>
