<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { authApi } from '@/api/auth'
import { createIdempotencyKey } from '@/api/idempotency'
import type { MerchantSearchItem } from '@/types/api'

const router = useRouter()
const formRef = ref<FormInstance>()
const loading = ref(false)
const merchantLoading = ref(false)
const merchants = ref<MerchantSearchItem[]>([])
const idempotencyKey = ref<string>()

const form = reactive({
  username: '',
  password: '',
  confirmPassword: '',
  realName: '',
  phone: '',
  merchantId: undefined as number | undefined
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
  confirmPassword: [
    { required: true, message: '请确认密码', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== form.password) {
          callback(new Error('两次密码不一致'))
          return
        }
        callback()
      },
      trigger: 'blur'
    }
  ],
  realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }],
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  merchantId: [{ required: true, message: '请选择所属商户', trigger: 'change' }]
}

async function searchMerchants(keyword: string) {
  if (!keyword) {
    merchants.value = []
    return
  }

  merchantLoading.value = true

  try {
    merchants.value = await authApi.searchMerchants(keyword)
  } finally {
    merchantLoading.value = false
  }
}

async function submit() {
  await formRef.value?.validate()
  loading.value = true

  try {
    await authApi.register({
      username: form.username,
      password: form.password,
      realName: form.realName,
      phone: form.phone,
      merchantId: form.merchantId as number
    }, idempotencyKey.value ||= createIdempotencyKey())
    idempotencyKey.value = undefined
    ElMessage.success('注册成功，请登录')
    router.replace('/login')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <section class="auth-panel register-panel">
      <div class="auth-title">
        <h1>客户注册</h1>
        <p>注册账号需绑定已有商户</p>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" placeholder="请输入用户名" />
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input v-model="form.confirmPassword" type="password" show-password placeholder="请再次输入密码" />
        </el-form-item>
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model="form.realName" placeholder="请输入真实姓名" />
        </el-form-item>
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" placeholder="请输入手机号" />
        </el-form-item>
        <el-form-item label="所属商户" prop="merchantId">
          <el-select
            v-model="form.merchantId"
            filterable
            remote
            reserve-keyword
            clearable
            placeholder="输入商户关键词搜索"
            :remote-method="searchMerchants"
            :loading="merchantLoading"
            class="full-select"
          >
            <el-option
              v-for="merchant in merchants"
              :key="merchant.id"
              :label="merchant.merchantName"
              :value="merchant.id"
            />
          </el-select>
        </el-form-item>
        <el-button type="primary" class="full-button" :loading="loading" @click="submit">注册</el-button>
      </el-form>

      <div class="auth-footer">
        <el-button link type="primary" @click="router.push('/login')">返回登录</el-button>
      </div>
    </section>
  </div>
</template>
