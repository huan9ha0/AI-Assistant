import type { GenericRecord } from '@/api/business'

const fieldLabels: Record<string, string> = {
  username: '用户名',
  realName: '姓名',
  userName: '用户名称',
  roleName: '角色',
  associatedUserName: '关联用户',
  merchant: '关联商户',
  phone: '手机号',
  avatarUrl: '头像',
  merchantName: '商户名称',
  contactPerson: '联系人',
  contactPhone: '联系电话',
  contactAddress: '联系地址',
  address: '地址',
  region: '区域',
  cooperationLevel: '合作等级',
  receivableBalance: '应收余额',
  supplierName: '供应商名称',
  payableBalance: '应付余额',
  productName: '商品名称',
  skuCode: 'SKU 编码',
  skuName: 'SKU 名称',
  skuCount: 'SKU 数量',
  skuList: 'SKU 信息',
  spec: '规格',
  unit: '单位',
  warehouseName: '仓库名称',
  warehouseCode: '仓库编码',
  warehouseAddress: '仓库地址',
  sourceWarehouseName: '调出仓库',
  targetWarehouseName: '调入仓库',
  managerName: '负责人',
  orderNo: '订单编号',
  salesOrderNo: '销售订单号',
  purchaseOrderNo: '采购订单号',
  contractNo: '合同编号',
  contractName: '合同名称',
  receiptNo: '收货单号',
  outboundNo: '出库单号',
  settlementNo: '结算单号',
  transferNo: '调拨单号',
  countNo: '盘点单号',
  batchNo: '批次号',
  sourceType: '来源类型',
  outboundType: '出库类型',
  changeType: '变动类型',
  referenceType: '关联类型',
  orderStatus: '订单状态',
  quoteDisplayStatus: '报价状态',
  contractStatus: '合同状态',
  customerContractStatus: '合同状态',
  outboundStatus: '出库状态',
  receiptStatus: '收货状态',
  settlementStatus: '结算状态',
  paymentStatus: '付款状态',
  transferStatus: '调拨状态',
  inspectionStatus: '验收状态',
  countStatus: '盘点状态',
  receiptType: '入库类型',
  countType: '盘点类型',
  alertType: '预警类型',
  isEnabled: '启用状态',
  status: '状态',
  totalAmount: '总金额',
  totalPaidAmount: '已付总额',
  totalUnpaidAmount: '未付总额',
  paymentAmount: '付款金额',
  paidAmount: '已付金额',
  unpaidAmount: '未付金额',
  unitPrice: '单价',
  purchasePrice: '采购价',
  salePrice: '销售价',
  salesPrice: '销售价',
  saleprice: '销售价',
  subtotal: '小计',
  quantity: '数量',
  totalQuantity: '总库存',
  lockedQuantity: '冻结库存',
  availableQuantity: '可用库存',
  changeQuantity: '变动数量',
  beforeQuantity: '变动前数量',
  afterQuantity: '变动后数量',
  minQuantity: '最低库存',
  maxQuantity: '最高库存',
  minWarningQuantity: '最低库存预警数量',
  maxWarningQuantity: '最高库存预警数量',
  plannedQuantity: '计划数量',
  actualQuantity: '实际数量',
  systemQuantity: '系统数量',
  diffQuantity: '差异数量',
  qualifiedQuantity: '合格数量',
  unqualifiedQuantity: '不合格数量',
  orderedQuantity: '订购数量',
  pendingQuantity: '待入库数量',
  remainingQuantity: '剩余数量',
  outboundQuantity: '出库数量',
  receivedQuantity: '已入库数量',
  passedQuantity: '合格数量',
  failedQuantity: '不合格数量',
  itemCount: '明细数量',
  items: '明细信息',
  paymentRecords: '付款记录',
  totalSkuCount: 'SKU 总数',
  lowAlertCount: '低库存预警',
  highAlertCount: '高库存预警',
  expiringBatchCount: '临期批次数',
  pendingQuoteCount: '待报价数量',
  pendingFollowCount: '待跟进数量',
  deliveryDate: '交付日期',
  effectiveDate: '生效日期',
  expiryDate: '到期日期',
  productionDate: '生产日期',
  purchaseDate: '采购日期',
  paymentTime: '付款时间',
  inspectionTime: '验收时间',
  validUntil: '报价有效期',
  paymentTerms: '付款条款',
  shipTime: '发货时间',
  completeTime: '完成时间',
  createTime: '创建时间',
  updateTime: '更新时间',
  operatorName: '操作人',
  createUserName: '创建人',
  inspectorName: '验收人',
  responsibleName: '销售负责人',
  contactUserName: '合同联系人',
  approveUserName: '审核人',
  shipUserName: '发货人',
  module: '模块',
  operationType: '操作类型',
  content: '操作内容',
  ipAddress: 'IP 地址',
  executionTime: '执行耗时',
  result: '执行结果',
  remark: '备注',
  description: '说明',
  paymentMethod: '付款方式',
  totalOrderAmount: '订单总金额',
  totalReceivedAmount: '已收货金额',
  totalDiffQuantity: '总差异数量',
  payableAmount: '应付金额',
  unitCost: '单位成本',
  costAmount: '成本金额',
  inspectionResult: '验收结果',
  inspectionRemark: '验收备注'
}

