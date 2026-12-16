import { provideGlobalConfig } from 'element-plus/es/components/config-provider/index'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/theme-chalk/base.css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

// Programmatic messages are outside Vue templates and need their own styles.
export function configureElement(app) {
  provideGlobalConfig({ locale: zhCn }, app, true)
}
