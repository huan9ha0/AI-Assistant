import {
  Box,
  ChatDotRound,
  Files,
  Goods,
  OfficeBuilding,
  Sell,
  Setting,
  User
} from '@element-plus/icons-vue'
import type { Component } from 'vue'
import { allRoles, normalizeRoleId } from '@/utils/role'

export interface AppMenuItem {
  title: string
  path?: string
  icon?: Component
  roles?: number[]
  children?: AppMenuItem[]
}

export const menus: AppMenuItem[] = [
  {
    title: '基础资料',
    icon: Files,
    children: [
      { title: '商户管理', path: '/base/merchants', roles: [1, 3] },
      { title: '供应商管理', path: '/base/suppliers', roles: [1, 2] },
      { title: '商品管理', path: '/base/products', roles: [1, 2, 3] },
      { title: 'SKU 管理', path: '/base/skus', roles: [1, 2, 3] },
      { title: '仓库管理', path: '/base/warehouses', roles: [1, 2] }
    ]
  },
  {
    title: '采购管理',
    icon: Goods,
    children: [
      { title: '采购订单', path: '/purchase/orders', roles: [1, 2] },
      { title: '收货单', path: '/purchase/receipts', roles: [1, 2] },
      { title: '采购结算', path: '/purchase/settlements', roles: [1, 2] }
    ]
  },
  {
    title: '销售管理',
    icon: Sell,
    children: [
      { title: '销售订单', path: '/sales/orders', roles: [1, 3] },
      { title: '合同管理', path: '/sales/contracts', roles: [1, 3] },
      { title: '出库单', path: '/sales/outbound-notes', roles: [1, 2] }
    ]
  },
  {
    title: '库存管理',
    icon: Box,
    children: [
      { title: '库存查询', path: '/inventory/list', roles: [1, 2, 3] },
      { title: '批次库存', path: '/inventory/batches', roles: [1, 2, 3] },
      { title: '库存预警', path: '/inventory/alerts', roles: [1, 2, 3] },
      { title: '库存盘点', path: '/inventory/stocktakes', roles: [1, 2] },
      { title: '调拨管理', path: '/inventory/transfers', roles: [1, 2] },
      { title: '库存日志', path: '/inventory/logs', roles: [1, 2] }
    ]
  },
  {
    title: '销售协同',
    icon: OfficeBuilding,
    children: [
      { title: '商品列表', path: '/customer/skus', roles: [4] },
      { title: '创建报价', path: '/customer/quote/create', roles: [4] },
      { title: '我的报价', path: '/customer/quotations', roles: [4] },
      { title: '我的订单', path: '/customer/orders', roles: [4] },
      { title: '我的合同', path: '/customer/contracts', roles: [4] }
    ]
  },
  {
    title: '系统管理',
    icon: Setting,
    children: [
      { title: '用户管理', path: '/system/users', roles: [1] },
      { title: '角色管理', path: '/system/roles', roles: [1] }
    ]
  },
  {
    title: '智能助手',
    icon: ChatDotRound,
    children: [
      { title: 'AI 客服', path: '/ai/chat', roles: allRoles }
    ]
  },
  {
    title: '个人中心',
    icon: User,
    children: [
      { title: '个人信息', path: '/profile/info', roles: allRoles },
      { title: '修改密码', path: '/profile/password', roles: allRoles }
    ]
  }
]

export function filterMenus(items: AppMenuItem[], roleId?: string | number): AppMenuItem[] {
  const normalizedRoleId = normalizeRoleId(roleId)

  if (!normalizedRoleId) {
    return []
  }

  return items
    .map((item) => {
      const children = item.children ? filterMenus(item.children, normalizedRoleId) : undefined
      const canViewSelf = item.roles?.includes(normalizedRoleId)

      if (children?.length) {
        return { ...item, children }
      }

      if (canViewSelf) {
        return item
      }

      return null
    })
    .filter((item): item is AppMenuItem => Boolean(item))
}
