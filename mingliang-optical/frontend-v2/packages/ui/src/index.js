import AppShell from './components/AppShell.vue'
import StatTile from './components/StatTile.vue'
import StateBlock from './components/StateBlock.vue'
import './tokens.css'

export { useClock, usePolling } from "./clock.js"
export { AppShell, StatTile, StateBlock }

export default {
  install(app) {
    app.component('MlAppShell', AppShell)
    app.component('MlStatTile', StatTile)
    app.component('MlStateBlock', StateBlock)
  }
}
