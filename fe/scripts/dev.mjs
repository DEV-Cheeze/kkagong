import { createReadStream } from 'node:fs';
import { stat } from 'node:fs/promises';
import { createServer, request as httpRequest } from 'node:http';
import { request as httpsRequest } from 'node:https';
import { extname, isAbsolute, relative, resolve, sep } from 'node:path';
import { pipeline } from 'node:stream';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';

const root = fileURLToPath(new URL('../dist/', import.meta.url));
const { values, positionals } = parseArgs({
  allowPositionals: true,
  options: { host: { type: 'string', default: '127.0.0.1' } }
});
const port = Number(positionals[0] ?? 4173);
if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error('Invalid port');
const origin = process.env.KKAGONG_API_ORIGIN ?? 'http://127.0.0.1:8080';
const backend = origin === 'off' ? null : new URL(origin);
if (backend && !['https:', 'http:'].includes(backend.protocol)) throw new Error('Invalid API protocol');

function upstream(request, receive) {
  const url = new URL(backend);
  const path = new URL(request.url, 'http://localhost');
  url.pathname = path.pathname;
  url.search = path.search;
  const send = url.protocol === 'https:' ? httpsRequest : httpRequest;
  const headers = { ...request.headers };
  const clientAddress = request.socket.remoteAddress;
  // Generate client IP metadata at the public proxy from the accepted connection.
  delete headers.forwarded;
  delete headers['x-real-ip'];
  delete headers['x-forwarded-for'];
  if (clientAddress) headers['x-forwarded-for'] = clientAddress;
  return send(url, {
    method: request.method, headers, servername: url.hostname
  }, receive);
}

const types = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json',
  '.png': 'image/png',
  '.gif': 'image/gif',
  '.svg': 'image/svg+xml',
  '.webp': 'image/webp',
  '.woff2': 'font/woff2',
  '.mp3': 'audio/mpeg',
  '.md': 'text/plain; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8'
};

function audioRange(value, size) {
  const match = /^bytes=(\d*)-(\d*)$/.exec(value);
  if (!match || (!match[1] && !match[2]) || size === 0) return null;

  const start = match[1] ? Number(match[1]) : Math.max(0, size - Number(match[2]));
  const end = match[1] && match[2] ? Math.min(size - 1, Number(match[2])) : size - 1;
  if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start > end) return null;
  if (!match[1] && Number(match[2]) === 0) return null;
  return { start, end };
}

const server = createServer(async (request, response) => {
  if (request.url?.startsWith('/api/v1/')) {
    if (!backend) return response.writeHead(404).end();
    const proxy = upstream(request, result => {
      response.writeHead(result.statusCode, result.headers);
      pipeline(result, response, () => {});
    });
    proxy.on('error', () => {
      if (!response.headersSent) response.writeHead(502);
      response.end('Backend unavailable');
    });
    response.on('close', () => proxy.destroy());
    request.pipe(proxy);
    return;
  }
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    response.writeHead(405, { Allow: 'GET, HEAD' }).end();
    return;
  }

  let pathname;
  try {
    pathname = decodeURIComponent(new URL(request.url, 'http://127.0.0.1').pathname);
  } catch {
    response.writeHead(400).end('Invalid URL');
    return;
  }
  if (pathname === '/admin') {
    response.writeHead(308, { Location: '/admin/' }).end();
    return;
  }
  if (/^\/auth\/social\/(google|kakao)$/.test(pathname)) pathname += '/';

  const file = resolve(root, '.' + pathname + (pathname.endsWith('/') ? 'index.html' : ''));
  const pathFromRoot = relative(root, file);
  if (pathFromRoot === '..' || pathFromRoot.startsWith('..' + sep) || isAbsolute(pathFromRoot)) {
    response.writeHead(404).end('Not found');
    return;
  }
  const info = await stat(file).catch(() => null);
  if (response.destroyed || response.closed || response.writableEnded) return;
  if (!info?.isFile()) {
    response.writeHead(404).end('Not found');
    return;
  }

  const extension = extname(file);
  const headers = {
    'Content-Type': types[extension] ?? 'application/octet-stream',
    'Content-Length': info.size,
    'Cache-Control': 'no-cache'
  };
  let range;
  if (extension === '.mp3') {
    headers['Accept-Ranges'] = 'bytes';
    if (request.headers.range) {
      range = audioRange(request.headers.range, info.size);
      if (!range) {
        response.writeHead(416, { 'Content-Range': 'bytes */' + info.size }).end();
        return;
      }
      headers['Content-Length'] = range.end - range.start + 1;
      headers['Content-Range'] = 'bytes ' + range.start + '-' + range.end + '/' + info.size;
    }
  }
  response.writeHead(range ? 206 : 200, headers);
  if (request.method === 'HEAD') return response.end();

  const source = createReadStream(file, range);
  try {
    pipeline(source, response, () => {});
  } catch {
    source.destroy();
    response.destroy();
  }
});

server.on('upgrade', (request, socket, head) => {
  if (!backend || request.url !== '/ws-stomp') {
    socket.end('HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n');
    return;
  }
  const proxy = upstream(request, result => {
    result.resume();
    socket.end(`HTTP/1.1 ${result.statusCode} ${result.statusMessage}\r\nConnection: close\r\n\r\n`);
  });
  proxy.on('upgrade', (result, upstreamSocket, upstreamHead) => {
    socket.write(`HTTP/1.1 ${result.statusCode} ${result.statusMessage}\r\n`);
    for (let index = 0; index < result.rawHeaders.length; index += 2) {
      socket.write(result.rawHeaders[index] + ': ' + result.rawHeaders[index + 1] + '\r\n');
    }
    socket.write('\r\n');
    if (upstreamHead.length) socket.write(upstreamHead);
    if (head.length) upstreamSocket.write(head);
    socket.on('error', () => upstreamSocket.destroy());
    socket.on('close', () => upstreamSocket.destroy());
    upstreamSocket.on('error', () => socket.destroy());
    upstreamSocket.on('close', () => socket.end());
    socket.pipe(upstreamSocket).pipe(socket);
  });
  proxy.on('error', () => socket.end('HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n'));
  proxy.end();
});

server.listen(port, values.host, () => {
  const { address, family, port } = server.address();
  const localHost = { '0.0.0.0': '127.0.0.1', '::': '::1' }[address] ?? address;
  const urlHost = family === 'IPv6' ? `[${localHost}]` : localHost;
  console.log(`Kkagong frontend: http://${urlHost}:${port}/ (listening on ${address})`);
});
