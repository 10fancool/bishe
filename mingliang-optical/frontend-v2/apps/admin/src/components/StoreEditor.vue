<script setup>
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '@/session'

const emit = defineEmits(['saved'])

const storeVisible = ref(false)
const storeSaving = ref(false)
const storeFormRef = ref(null)
const storeForm = reactive(emptyStoreForm())
let baseline
const storeRules = {
  name: [{ required: true, message: '请填写门店名称', trigger: 'blur' }]
}

function emptyStoreForm() {
  return {
    id: null,
    name: '',
    city: '',
    address: '',
    phone: '',
    businessHours: '10:00-21:00',
    longitude: null,
    latitude: null,
    status: 1
  }
}

function openStore(row) {
  Object.assign(storeForm, emptyStoreForm(), row ? { ...row } : {})
  baseline = JSON.stringify(storeForm)
  storeVisible.value = true
}

async function submitStore() {
  if (storeSaving.value) return
  const form = storeFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  storeSaving.value = true
  try {
    const payload = {
      name: storeForm.name.trim(),
      city: storeForm.city?.trim() || null,
      address: storeForm.address?.trim() || null,
      phone: storeForm.phone?.trim() || null,
      businessHours: storeForm.businessHours?.trim() || null,
      longitude: storeForm.longitude ?? null,
      latitude: storeForm.latitude ?? null,
      status: storeForm.status
    }
    if (storeForm.id) {
      await api.store.update(storeForm.id, payload)
      ElMessage.success('门店已更新')
    } else {
      await api.store.create(payload)
      ElMessage.success('门店已创建')
    }
    storeVisible.value = false
    emit('saved')
  } catch (error) {
    ElMessage.error(error?.message || '保存失败')
  } finally {
    storeSaving.value = false
  }
}

function confirmClose(done) {
  if (JSON.stringify(storeForm) === baseline) return done()
  ElMessageBox.confirm('关闭将放弃未保存的门店修改。', '关闭编辑', { type: 'warning' }).then(() => done()).catch(() => {})
}

defineExpose({ open: openStore })
</script>

<template>
  <el-dialog
    v-model="storeVisible"
    :title="storeForm.id ? '编辑门店' : '新增门店'"
    width="600px"
    :before-close="confirmClose"
    destroy-on-close
  >
    <el-form ref="storeFormRef" :model="storeForm" :rules="storeRules" label-width="96px">
      <el-form-item label="门店名称" prop="name">
        <el-input v-model="storeForm.name" maxlength="128" show-word-limit />
      </el-form-item>
      <el-form-item label="城市">
        <el-input v-model="storeForm.city" maxlength="64" placeholder="如 厦门" />
      </el-form-item>
      <el-form-item label="地址">
        <el-input v-model="storeForm.address" maxlength="255" placeholder="详细地址" />
      </el-form-item>
      <el-form-item label="电话">
        <el-input v-model="storeForm.phone" maxlength="32" />
      </el-form-item>
      <el-form-item label="营业时间">
        <el-input v-model="storeForm.businessHours" maxlength="64" placeholder="如 10:00-21:00" />
      </el-form-item>
      <el-form-item label="经度">
        <el-input-number v-model="storeForm.longitude" :precision="6" :step="0.000001" :controls="false" style="width: 100%" />
      </el-form-item>
      <el-form-item label="纬度">
        <el-input-number v-model="storeForm.latitude" :precision="6" :step="0.000001" :controls="false" style="width: 100%" />
      </el-form-item>
      <el-form-item label="状态">
        <el-switch v-model="storeForm.status" :active-value="1" :inactive-value="0" active-text="营业" inactive-text="打烊" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="confirmClose(() => { storeVisible = false })">取消</el-button>
      <el-button type="primary" :loading="storeSaving" @click="submitStore">保存</el-button>
    </template>
  </el-dialog>
</template>
