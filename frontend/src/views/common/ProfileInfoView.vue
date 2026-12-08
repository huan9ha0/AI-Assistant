<script setup lang="ts">
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
</script>

<template>
  <div class="page narrow-page">
    <div class="page-header">
      <div>
        <h1>个人信息</h1>
        <p>当前登录账号的基础信息。</p>
      </div>
    </div>

    <el-card shadow="never" class="section-card">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="用户名">{{ userStore.user?.username }}</el-descriptions-item>
        <el-descriptions-item label="姓名">{{ userStore.user?.realName }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ userStore.user?.roleName }}</el-descriptions-item>
        <el-descriptions-item label="商户">{{ userStore.user?.merchantName || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>
  </div>
</template>
