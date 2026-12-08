<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { authApi } from '@/api/auth'
import { productApi, roleApi, userApi, type BaseRecord } from '@/api/baseData'
import { useUserStore } from '@/stores/user'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'
import { baseDataConfigs, type BaseDataPageConfig, type FormField } from '@/views/base/baseDataConfig'
import type { PageQuery } from '@/types/api'
import NoCountPagination from '@/components/NoCountPagination.vue'
import BusinessValueDisplay from '@/components/BusinessValueDisplay.vue'

const route = useRoute()
const userStore = useUserStore()
const loading = ref(false)
const saving = ref(false)
const detailLoading = ref(false)
const productLoading = ref(false)
const merchantLoading = ref(false)
const roleLoading = ref(false)
const detailVisible = ref(false)
const formVisible = ref(false)
const isEdit = ref(false)
const currentRow = ref<BaseRecord | null>(null)
const records = ref<BaseRecord[]>([])
const detailRecord = ref<BaseRecord | null>(null)
const products = ref<BaseRecord[]>([])
const merchants = ref<BaseRecord[]>([])
const roles = ref<BaseRecord[]>([])
const formRef = ref<FormInstance>()
const hasMore = ref(false)
let requestVersion = 0

const query = reactive<Record<string, unknown>>({
  keyword: '',
  page: 1,
  pageSize: 20
})

const form = reactive<Record<string, unknown>>({})
const config = computed(() => baseDataConfigs[route.meta.baseDataKey as string] as BaseDataPageConfig)
const canCreate = computed(() => config.value.createRoles.includes(userStore.roleId || 0))
const canEdit = computed(() => config.value.editRoles.includes(userStore.roleId || 0))
const canDelete = computed(() => Boolean(config.value.deleteRoles?.includes(userStore.roleId || 0)))
const canToggleStatus = computed(() => Boolean(config.value.statusRoles?.includes(userStore.roleId || 0)))
const detailFields = computed(() => {
  if (!detailRecord.value) {
    return []
  }

  return config.value.detailFields
    .filter((key) => shouldDisplayField(key) && Object.prototype.hasOwnProperty.call(detailRecord.value, key))
    .map((key) => [key, detailRecord.value?.[key]] as [string, unknown])
})
const rules = computed<FormRules>(() =>
  Object.fromEntries(
    config.value.formFields
      .filter((field) => field.required && shouldShowFormField(field))
      .map((field) => [field.prop, [{ required: true, message: `请输入${field.label}`, trigger: 'blur' }]])
  )
)

function resetQueryFields() {
  Object.keys(query).forEach((key) => {
    delete query[key]
  })

  query.keyword = ''
  query.page = 1
  query.pageSize = 20
}

function resetForm() {
  Object.keys(form).forEach((key) => {
    delete form[key]
  })

  config.value.formFields.forEach((field) => {
    form[field.prop] = undefined
  })
}

function fillForm(row: BaseRecord) {
  resetForm()

  config.value.formFields.forEach((field) => {
    form[field.prop] = row[field.prop]
  })

  if (row.merchant && typeof row.merchant === 'object') {
    const merchant = row.merchant as BaseRecord
    const merchantName = merchant.merchantName ? String(merchant.merchantName) : ''
    form.merchantName = merchantName

    if (merchantName) {
      merchants.value = [{ id: merchant.merchantId ? String(merchant.merchantId) : merchantName, merchantName }]
    }
  } else if (row.merchantName) {
    const merchantName = String(row.merchantName)
    merchants.value = [{ id: merchantName, merchantName }]
  }
}

function buildParams() {
  return Object.fromEntries(
    Object.entries(query).filter(([, value]) => value !== '' && value !== undefined && value !== null)
  ) as PageQuery
}

function buildSubmitData() {
  const data = Object.fromEntries(
    Object.entries(form).filter(([, value]) => value !== '' && value !== undefined && value !== null)
  )

  if (config.value.key === 'users' && isEdit.value) {
    delete data.username
    delete data.password
    delete data.isEnabled
  }

  return data
}

async function loadData() {
  const version = ++requestVersion
  loading.value = true

  try {
    const data = await config.value.api.page(buildParams())
    if (version !== requestVersion) return true
    records.value = data.records || []
    hasMore.value = data.hasMore
    return true
  } catch {
    if (version !== requestVersion) return true
    if (version === requestVersion) {
      records.value = []
      hasMore.value = false
    }
    return false
  } finally {
    if (version === requestVersion) loading.value = false
  }
}

async function changePage(page: number) {
  const previous = Number(query.page)
  query.page = page
  if (!await loadData()) query.page = previous
}

async function changePageSize(size: number) {
  const previous = Number(query.pageSize)
  query.page = 1
  query.pageSize = size
  if (!await loadData()) query.pageSize = previous
}

function search() {
  query.page = 1
  loadData()
}

function resetSearch() {
  resetQueryFields()
  loadData()
}

function openCreate() {
  isEdit.value = false
  currentRow.value = null
  resetForm()
  formVisible.value = true
}

