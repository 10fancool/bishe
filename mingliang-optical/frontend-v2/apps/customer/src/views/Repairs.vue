<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import TopBar from '@/components/TopBar.vue'
import StateBlock from '@ml/ui/components/StateBlock.vue'
import { dateTimeText } from '@ml/shared'
import { api, session } from '@/session'
import { selectedStoreId } from '@/storePref'
import { usePagination } from '@ml/composables'

const REPAIR_TYPES = ['镜架变形', '螺丝松动', '鼻托更换', '镜片崩边', '其他']
const STATUS = { PENDING: '待受理', PROCESSING: '处理中', DONE: '已完成', REJECTED: '未受理' }

const list = ref([])
const { page, size: pageSize, total, reset: resetPage, setTotal } = usePagination()
const loading = ref(true)
const failed = ref('')
const stores = ref([])
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref(null)
const form = reactive({ storeId: null, orderNo: '', type: '螺丝松动', description: '' })
const rules = {
  storeId: [{ required: true, message: '请选择门店', trigger: 'change' }],
  type: [{ required: true, message: '请选择问题类型', trigger: 'change' }],
  description: [{ required: true, message: '请描述具体问题', trigger: 'blur' }]
}

async function load() {
  loading.value = true
  failed.value = ''
  try {
    const result = await api.repair.list({ page: page.value, size: pageSize })
    list.value = result?.list || []
    setTotal(result?.total)
  } catch (e) {
    failed.value = e?.message || '调修记录加载失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.storeId = selectedStoreId.value || stores.value[0]?.id || null
  form.orderNo = ''
  form.type = '螺丝松动'
  form.description = ''
  dialogVisible.value = true
}

async function submit() {
  if (saving.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await api.repair.create({
      storeId: form.storeId,
      orderNo: form.orderNo.trim() || undefined,
      type: form.type,
      description: form.description.trim()
    })
    ElMessage.success('调修申请已提交')
    dialogVisible.value = false
    resetPage()
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '提交失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  load()
  try {
    stores.value = (await api.publicStore.stores()) || []
  } catch { /* 门店名称缺失时不影响列表 */ }
})
</script>

<template>
  <div class="ml-scope-customer">
    <TopBar />
    <main class="wrap">
      <header class="head">
        <div>
          <h1>镜架调修</h1>
          <p class="sub">提交调修申请，并查看门店受理进度与处理说明。</p>
        </div>
        <el-button v-if="session.authed" type="primary" @click="openCreate">申请调修</el-button>
      </header>

      <StateBlock v-if="loading" state="loading" />
      <StateBlock v-else-if="failed" state="error" :desc="failed">
        <el-button size="small" @click="load">重试</el-button>
      </StateBlock>
      <StateBlock v-else-if="!list.length" title="暂无调修记录" desc="镜架变形、螺丝松动等问题可在此提交。">
        <el-button size="small" @click="openCreate">申请调修</el-button>
      </StateBlock>
      <div v-else class="list">
        <article v-for="item in list" :key="item.id" class="card">
          <div class="card-head">
            <strong class="ml-num">{{ item.repairNo }}</strong>
            <el-tag :type="item.status === 'DONE' ? 'success' : item.status === 'REJECTED' ? 'danger' : 'warning'" size="small">
              {{ STATUS[item.status] || item.status }}
            </el-tag>
          </div>
          <dl>
            <div><dt>问题类型</dt><dd>{{ item.type }}</dd></div>
            <div><dt>门店</dt><dd>{{ stores.find(s => Number(s.id) === Number(item.storeId))?.name || `门店 ${item.storeId}` }}</dd></div>
            <div v-if="item.orderNo"><dt>关联订单</dt><dd class="ml-num">{{ item.orderNo }}</dd></div>
            <div><dt>提交时间</dt><dd>{{ dateTimeText(item.createTime) }}</dd></div>
            <div v-if="item.finishTime"><dt>完成时间</dt><dd>{{ dateTimeText(item.finishTime) }}</dd></div>
          </dl>
          <p class="desc">{{ item.description }}</p>
          <p v-if="item.reply" class="reply">门店回复：{{ item.reply }}</p>
        </article>
      </div>
      <div v-if="total > pageSize" class="pager">
        <el-pagination v-model:current-page="page" :page-size="pageSize" :total="total"
          layout="prev, pager, next" size="small" @current-change="load" />
      </div>
    </main>

    <el-dialog v-model="dialogVisible" title="申请镜架调修" width="min(460px, 94vw)" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="门店" prop="storeId">
          <el-select v-model="form.storeId" placeholder="选择门店" style="width: 100%">
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联订单（可选）">
          <el-input v-model="form.orderNo" maxlength="32" placeholder="填写订单号时可关联历史配镜订单" />
        </el-form-item>
        <el-form-item label="问题类型" prop="type">
          <el-select v-model="form.type" style="width: 100%">
            <el-option v-for="type in REPAIR_TYPES" :key="type" :label="type" :value="type" />
          </el-select>
        </el-form-item>
        <el-form-item label="问题描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="4" maxlength="500" show-word-limit
            placeholder="说明镜架变形、松动位置或需要更换的配件" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">提交申请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.wrap { max-width: 900px; margin: 0 auto; padding: var(--ml-gap-5); }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: var(--ml-gap-5); }
h1 { margin: 0; font-size: var(--ml-fs-xl); font-weight: 600; letter-spacing: var(--ml-tracking-title); }
.sub { margin: 6px 0 0; color: var(--ml-ink-3); font-size: 13px; }
.list { display: flex; flex-direction: column; gap: 12px; }
.card { padding: var(--ml-gap-4); border: 1px solid var(--ml-line); border-radius: var(--ml-radius); background: var(--ml-surface); }
.card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
dl { display: grid; grid-template-columns: repeat(auto-fit, minmax(160px, 1fr)); gap: 8px 16px; margin: 12px 0; }
dt { color: var(--ml-ink-3); font-size: 12px; }
dd { margin: 2px 0 0; font-size: 13px; }
.desc, .reply { margin: 8px 0 0; font-size: 13px; line-height: 1.7; white-space: pre-wrap; }
.reply { padding: 8px 10px; border-radius: 8px; background: var(--ml-surface-2); color: var(--ml-ink-2); }
.pager { display: flex; justify-content: center; margin-top: 16px; }
@media (max-width: 640px) { .head { flex-direction: column; } .wrap { padding: 16px; } }
</style>
