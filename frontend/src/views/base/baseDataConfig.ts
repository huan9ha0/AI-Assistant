import { merchantApi, productApi, skuApi, supplierApi, userApi, warehouseApi, type BaseRecord } from '@/api/baseData'
import type { PageQuery } from '@/types/api'

export interface SearchField {
  prop: string
  label: string
  type?: 'input' | 'number' | 'remote-product' | 'remote-merchant' | 'role-select' | 'status-select'
  placeholder?: string
}

export interface FormField {
  prop: string
  label: string
  type?: 'input' | 'number' | 'textarea' | 'password' | 'remote-product' | 'remote-merchant' | 'role-select' | 'status-select'
  required?: boolean
  placeholder?: string
}

export interface BaseDataPageConfig {
  key: string
  title: string
  description: string
  addTitle: string
  editTitle: string
  createRoles: number[]
  editRoles: number[]
  deleteRoles?: number[]
  statusRoles?: number[]
  searchFields: SearchField[]
  tableColumns: string[]
  detailFields: string[]
  formFields: FormField[]
  api: {
    page: (params: PageQuery) => Promise<{ records: BaseRecord[]; current: number | string; size: number | string; hasMore: boolean }>
    detail: (id: string | number) => Promise<BaseRecord>
    create?: (data: Record<string, unknown>) => Promise<unknown>
    update?: (id: string | number, data: Record<string, unknown>) => Promise<unknown>
    remove?: (id: string | number) => Promise<unknown>
    toggleStatus?: (id: string | number, enabled: boolean) => Promise<unknown>
  }
}

