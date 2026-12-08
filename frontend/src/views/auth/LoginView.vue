<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const formRef = ref<FormInstance>()
const loading = ref(false)

const form = reactive({
  username: '',
  password: ''
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function submit() {
  await formRef.value?.validate()
  loading.value = true

  try {
    await userStore.login(form)
    ElMessage.success('登录成功')
    router.replace(route.query.redirect === '/ai/chat' ? '/ai/chat' : '/')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <section class="auth-panel">
      <div class="auth-title">
        <h1>企业智能进销存管理系统</h1>
        <p>请登录后进入业务工作台</p>
      </div>

      <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="submit">
        <el-form-item prop="username">
          <el-input v-model="form.username" placeholder="用户名" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input v-model="form.password" placeholder="密码" type="password" show-password :prefix-icon="Lock" />
        </el-form-item>
        <el-button type="primary" class="full-button" :loading="loading" @click="submit">登录</el-button>
      </el-form>

      <div class="auth-footer">
        <span>外部客户还没有账号？</span>
        <el-button link type="primary" @click="router.push('/register')">注册账号</el-button>
      </div>
    </section>
  </div>
</template>
