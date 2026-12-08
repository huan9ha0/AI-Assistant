<script setup lang="ts">
import { computed, ref } from 'vue'
import accounts from './accounts.json'
import AiChatView from '@/views/ai/AiChatView.vue'

const username = ref(accounts[0].username)
const account = computed(() => accounts.find((entry) => entry.username === username.value) ?? accounts[0])
</script>

<template>
  <div class="demo">
    <header class="demo-bar">
      <strong>AI 助手 · 本地演示</strong>
      <label for="demo-role">演示角色</label>
      <select id="demo-role" v-model="username">
        <option v-for="entry in accounts" :key="entry.username" :value="entry.username">
          {{ entry.name }}（{{ entry.username }}）
        </option>
      </select>
      <small>仅查询样本数据，各角色的对话分开保存。</small>
    </header>
    <AiChatView :key="account.username" :demo-account="account" />
  </div>
</template>

<style scoped>
.demo { height: 100vh; height: 100dvh; display: grid; grid-template-rows: auto minmax(0, 1fr); }
.demo > :deep(.zhixing) { height: 100%; }
.demo-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; padding: 10px 16px; color: #17232c; background: #e9f2f6; font: 14px/1.5 system-ui, sans-serif; }
.demo-bar select { max-width: 100%; padding: 5px; }
</style>
