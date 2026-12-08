import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import MainLayout from '@/layouts/MainLayout.vue'
import { useUserStore } from '@/stores/user'
import { allRoles, hasRole } from '@/utils/role'
import type { BusinessPageConfig } from '@/api/business'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    roles?: number[]
    businessConfig?: BusinessPageConfig
    baseDataKey?: string
    purchaseModule?: string
    inventoryModule?: string
    salesModule?: string
    reportKind?: 'sales' | 'purchase' | 'inventory' | 'finance'
  }
}

function businessConfig(title: string, description: string, listUrl: string): BusinessPageConfig {
  return { title, description, listUrl }
}

const businessRoutes: RouteRecordRaw[] = [
  {
    path: '/base/merchants',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: '商户管理', roles: [1, 3], baseDataKey: 'merchants', businessConfig: businessConfig('商户管理', '维护客户商户档案。', '/api/merchants') }
  },
  {
    path: '/base/suppliers',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: '供应商管理', roles: [1, 2], baseDataKey: 'suppliers', businessConfig: businessConfig('供应商管理', '维护采购供应商档案。', '/api/suppliers') }
  },
  {
    path: '/base/products',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: '商品管理', roles: [1, 2, 3], baseDataKey: 'products', businessConfig: businessConfig('商品管理', '维护商品基础资料。', '/api/products') }
  },
  {
    path: '/base/skus',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: 'SKU 管理', roles: [1, 2, 3], baseDataKey: 'skus', businessConfig: businessConfig('SKU 管理', '维护商品规格信息。', '/api/skus') }
  },
  {
    path: '/base/warehouses',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: '仓库管理', roles: [1, 2], baseDataKey: 'warehouses', businessConfig: businessConfig('仓库管理', '维护仓库档案。', '/api/warehouses') }
  },
  {
    path: '/purchase/orders',
    component: () => import('@/views/purchase/PurchaseManageView.vue'),
    meta: { title: '采购订单', roles: [1, 2], purchaseModule: 'orders', businessConfig: businessConfig('采购订单', '管理采购下单、修改和取消。', '/api/purchase-orders') }
  },
  {
    path: '/purchase/receipts',
    component: () => import('@/views/purchase/PurchaseManageView.vue'),
    meta: { title: '收货单', roles: [1, 2], purchaseModule: 'receipts', businessConfig: businessConfig('收货单', '基于采购订单创建收货单并验收入库。', '/api/receipt-notes') }
  },
  {
    path: '/purchase/settlements',
    component: () => import('@/views/purchase/PurchaseManageView.vue'),
    meta: { title: '采购结算', roles: [1, 2], purchaseModule: 'settlements', businessConfig: businessConfig('采购结算', '管理采购对账和付款记录。', '/api/purchase-settlements') }
  },
  {
    path: '/sales/orders',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '销售订单', roles: [1, 3], salesModule: 'orders', businessConfig: businessConfig('销售订单', '处理销售报价和订单跟进。', '/api/sales-orders') }
  },
  {
    path: '/sales/contracts',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '合同管理', roles: [1, 3], salesModule: 'contracts', businessConfig: businessConfig('合同管理', '创建合同并发送给客户签署。', '/api/contracts') }
  },
  {
    path: '/sales/outbound-notes',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '出库单', roles: [1, 2], salesModule: 'outboundNotes', businessConfig: businessConfig('出库单', '提交并确认销售出库。', '/api/outbound-notes') }
  },
  {
    path: '/inventory/list',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '库存查询', roles: [1, 2, 3], inventoryModule: 'list', businessConfig: businessConfig('库存查询', '查看库存数量和安全库存阈值。', '/api/inventory') }
  },
  {
    path: '/inventory/batches',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '批次库存', roles: [1, 2, 3], inventoryModule: 'batches', businessConfig: businessConfig('批次库存', '查看批次维度库存。', '/api/inventory/batches') }
  },
  {
    path: '/inventory/alerts',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '库存预警', roles: [1, 2, 3], inventoryModule: 'alerts', businessConfig: businessConfig('库存预警', '查看低库存、高库存和临期预警。', '/api/inventory/alerts') }
  },
  {
    path: '/inventory/stocktakes',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '库存盘点', roles: [1, 2], inventoryModule: 'stocktakes', businessConfig: businessConfig('库存盘点', '创建盘点单并审核库存调整。', '/api/inventory/counts') }
  },
  {
    path: '/inventory/transfers',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '调拨管理', roles: [1, 2], inventoryModule: 'transfers', businessConfig: businessConfig('调拨管理', '执行调拨出库和调拨入库。', '/api/transfers') }
  },
  {
    path: '/inventory/logs',
    component: () => import('@/views/inventory/InventoryManageView.vue'),
    meta: { title: '库存日志', roles: [1, 2], inventoryModule: 'logs', businessConfig: businessConfig('库存日志', '查看库存变动流水。', '/api/inventory/logs/cursor') }
  },
  {
    path: '/customer/skus',
    component: () => import('@/views/customer/CustomerSkuListView.vue'),
    meta: { title: '商品列表', roles: [4] }
  },
  {
    path: '/customer/skus/:id',
    component: () => import('@/views/customer/CustomerSkuDetailView.vue'),
    meta: { title: '商品详情', roles: [4] }
  },
  {
    path: '/customer/quote/create',
    component: () => import('@/views/customer/CustomerQuoteCreateView.vue'),
    meta: { title: '创建报价', roles: [4] }
  },
  {
    path: '/customer/quotations',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '我的报价', roles: [4], salesModule: 'customerQuotations', businessConfig: businessConfig('我的报价', '查看并确认销售报价。', '/api/sales-orders/my-quotations') }
  },
  {
    path: '/customer/orders',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '我的订单', roles: [4], salesModule: 'customerOrders', businessConfig: businessConfig('我的订单', '查看订单进度并发起报价请求。', '/api/sales-orders') }
  },
  {
    path: '/customer/contracts',
    component: () => import('@/views/sales/SalesManageView.vue'),
    meta: { title: '我的合同', roles: [4], salesModule: 'customerContracts', businessConfig: businessConfig('我的合同', '查看、签署或拒绝合同。', '/api/contracts') }
  },
  {
    path: '/system/users',
    component: () => import('@/views/base/BaseDataManageView.vue'),
    meta: { title: '用户管理', roles: [1], baseDataKey: 'users', businessConfig: businessConfig('用户管理', '维护系统用户。', '/api/users') }
  },
  {
    path: '/system/roles',
    component: () => import('@/views/business/BusinessListView.vue'),
    meta: { title: '角色管理', roles: [1], businessConfig: businessConfig('角色管理', '查看系统角色。', '/api/roles') }
  }
]

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: () => firstAccessibleBusinessRoute(useUserStore().roleId) },
  { path: '/login', component: () => import('@/views/auth/LoginView.vue'), meta: { title: '登录' } },
  { path: '/register', component: () => import('@/views/auth/RegisterView.vue'), meta: { title: '注册' } },
  {
    path: '/ai/chat',
    name: 'ai-chat',
    component: () => import('@/views/ai/AiChatView.vue'),
    meta: { title: 'AI 客服', roles: allRoles }
  },
  {
    path: '/',
    component: MainLayout,
    children: [
      ...businessRoutes,
      { path: 'profile/info', component: () => import('@/views/common/ProfileInfoView.vue'), meta: { title: '个人信息', roles: [1, 2, 3, 4] } },
      { path: 'profile/password', component: () => import('@/views/common/ChangePasswordView.vue'), meta: { title: '修改密码', roles: [1, 2, 3, 4] } },
      { path: '403', component: () => import('@/views/common/ForbiddenView.vue'), meta: { title: '无权限' } }
    ]
  },
  { path: '/:pathMatch(.*)*', component: () => import('@/views/common/NotFoundView.vue') }
]

