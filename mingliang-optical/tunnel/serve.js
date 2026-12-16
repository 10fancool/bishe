/**
 * 公网演示统一入口（本地 5190，只暴露这一个端口）
 *
 *   /                公网演示入口页（tunnel/index.html）
 *   /customer/...    顾客端  -> frontend-v2/apps/customer/dist-public
 *   /console/...     店铺端  -> frontend-v2/apps/console/dist-public
 *   /admin/...       管理端  -> frontend-v2/apps/admin/dist-public
 *   /api/...         反向代理到网关 127.0.0.1:8080（同源，绕开 CORS）
 *
 * 三端共用同一个域名/端口，所以浏览器 localStorage 里的登录态也各按
 * scope 分开存（ml.customer.token / ml.console.token / ml.admin.token），互不覆盖。
 *
 * 零依赖，node serve.js 即可。
 */
const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = Number(process.env.PORT || 5190);
const GATEWAY = process.env.ML_GATEWAY || 'http://127.0.0.1:8080';
const TUNNEL_DIR = __dirname;
const APPS_ROOT = path.join(TUNNEL_DIR, '..', 'frontend-v2', 'apps');

const APPS = {
  '/customer': { dir: path.join(APPS_ROOT, 'customer', 'dist-public'), label: '顾客端' },
  '/console': { dir: path.join(APPS_ROOT, 'console', 'dist-public'), label: '店铺端' },
  '/admin': { dir: path.join(APPS_ROOT, 'admin', 'dist-public'), label: '管理端' }
};

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.txt': 'text/plain; charset=utf-8'
};

const PROXY_PREFIXES = ['/api', '/uploads'];

function proxy(req, res) {
  const target = new URL(GATEWAY);
  const options = {
    hostname: target.hostname,
    port: target.port || 80,
    path: req.url,
    method: req.method,
    headers: Object.assign({}, req.headers, {
      host: target.host,
      'x-forwarded-host': req.headers.host || '',
      'x-forwarded-proto': 'https',
      'x-forwarded-for': req.socket.remoteAddress || ''
    })
  };
  const upstream = http.request(options, (up) => {
    res.writeHead(up.statusCode || 502, up.headers);
    up.pipe(res);
  });
  upstream.on('error', (err) => {
    console.error('[proxy]', req.method, req.url, '->', err.message);
    if (!res.headersSent) {
      res.writeHead(502, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(JSON.stringify({ code: 502, msg: '网关不可用: ' + err.message }));
    } else {
      res.end();
    }
  });
  req.pipe(upstream);
}

function serveFile(res, file, statusCode = 200) {
  fs.readFile(file, (err, data) => {
    if (err) {
      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
      return res.end('404');
    }
    const ext = path.extname(file).toLowerCase();
    const isHashed = /-[A-Za-z0-9_\-]{8,}\.(js|css|woff2?)$/.test(path.basename(file));
    res.writeHead(statusCode, {
      'Content-Type': MIME[ext] || 'application/octet-stream',
      'Content-Length': data.length,
      'Cache-Control': ext === '.html' ? 'no-store' : isHashed ? 'public, max-age=86400' : 'no-cache'
    });
    res.end(data);
  });
}

function serveApp(req, res, urlPath, app) {
  const rel = urlPath.slice(app.prefix.length).replace(/^\/+/, '');
  const candidate = path.join(app.dir, rel || 'index.html');

  if (!candidate.startsWith(app.dir)) {
    res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8' });
    return res.end('forbidden');
  }

  fs.stat(candidate, (err, st) => {
    if (!err && st.isFile()) {
      return serveFile(res, candidate);
    }
    // SPA 回退：/customer/orders 这类路由交给前端路由处理
    serveFile(res, path.join(app.dir, 'index.html'));
  });
}

const server = http.createServer((req, res) => {
  let urlPath;
  try {
    urlPath = decodeURIComponent((req.url || '/').split('?')[0]);
  } catch {
    urlPath = '/';
  }

  if (urlPath === '/healthz') {
    const body = JSON.stringify({ ok: true, port: PORT, gateway: GATEWAY });
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    return res.end(body);
  }

  if (PROXY_PREFIXES.some((p) => urlPath === p || urlPath.startsWith(p + '/'))) {
    return proxy(req, res);
  }

  for (const prefix of Object.keys(APPS)) {
    if (urlPath === prefix || urlPath.startsWith(prefix + '/')) {
      return serveApp(req, res, urlPath, Object.assign({ prefix }, APPS[prefix]));
    }
  }

  if (urlPath === '/' || urlPath === '/index.html') {
    return serveFile(res, path.join(TUNNEL_DIR, 'index.html'));
  }

  res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('404');
});

server.listen(PORT, () => {
  console.log('公网统一入口已启动: http://localhost:' + PORT);
  console.log('  网关代理: ' + GATEWAY);
  for (const [prefix, app] of Object.entries(APPS)) {
    const ok = fs.existsSync(path.join(app.dir, 'index.html'));
    console.log('  ' + prefix + '/ -> ' + app.label + (ok ? '' : '  [缺少 dist-public，请先构建]'));
  }
});
