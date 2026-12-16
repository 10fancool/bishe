import { createApp } from 'vue'
import { configureElement } from '@ml/ui/element'
import App from './App.vue'
import router from './router'
import '@ml/ui/tokens.css'
import './styles/console.css'

createApp(App).use(router).use(configureElement).mount('#app')
