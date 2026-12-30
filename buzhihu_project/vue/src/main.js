import { createApp } from 'vue'
import ElementPlus, { ElMessage, ElMessageBox } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import {
  ArrowDown,
  Bell,
  Calendar,
  ChatDotRound,
  CollectionTag,
  Delete,
  Edit,
  HomeFilled,
  Location,
  Lock,
  Menu,
  Plus,
  Refresh,
  Star,
  User,
  View
} from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import request from '@/utils/request'
import '@/assets/css/global.css'
import '@/assets/css/iconfront/iconfont.css'
import 'highlight.js/styles/monokai-sublime.css'

const app = createApp(App)

// 全局注册模板中用到的 Element Plus 图标组件
const icons = {
  ArrowDown,
  Bell,
  Calendar,
  ChatDotRound,
  CollectionTag,
  Delete,
  Edit,
  HomeFilled,
  Location,
  Lock,
  Menu,
  Plus,
  Refresh,
  Star,
  User,
  View
}
for (const [name, component] of Object.entries(icons)) {
  app.component(name, component)
}

app.use(router)
app.use(ElementPlus, { locale: zhCn, size: 'small' })

// 兼容原 Vue 2 的 this.$request / this.$baseUrl / this.$message / this.$confirm 写法
app.config.globalProperties.$request = request
app.config.globalProperties.$baseUrl = import.meta.env.VITE_API_BASE_URL || ''
app.config.globalProperties.$message = ElMessage
app.config.globalProperties.$msgbox = ElMessageBox
app.config.globalProperties.$alert = ElMessageBox.alert
app.config.globalProperties.$confirm = ElMessageBox.confirm
app.config.globalProperties.$prompt = ElMessageBox.prompt

app.mount('#app')
