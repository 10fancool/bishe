// Measure everything preloaded by the entry HTML, including modules split off by Vite.
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { resolve } from 'node:path'
import { gzipSync } from 'node:zlib'
import { fileURLToPath } from 'node:url'

for (const name of ['customer', 'console', 'admin']) {
  const root = fileURLToPath(new URL('../../frontend-v2/apps/' + name + '/dist/', import.meta.url))
  const html = readFileSync(resolve(root, 'index.html'), 'utf8')
  const initial = [...new Set(Array.from(html.matchAll(/(?:src|href)="\/assets\/([^"]+\.(?:css|js))"/g), m => m[1]))]
  const files = readdirSync(resolve(root, 'assets')).filter(f => f.endsWith('.js'))
  const largest = Math.max(...files.map(file => statSync(resolve(root, 'assets', file)).size))
  const sizes = ext => initial.filter(f => f.endsWith(ext)).map(f => readFileSync(resolve(root, 'assets', f)))
  const js = sizes('.js'), css = sizes('.css')
  if (!js.length || !css.length) throw new Error('Cannot measure entry files for ' + name)
  const bytes = list => list.reduce((n, f) => n + f.byteLength, 0)
  console.log(name, 'entry JS', bytes(js), 'CSS', bytes(css), 'gzip JS+CSS', bytes([...js,...css].map(f => gzipSync(f))), 'largest JS', largest)
  if (process.argv.includes('--check') && (bytes(js) > 500000 || bytes(css) > 200000 || largest > 500000)) {
    throw new Error(name + ' exceeds initial asset or chunk budget')
  }
}
