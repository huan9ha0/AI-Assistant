<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { ArrowDown, Fold, SwitchButton } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { filterMenus, menus as allMenus } from '@/utils/menu'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const menus = computed(() => filterMenus(allMenus, userStore.roleId))
const activeMenu = computed(() => route.path)

async function handleLogout() {
  await ElMessageBox.confirm('确认退出当前账号吗？', '退出登录', {
    confirmButtonText: '退出',
    cancelButtonText: '取消',
    type: 'warning'
  })

  userStore.logout()
  router.replace('/login')
}
</script>

<template>
  <el-container class="app-shell">
    <el-aside class="app-sidebar" width="232px">
      <div class="brand">
        <div class="brand-mark">进</div>
        <div>
          <div class="brand-title">进销存系统</div>
          <div class="brand-subtitle">Inventory Admin</div>
        </div>
      </div>

      <el-scrollbar class="menu-scroll">
        <el-menu :default-active="activeMenu" router class="side-menu">
          <template v-for="menu in menus" :key="menu.title">
            <el-sub-menu v-if="menu.children?.length" :index="menu.title">
              <template #title>
                <el-icon v-if="menu.icon">
                  <component :is="menu.icon" />
                </el-icon>
                <span>{{ menu.title }}</span>
              </template>
              <el-menu-item v-for="child in menu.children" :key="child.path" :index="child.path">
                {{ child.title }}
              </el-menu-item>
            </el-sub-menu>

            <el-menu-item v-else-if="menu.path" :index="menu.path">
              <el-icon v-if="menu.icon">
                <component :is="menu.icon" />
              </el-icon>
              <span>{{ menu.title }}</span>
            </el-menu-item>
          </template>
        </el-menu>
      </el-scrollbar>
    </el-aside>

    <el-container>
      <el-header class="app-header">
        <div class="header-left">
          <el-icon class="header-icon">
            <Fold />
          </el-icon>
          <span>{{ route.meta.title || '工作台' }}</span>
        </div>

        <div class="header-right">
          <el-dropdown>
            <button class="user-button">
              <span>{{ userStore.user?.realName || userStore.user?.username }}</span>
              <span class="role-name">{{ userStore.user?.roleName }}</span>
              <el-icon><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="router.push('/profile/info')">个人信息</el-dropdown-item>
                <el-dropdown-item @click="router.push('/profile/password')">修改密码</el-dropdown-item>
                <el-dropdown-item divided @click="handleLogout">
                  <el-icon><SwitchButton /></el-icon>
                  退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="app-main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>