if (import.meta.env.DEV && import.meta.env.MODE === 'demo') {
  routes.push({
    path: '/demo',
    name: 'ai-demo',
    component: () => import('@/demo/AiDemoView.vue'),
    meta: { title: 'AI 助手本地演示' }
  })
}

const router = createRouter({
  history: createWebHistory(),
  routes
})

function firstAccessibleBusinessRoute(roleId: string | number | undefined | null) {
  const route = businessRoutes.find((item) => hasRole(item.meta?.roles, roleId))
  return route?.path || '/profile/info'
}

router.beforeEach(async (to) => {
  if (to.name === 'ai-demo') return true
  const userStore = useUserStore()
  const publicPages = ['/login', '/register']
  const isPublic = publicPages.includes(to.path)

  if (!userStore.isLoggedIn && !isPublic) {
    return to.name === 'ai-chat' ? { path: '/login', query: { redirect: '/ai/chat' } } : '/login'
  }

  if (userStore.isLoggedIn && isPublic) {
    return firstAccessibleBusinessRoute(userStore.roleId)
  }

  if (userStore.isLoggedIn && (!userStore.user || !userStore.roleId)) {
    try {
      await userStore.loadCurrentUser()
    } catch {
      userStore.logout()
      return '/login'
    }
  }

  if (!hasRole(to.meta.roles, userStore.roleId)) {
    ElMessage.warning('当前账号无权访问该页面')
    return '/403'
  }

  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} - 企业智能进销存管理系统` : '企业智能进销存管理系统'
})

export default router
