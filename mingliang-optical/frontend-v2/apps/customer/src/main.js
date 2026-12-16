import { createApp } from 'vue'
import { configureElement } from '@ml/ui/element'
import App from './App.vue'
import router from './router'
import '@ml/ui/tokens.css'
import './styles/app.css'

// Element Plus 默认英文：分页、日期选择、确认框都会出现 "OK / Cancel"。
// 顾客端必须整站中文，这里统一注入中文语言包。
createApp(App).use(router).use(configureElement).mount('#app')
