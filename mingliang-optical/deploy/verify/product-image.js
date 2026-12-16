/**
 * 验证商品图片上传、静态访问与类型校验。
 */
const fs = require('fs')
const path = require('path')

const BASE = 'http://127.0.0.1:8080/api'
const OUT = path.join(__dirname, '..', '..', 'evidence', 'product-image-result.json')
const SAMPLE = path.join(__dirname, '..', '..', 'docs', 'ui-product.png')

async function login() {
  const result = await fetch(BASE + '/user/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: '123456' })
  }).then((response) => response.json())
  return result.data.token
}

async function main() {
  const token = await login()
  const form = new FormData()
  form.append('file', new Blob([fs.readFileSync(SAMPLE)], { type: 'image/png' }), 'product.png')

  const upload = await fetch(BASE + '/trade/products/image', {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + token },
    body: form
  }).then((response) => response.json())

  const imageResponse = upload.code === 0
    ? await fetch('http://127.0.0.1:8080' + upload.data)
    : null

  const result = {
    uploadCode: upload.code,
    imageUrl: upload.data,
    imageStatus: imageResponse?.status || null,
    contentType: imageResponse?.headers.get('content-type') || null,
    pass:
      upload.code === 0 &&
      imageResponse?.status === 200 &&
      String(imageResponse?.headers.get('content-type')).startsWith('image/')
  }

  fs.writeFileSync(OUT, JSON.stringify(result, null, 2), 'utf8')
  console.log(JSON.stringify(result, null, 2))
  process.exit(result.pass ? 0 : 1)
}

main().catch((error) => {
  console.error(error)
  process.exit(1)
})
