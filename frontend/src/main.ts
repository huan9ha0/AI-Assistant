import { createApp } from 'vue'
import { createPinia } from 'pinia'
import {
  ElAlert,
  ElAside,
  ElButton,
  ElCard,
  ElCollapse,
  ElCollapseItem,
  ElContainer,
  ElDatePicker,
  ElDescriptions,
  ElDescriptionsItem,
  ElDialog,
  ElDrawer,
  ElDropdown,
  ElDropdownItem,
  ElDropdownMenu,
  ElEmpty,
  ElForm,
  ElFormItem,
  ElHeader,
  ElIcon,
  ElInput,
  ElInputNumber,
  ElLoading,
  ElMain,
  ElMenu,
  ElMenuItem,
  ElOption,
  ElRadioButton,
  ElRadioGroup,
  ElResult,
  ElScrollbar,
  ElSelect,
  ElSwitch,
  ElSubMenu,
  ElTable,
  ElTableColumn,
  ElTag
} from 'element-plus'
import 'element-plus/dist/index.css'
import App from '@/App.vue'
import router from '@/router'
import '@/styles/main.css'

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(ElAlert)
app.use(ElAside)
app.use(ElButton)
app.use(ElCard)
app.use(ElCollapse)
app.use(ElCollapseItem)
app.use(ElContainer)
app.use(ElDatePicker)
app.use(ElDescriptions)
app.use(ElDescriptionsItem)
app.use(ElDialog)
app.use(ElDrawer)
app.use(ElDropdown)
app.use(ElDropdownItem)
app.use(ElDropdownMenu)
app.use(ElEmpty)
app.use(ElForm)
app.use(ElFormItem)
app.use(ElHeader)
app.use(ElIcon)
app.use(ElInput)
app.use(ElInputNumber)
app.use(ElLoading)
app.use(ElMain)
app.use(ElMenu)
app.use(ElMenuItem)
app.use(ElOption)
app.use(ElRadioButton)
app.use(ElRadioGroup)
app.use(ElResult)
app.use(ElScrollbar)
app.use(ElSelect)
app.use(ElSwitch)
app.use(ElSubMenu)
app.use(ElTable)
app.use(ElTableColumn)
app.use(ElTag)
app.mount('#app')