async function openEdit(row: BaseRecord) {
  if (!row.id) {
    return
  }

  isEdit.value = true
  currentRow.value = row
  formVisible.value = true
  loadRoles()
  fillForm(row)

  try {
    const detail = await config.value.api.detail(row.id)
    currentRow.value = detail
    fillForm(detail)
  } catch {
    fillForm(row)
  }
}

async function showDetail(row: BaseRecord) {
  if (!row.id) {
    return
  }

  detailVisible.value = true
  detailRecord.value = row
  detailLoading.value = true

  try {
    detailRecord.value = await config.value.api.detail(row.id)
  } finally {
    detailLoading.value = false
  }
}

async function submitForm() {
  await formRef.value?.validate()
  saving.value = true

  try {
    const submitData = buildSubmitData()

    if (isEdit.value && currentRow.value?.id) {
      await config.value.api.update?.(currentRow.value.id, submitData)
      ElMessage.success('保存成功')
    } else {
      await config.value.api.create?.(submitData)
      ElMessage.success('新增成功')
    }

    formVisible.value = false
    loadData()
  } finally {
    saving.value = false
  }
}

async function toggleUserStatus(row: BaseRecord) {
  if (!row.id) {
    return
  }

  const currentEnabled = Number(row.isEnabled) === 1
  const nextEnabled = currentEnabled ? 0 : 1
  const actionText = currentEnabled ? '停用' : '启用'

  await ElMessageBox.confirm(`确认${actionText}该用户吗？`, `${actionText}用户`, {
    confirmButtonText: actionText,
    cancelButtonText: '取消',
    type: 'warning'
  })

  await userApi.toggleStatus(row.id, nextEnabled)
  ElMessage.success(`用户已${actionText}`)
  loadData()
}

async function toggleRecordStatus(row: BaseRecord) {
  if (!row.id || !config.value.api.toggleStatus) {
    return
  }

  const currentEnabled = Number(row.isEnabled) === 1
  const nextEnabled = !currentEnabled
  const actionText = currentEnabled ? '停用' : '启用'
  await ElMessageBox.confirm(`确认${actionText}这条数据吗？`, `${actionText}确认`, {
    confirmButtonText: actionText,
    cancelButtonText: '取消',
    type: 'warning'
  })
  await config.value.api.toggleStatus(row.id, nextEnabled)
  ElMessage.success(`${actionText}成功`)
  loadData()
}

async function deleteRow(row: BaseRecord) {
  if (!row.id || !config.value.api.remove) {
    return
  }

  await ElMessageBox.confirm('确认删除这条数据吗？删除后不可恢复。', '删除确认', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  })

  await config.value.api.remove(row.id)
  ElMessage.success('删除成功')
  loadData()
}

async function searchProducts(keyword: string) {
  productLoading.value = true

  try {
    const data = await productApi.page({ keyword, page: 1, pageSize: 20 })
    products.value = data.records || []
  } finally {
    productLoading.value = false
  }
}

async function searchMerchants(keyword: string) {
  if (!keyword || keyword.trim().length < 2) {
    merchants.value = []
    return
  }

  merchantLoading.value = true

  try {
    merchants.value = (await authApi.searchMerchants(keyword)).map((merchant) => ({ ...merchant }))
  } finally {
    merchantLoading.value = false
  }
}

async function loadRoles() {
  if (roles.value.length || roleLoading.value) {
    return
  }

  roleLoading.value = true

  try {
    roles.value = await roleApi.list()
  } finally {
    roleLoading.value = false
  }
}

function renderInput(field: FormField) {
  return field.type || 'input'
}

function shouldShowFormField(field: FormField) {
  if (config.value.key === 'users' && isEdit.value && ['username', 'password'].includes(field.prop)) {
    return false
  }

  if (config.value.key === 'users' && isEdit.value && field.prop === 'isEnabled') {
    return false
  }

  if (config.value.key === 'users' && !isEdit.value && field.prop === 'newPassword') {
    return false
  }

  return true
}

watch(
  () => route.meta.baseDataKey,
  () => {
    resetQueryFields()
    resetForm()
    records.value = []
    hasMore.value = false
    loadData()
  }
)

onMounted(() => {
  resetForm()
  loadRoles()
  loadData()
})
</script>