const valueLabels: Record<string, Record<string, string>> = {
  changeType: {
    PURCHASE_IN: '采购入库',
    SALES_FREEZE: '销售冻结',
    SALES_OUT: '销售出库',
    SALES_UNFREEZE: '销售解冻',
    TRANSFER_IN: '调拨入库',
    TRANSFER_OUT: '调拨出库',
    ADJUSTMENT: '盘点调整',
    RETURN_OUT: '退货出库'
  },
  orderStatus: {
    WAITING: '等待入库',
    PARTIAL: '部分入库',
    QUOTATION_REQUEST: '报价请求',
    PENDING_ACCEPT: '待接受',
    INVENTORY_PENDING: '库存处理中',
    INVENTORY_FAILED: '库存处理失败',
    ACCEPTED: '已接受',
    PENDING_SIGN: '待签字',
    PREPARING: '备货中',
    SHIPPED: '已发货',
    SIGNED: '已签收',
    COMPLETED: '已完成',
    CANCELLED: '已取消'
  },
  quoteDisplayStatus: {
    PENDING_PROCESS: '待系统处理',
    PENDING_CONFIRM: '待用户确认',
    PROCESSING: '库存处理中',
    FAILED: '库存处理失败',
    COMPLETED: '已完成'
  },
  inspectionStatus: {
    PENDING: '待验收',
    PASSED: '合格',
    PARTIAL_PASSED: '部分合格',
    FAILED: '不合格'
  },
  inspectionResult: {
    PENDING: '待验收',
    PASSED: '合格',
    PARTIAL_PASSED: '部分合格',
    FAILED: '不合格'
  },
  receiptStatus: {
    PENDING: '待验收',
    PASSED: '合格',
    PARTIAL_PASSED: '部分合格',
    FAILED: '不合格'
  },
  receiptType: {
    PURCHASE: '采购入库',
    RETURN: '退货入库',
    TRANSFER: '调拨入库'
  },
  settlementStatus: {
    PENDING: '待对账',
    MATCHED: '已对平',
    UNMATCHED: '有差异',
    CONFIRMED: '已确认',
    ONGOING: '进行中',
    COMPLETED: '已完成',
    CANCELLED: '已取消'
  },
  paymentStatus: {
    UNPAID: '未付款',
    PARTIAL_PAID: '部分付款',
    PAID: '已付款'
  },
  contractStatus: {
    DRAFT: '草稿',
    PENDING_CONFIRMATION: '待签字',
    EFFECTIVE: '生效中',
    REJECTED: '已拒绝',
    EXPIRED: '已过期',
    TERMINATED: '已终止'
  },
  customerContractStatus: {
    PENDING_PROCESS: '待系统处理',
    PENDING_CONFIRMATION: '待用户签署',
    EFFECTIVE: '已完成',
    REJECTED: '已拒绝',
    TERMINATED: '已终止'
  },
  outboundStatus: {
    DRAFT: '草稿',
    PENDING: '待出库',
    SHIPPED: '已发货',
    CANCELLED: '已取消'
  },
  outboundType: {
    SALES_OUT: '销售出库',
    TRANSFER_OUT: '调拨出库',
    RETURN_OUT: '退货出库'
  },
  sourceType: {
    SALES_ORDER: '销售订单',
    TRANSFER_ORDER: '调拨单',
    MANUAL: '手工创建'
  },
  transferStatus: {
    PENDING_RECEIPT: '待入库',
    COMPLETED: '已完成',
    CANCELLED: '已取消'
  },
  countStatus: {
    PENDING: '待审核',
    APPROVED: '已通过',
    REJECTED: '已驳回'
  },
  alertType: {
    LOW: '低库存',
    HIGH: '高库存',
    EXPIRING: '临期',
    EXPIRED: '已过期'
  },
  paymentMethod: {
    CASH: '现金',
    BANK_TRANSFER: '银行转账',
    WECHAT: '微信',
    ALIPAY: '支付宝',
    OTHER: '其他'
  },
  result: {
    SUCCESS: '成功',
    FAILURE: '失败'
  },
  module: {
    AUTH: '认证',
    USER: '用户管理',
    ROLE: '角色管理',
    MERCHANT: '商户管理',
    SUPPLIER: '供应商管理',
    PRODUCT: '商品管理',
    SKU: 'SKU 管理',
    WAREHOUSE: '仓库管理',
    PURCHASE: '采购管理',
    PURCHASE_ORDER: '采购订单',
    RECEIPT_NOTE: '收货单',
    SETTLEMENT: '采购结算',
    PURCHASE_SETTLEMENT: '采购结算',
    SALES: '销售管理',
    SALES_ORDER: '销售订单',
    CONTRACT: '合同管理',
    OUTBOUND_NOTE: '出库单',
    INVENTORY: '库存管理',
    STOCKTAKE: '库存盘点',
    TRANSFER: '调拨管理',
    SYSTEM: '系统管理'
  },
  isEnabled: {
    '1': '启用',
    '0': '停用',
    true: '启用',
    false: '停用'
  },
  status: {
    ENABLED: '启用',
    DISABLED: '停用',
    ACTIVE: '启用',
    INACTIVE: '停用',
    NORMAL: '正常',
    CANCELLED: '已取消',
    COMPLETED: '已完成'
  }
}

