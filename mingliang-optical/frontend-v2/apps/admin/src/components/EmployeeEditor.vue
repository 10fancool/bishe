<script setup>
import { reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, session } from '@/session'

const props = defineProps({ stores: Array, roleOptions: Array })
const emit = defineEmits(['saved'])
const storeName = id => props.stores.find(store => store.id === id)?.name || '门店 ' + id

const createVisible = ref(false)
const createSaving = ref(false)
const createFormRef = ref(null)
const createForm = reactive({
  username: '',
  password: '',
  realName: '',
  phone: '',
  storeId: null,
  roleCodes: ['SALES']
})
const createRules = {
  username: [{ required: true, message: '请填写登录账号', trigger: 'blur' }],
  password: [
    { required: true, message: '请填写初始密码', trigger: 'blur' },
    { min: 8, message: '密码至少 8 位', trigger: 'blur' }
  ],
  realName: [{ required: true, message: '请填写员工姓名', trigger: 'blur' }],
  storeId: [{ required: true, message: '请选择所属门店', trigger: 'change' }],
  roleCodes: [{ required: true, type: 'array', min: 1, message: '至少分配一个岗位', trigger: 'change' }]
}

function openCreate() {
  createForm.username = ''
  createForm.password = ''
  createForm.realName = ''
  createForm.phone = ''
  createForm.storeId = session.user?.storeId || props.stores[0]?.id || null
  createForm.roleCodes = ['SALES']
  createVisible.value = true
}

async function submitCreate() {
  if (createSaving.value) return
  const form = createFormRef.value
  if (!form) return
  try {
    await form.validate()
  } catch {
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认新增员工「${createForm.realName}」（账号 ${createForm.username}，门店 ${storeName(createForm.storeId)}）？初始岗位会按所选岗位分配。`,
      '新增员工确认',
      { type: 'warning', confirmButtonText: '确认新增' }
    )
  } catch {
    return
  }
  createSaving.value = true
  try {
    await api.userAdmin.create({
      username: createForm.username.trim(),
      password: createForm.password,
      realName: createForm.realName.trim(),
      phone: createForm.phone.trim() || null,
      storeId: createForm.storeId,
      roleCodes: createForm.roleCodes
    })
    ElMessage.success('员工账号已创建，可使用该账号登录门店工作台')
    createVisible.value = false
    emit('saved')
  } catch (error) {
    ElMessage.error(error?.message || '新增员工失败')
  } finally {
    createSaving.value = false
  }
}

defineExpose({ open: openCreate })
</script>

<template>
  <el-dialog v-model="createVisible" title="新增员工" width="560px" destroy-on-close>
    <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="96px">
      <el-form-item label="登录账号" prop="username">
        <el-input v-model="createForm.username" maxlength="64" placeholder="例如：sales02" />
      </el-form-item>
      <el-form-item label="初始密码" prop="password">
        <el-input v-model="createForm.password" type="password" show-password maxlength="64" placeholder="至少 6 位，员工首次登录后仍可修改" />
      </el-form-item>
      <el-form-item label="员工姓名" prop="realName">
        <el-input v-model="createForm.realName" maxlength="64" />
      </el-form-item>
      <el-form-item label="手机号">
        <el-input v-model="createForm.phone" maxlength="32" placeholder="选填" />
      </el-form-item>
      <el-form-item label="所属门店" prop="storeId">
        <el-select v-model="createForm.storeId" placeholder="选择门店" style="width: 100%">
          <el-option v-for="store in props.stores" :key="store.id" :label="store.name" :value="store.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="初始岗位" prop="roleCodes">
        <el-select v-model="createForm.roleCodes" multiple placeholder="选择岗位" style="width: 100%">
          <el-option
            v-for="option in props.roleOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createVisible = false">取消</el-button>
      <el-button type="primary" :loading="createSaving" @click="submitCreate">确认新增</el-button>
    </template>
  </el-dialog>
</template>