export const baseDataConfigs: Record<string, BaseDataPageConfig> = {
  merchants: {
    key: 'merchants',
    title: '商户管理',
    description: '维护客户商户档案，支持按关键词、合作等级和地址查询。',
    addTitle: '新增商户',
    editTitle: '编辑商户',
    createRoles: [1],
    editRoles: [1],
    searchFields: [
      { prop: 'keyword', label: '关键词', placeholder: '商户名称、联系人' },
      { prop: 'cooperationLevel', label: '合作等级', type: 'number' },
      { prop: 'contactAddress', label: '联系地址' }
    ],
    tableColumns: ['merchantName', 'cooperationLevel', 'receivableBalance'],
    detailFields: [
      'merchantName',
      'contactPerson',
      'contactPhone',
      'contactAddress',
      'cooperationLevel',
      'receivableBalance',
      'remark',
      'associatedUserName',
      'createTime',
      'updateTime'
    ],
    formFields: [
      { prop: 'merchantName', label: '商户名称', required: true },
      { prop: 'contactPerson', label: '联系人' },
      { prop: 'contactPhone', label: '联系电话' },
      { prop: 'contactAddress', label: '联系地址' },
      { prop: 'cooperationLevel', label: '合作等级', type: 'number' },
      { prop: 'receivableBalance', label: '应收余额', type: 'number' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    api: {
      page: merchantApi.page,
      detail: merchantApi.detail,
      create: (data) => merchantApi.create(data as unknown as Parameters<typeof merchantApi.create>[0]),
      update: (id, data) => merchantApi.update(id, data)
    }
  },
  suppliers: {
    key: 'suppliers',
    title: '供应商管理',
    description: '维护采购供应商档案，支持按关键词和合作等级查询。',
    addTitle: '新增供应商',
    editTitle: '编辑供应商',
    createRoles: [1, 2],
    editRoles: [1, 2],
    deleteRoles: [1],
    searchFields: [
      { prop: 'keyword', label: '关键词', placeholder: '供应商名称、联系人' },
      { prop: 'cooperationLevel', label: '合作等级', type: 'number' }
    ],
    tableColumns: ['supplierName', 'cooperationLevel'],
    detailFields: [
      'supplierName',
      'contactPerson',
      'contactPhone',
      'contactAddress',
      'cooperationLevel',
      'bankName',
      'bankAccount',
      'remark',
      'createTime',
      'updateTime'
    ],
    formFields: [
      { prop: 'supplierName', label: '供应商名称', required: true },
      { prop: 'contactPerson', label: '联系人' },
      { prop: 'contactPhone', label: '联系电话' },
      { prop: 'contactAddress', label: '联系地址' },
      { prop: 'cooperationLevel', label: '合作等级', type: 'number' },
      { prop: 'bankName', label: '开户银行' },
      { prop: 'bankAccount', label: '银行账号' },
      { prop: 'remark', label: '备注', type: 'textarea' }
    ],
    api: {
      page: supplierApi.page,
      detail: supplierApi.detail,
      create: (data) => supplierApi.create(data as unknown as Parameters<typeof supplierApi.create>[0]),
      update: (id, data) => supplierApi.update(id, data),
      remove: supplierApi.remove
    }
  },
  products: {
    key: 'products',
    title: '商品管理',
    description: '维护商品基础资料，商品下可继续维护 SKU。',
    addTitle: '新增商品',
    editTitle: '编辑商品',
    createRoles: [1, 2],
    editRoles: [1, 2],
    statusRoles: [1, 2],
    searchFields: [{ prop: 'keyword', label: '关键词', placeholder: '商品名称' }],
    tableColumns: ['productName', 'unit', 'isEnabled'],
    detailFields: ['productName', 'unit', 'description', 'isEnabled', 'skuList', 'createTime', 'updateTime'],
    formFields: [
      { prop: 'productName', label: '商品名称', required: true },
      { prop: 'unit', label: '单位', required: true },
      { prop: 'description', label: '说明', type: 'textarea' }
    ],
    api: {
      page: productApi.page,
      detail: productApi.detail,
      create: (data) => productApi.create(data as unknown as Parameters<typeof productApi.create>[0]),
      update: (id, data) => productApi.update(id, data),
      toggleStatus: productApi.toggleStatus
    }
  },
  skus: {
    key: 'skus',
    title: 'SKU 管理',
    description: '维护商品规格、采购价和销售价，支持按商品筛选。',
    addTitle: '新增 SKU',
    editTitle: '编辑 SKU',
    createRoles: [1, 2],
    editRoles: [1, 2],
    statusRoles: [1, 2],
    searchFields: [
      { prop: 'keyword', label: '关键词', placeholder: 'SKU 编码、SKU 名称' },
      { prop: 'productId', label: '所属商品', type: 'remote-product' }
    ],
    tableColumns: ['productName', 'unit', 'skuCode', 'skuName', 'spec', 'purchasePrice', 'salesPrice', 'isEnabled'],
    detailFields: [
      'productName',
      'unit',
      'skuCode',
      'skuName',
      'spec',
      'purchasePrice',
      'salesPrice',
      'imageUrl',
      'isEnabled',
      'createTime',
      'updateTime'
    ],
    formFields: [
      { prop: 'productId', label: '所属商品', type: 'remote-product', required: true },
      { prop: 'skuName', label: 'SKU 名称', required: true },
      { prop: 'spec', label: '规格' },
      { prop: 'purchasePrice', label: '采购价', type: 'number' },
      { prop: 'salesPrice', label: '销售价', type: 'number' },
      { prop: 'imageUrl', label: '图片地址' }
    ],
    api: {
      page: skuApi.page,
      detail: skuApi.detail,
      create: (data) => skuApi.create(data as unknown as Parameters<typeof skuApi.create>[0]),
      update: (id, data) => skuApi.update(id, data),
      toggleStatus: skuApi.toggleStatus
    }
  },
  warehouses: {
    key: 'warehouses',
    title: '仓库管理',
    description: '维护仓库档案，支持按关键词和启用状态查询。',
    addTitle: '新增仓库',
    editTitle: '编辑仓库',
    createRoles: [1],
    editRoles: [1],
    deleteRoles: [1],
    searchFields: [
      { prop: 'keyword', label: '关键词', placeholder: '仓库名称、仓库编码' },
      { prop: 'isEnabled', label: '启用状态', type: 'number' }
    ],
    tableColumns: ['warehouseName', 'warehouseCode', 'isEnabled'],
    detailFields: [
      'warehouseName',
      'warehouseCode',
      'address',
      'contactPerson',
      'contactPhone',
      'isEnabled',
      'createTime',
      'updateTime'
    ],
    formFields: [
      { prop: 'warehouseName', label: '仓库名称', required: true },
      { prop: 'warehouseCode', label: '仓库编码', required: true },
      { prop: 'address', label: '地址' },
      { prop: 'contactPerson', label: '联系人' },
      { prop: 'contactPhone', label: '联系电话' },
      { prop: 'isEnabled', label: '启用状态', type: 'number' }
    ],
    api: {
      page: warehouseApi.page,
      detail: warehouseApi.detail,
      create: (data) => warehouseApi.create(data as unknown as Parameters<typeof warehouseApi.create>[0]),
      update: (id, data) => warehouseApi.update(id, data),
      remove: warehouseApi.remove
    }
  },
  users: {
    key: 'users',
    title: '用户管理',
    description: '维护系统用户、角色、关联商户和启用状态。',
    addTitle: '新增用户',
    editTitle: '编辑用户',
    createRoles: [1],
    editRoles: [1],
    searchFields: [
      { prop: 'keyword', label: '关键词', placeholder: '用户名、姓名、手机号' },
      { prop: 'roleId', label: '角色', type: 'role-select' },
      { prop: 'isEnabled', label: '启用状态', type: 'status-select' }
    ],
    tableColumns: ['username', 'roleName', 'merchantName', 'isEnabled'],
    detailFields: [
      'username',
      'realName',
      'phone',
      'avatarUrl',
      'roleName',
      'isEnabled',
      'merchant',
      'createTime',
      'updateTime'
    ],
    formFields: [
      { prop: 'username', label: '用户名', required: true },
      { prop: 'password', label: '密码', type: 'password', required: true },
      { prop: 'newPassword', label: '新密码', type: 'password' },
      { prop: 'realName', label: '姓名', required: true },
      { prop: 'phone', label: '手机号' },
      { prop: 'roleId', label: '角色', type: 'role-select', required: true },
      { prop: 'merchantName', label: '关联商户', type: 'remote-merchant' },
      { prop: 'avatarUrl', label: '头像' },
      { prop: 'isEnabled', label: '启用状态', type: 'status-select' }
    ],
    api: {
      page: userApi.page,
      detail: userApi.detail,
      create: (data) => userApi.create(data),
      update: (id, data) => userApi.update(id, data)
    }
  }
}