export function shouldDisplayField(field: string) {
  const lowerField = field.toLowerCase()

  if (lowerField === 'id' || lowerField.includes('token') || lowerField.includes('password')) {
    return false
  }

  return !field.endsWith('Id') && !field.endsWith('ID')
}

export function getFieldLabel(field: string) {
  if (fieldLabels[field]) {
    return fieldLabels[field]
  }

  return field
    .replace(/([A-Z])/g, ' $1')
    .replace(/^./, (char) => char.toUpperCase())
}

export function getBusinessValueLabel(field: string | undefined, value: unknown) {
  if (!field || value === null || value === undefined) {
    return value
  }

  const normalizedValue = String(value)
  const fieldMap = valueLabels[field]

  if (fieldMap?.[normalizedValue]) {
    return fieldMap[normalizedValue]
  }

  if (field.endsWith('Status') && valueLabels.status[normalizedValue]) {
    return valueLabels.status[normalizedValue]
  }

  if (field === 'module' && /^[A-Z_]+$/.test(normalizedValue)) {
    return normalizedValue
      .split('_')
      .map((word) => valueLabels.module[word] || word)
      .join('')
  }

  return value
}

export function getDisplayColumns(record: GenericRecord) {
  return Object.keys(record).filter(shouldDisplayField).slice(0, 8)
}

export function formatFieldValue(value: unknown, field?: string) {
  if (value === null || value === undefined || value === '') {
    return '-'
  }

  if (Array.isArray(value)) {
    return `共 ${value.length} 项`
  }

  if (typeof value === 'object') {
    return '已展开查看'
  }

  const displayValue = getBusinessValueLabel(field, value)

  if (typeof displayValue === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(displayValue)) {
    return displayValue.replace('T', ' ')
  }

  return String(displayValue)
}