<template>
  <div class="page">
    <div class="page-header">
      <div>
        <h1>{{ config.title }}</h1>
        <p>{{ config.description }}</p>
      </div>
      <el-button v-if="canCreate" type="primary" :icon="Plus" @click="openCreate">
        {{ config.addTitle }}
      </el-button>
    </div>

    <el-card shadow="never" class="section-card">
      <el-form class="filter-form" :model="query" label-width="76px">
        <el-form-item v-for="field in config.searchFields" :key="field.prop" :label="field.label">
          <el-input
            v-if="!field.type || field.type === 'input'"
            v-model="query[field.prop]"
            :placeholder="field.placeholder || `请输入${field.label}`"
            clearable
            @keyup.enter="search"
          />
          <el-input-number v-else-if="field.type === 'number'" v-model="query[field.prop] as number" :min="0" />
          <el-select
            v-else-if="field.type === 'status-select'"
            v-model="query[field.prop]"
            clearable
            placeholder="请选择启用状态"
          >
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
          <el-select
            v-else-if="field.type === 'role-select'"
            v-model="query[field.prop]"
            clearable
            placeholder="请选择角色"
            :loading="roleLoading"
            @visible-change="loadRoles"
          >
            <el-option v-for="role in roles" :key="role.id" :label="role.roleName as string" :value="role.id" />
          </el-select>
          <el-select
            v-else-if="field.type === 'remote-product'"
            v-model="query[field.prop]"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入商品名称搜索"
            :remote-method="searchProducts"
            :loading="productLoading"
          >
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="product.productName as string"
              :value="product.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item class="filter-actions">
          <el-button type="primary" :icon="Search" @click="search">查询</el-button>
          <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
        </el-form-item>
      </el-form>

      <el-table v-loading="loading" :data="records" border class="data-table">
        <el-table-column
          v-for="column in config.tableColumns"
          :key="column"
          :prop="column"
          :label="getFieldLabel(column)"
          min-width="140"
        >
          <template #default="{ row }">
            {{ formatFieldValue(row[column], column) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" fixed="right" width="300">
          <template #default="{ row }">
            <el-button link type="primary" @click="showDetail(row)">查看详情</el-button>
            <el-button v-if="canEdit" link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="config.key === 'users' && canEdit"
              link
              :type="Number(row.isEnabled) === 1 ? 'warning' : 'success'"
              @click="toggleUserStatus(row)"
            >
              {{ Number(row.isEnabled) === 1 ? '停用' : '启用' }}
            </el-button>
            <el-button
              v-if="config.key !== 'users' && canToggleStatus && config.api.toggleStatus"
              link
              :type="Number(row.isEnabled) === 1 ? 'warning' : 'success'"
              @click="toggleRecordStatus(row)"
            >
              {{ Number(row.isEnabled) === 1 ? '停用' : '启用' }}
            </el-button>
            <el-button v-if="canDelete" link type="danger" :icon="Delete" @click="deleteRow(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-empty v-if="!loading && records.length === 0" description="暂无数据" />

      <div class="pagination-row">
        <NoCountPagination :current="Number(query.page)" :size="Number(query.pageSize)" :has-more="hasMore" :loading="loading" @page-change="changePage" @size-change="changePageSize" />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="详情" size="560px">
      <div v-loading="detailLoading">
        <el-descriptions v-if="detailFields.length" :column="1" border>
          <el-descriptions-item v-for="[key, value] in detailFields" :key="key" :label="getFieldLabel(key)">
            <BusinessValueDisplay :value="value" :field="key" />
          </el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="暂无详情数据" />
      </div>
    </el-drawer>

    <el-drawer v-model="formVisible" :title="isEdit ? config.editTitle : config.addTitle" size="520px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item
          v-for="field in config.formFields.filter(shouldShowFormField)"
          :key="field.prop"
          :label="field.label"
          :prop="field.prop"
        >
          <el-input
            v-if="renderInput(field) === 'input'"
            v-model="form[field.prop] as string"
            :placeholder="field.placeholder || `请输入${field.label}`"
          />
          <el-input
            v-else-if="renderInput(field) === 'password'"
            v-model="form[field.prop] as string"
            type="password"
            show-password
            :placeholder="field.placeholder || `请输入${field.label}`"
          />
          <el-input-number
            v-else-if="renderInput(field) === 'number'"
            v-model="form[field.prop] as number"
            :min="0"
            class="full-select"
          />
          <el-input
            v-else-if="renderInput(field) === 'textarea'"
            v-model="form[field.prop] as string"
            type="textarea"
            :rows="4"
            :placeholder="field.placeholder || `请输入${field.label}`"
          />
          <el-select
            v-else-if="renderInput(field) === 'status-select'"
            v-model="form[field.prop]"
            placeholder="请选择启用状态"
            class="full-select"
          >
            <el-option label="启用" :value="1" />
            <el-option label="停用" :value="0" />
          </el-select>
          <el-select
            v-else-if="renderInput(field) === 'role-select'"
            v-model="form[field.prop]"
            placeholder="请选择角色"
            :loading="roleLoading"
            class="full-select"
            @visible-change="loadRoles"
          >
            <el-option v-for="role in roles" :key="role.id" :label="role.roleName as string" :value="role.id" />
          </el-select>
          <el-select
            v-else-if="renderInput(field) === 'remote-product'"
            v-model="form[field.prop]"
            filterable
            remote
            reserve-keyword
            placeholder="输入商品名称搜索"
            :remote-method="searchProducts"
            :loading="productLoading"
            class="full-select"
          >
            <el-option
              v-for="product in products"
              :key="product.id"
              :label="product.productName as string"
              :value="product.id"
            />
          </el-select>
          <el-select
            v-else-if="renderInput(field) === 'remote-merchant'"
            v-model="form[field.prop]"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入商户名称搜索"
            :remote-method="searchMerchants"
            :loading="merchantLoading"
            class="full-select"
          >
            <el-option
              v-for="merchant in merchants"
              :key="merchant.id"
              :label="merchant.merchantName as string"
              :value="merchant.merchantName"
            />
          </el-select>
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-drawer>
  </div>
</template>
