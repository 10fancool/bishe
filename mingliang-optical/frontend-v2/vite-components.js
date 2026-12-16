import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

// Keep each route's components and CSS with its async chunk, including v-loading.
export function elementComponents() {
  return Components({ dirs: [], dts: false, resolvers: [ElementPlusResolver()] })
}
