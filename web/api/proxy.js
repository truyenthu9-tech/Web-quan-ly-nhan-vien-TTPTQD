export const config = { api: { bodyParser: false } };

const publicRoutes = new Set(['auth', 'accounts', 'projects', 'schedules', 'statistics', 'imports', 'notifications', 'reports']);
const defaultRequestLimit = 9 * 1024 * 1024;

export default async function handler(request, response) {
  let backend;
  try {
    backend = new URL(process.env.BACKEND_URL);
    if (!['http:', 'https:'].includes(backend.protocol) || backend.username || backend.password) throw new Error();
  } catch {
    response.status(503).json({ message: 'Backend chưa được cấu hình.' });
    return;
  }

  const incoming = new URL(request.url, 'http://localhost');
  const [path, duplicate] = incoming.searchParams.getAll('path');
  if (duplicate !== undefined || !path || !/^[A-Za-z0-9_-]+(?:\/[A-Za-z0-9_-]+)*$/.test(path)
      || !publicRoutes.has(path.split('/')[0])) {
    response.status(400).json({ message: 'Đường dẫn API không hợp lệ.' });
    return;
  }
  incoming.searchParams.delete('path');
  const pathname = '/api/v1/' + path;
  const target = new URL(pathname, backend);
  if (target.origin !== backend.origin || target.pathname !== pathname) {
    response.status(400).json({ message: 'Đường dẫn API không hợp lệ.' });
    return;
  }
  target.search = incoming.search;
  const headers = new Headers();
  for (const name of ['authorization', 'content-type', 'idempotency-key', 'x-request-id']) {
    const value = request.headers[name];
    if (value) headers.set(name, value);
  }
  headers.set('ngrok-skip-browser-warning', 'true');

  try {
    let body;
    if (!['GET', 'HEAD'].includes(request.method)) {
      const configuredLimit = Number(process.env.PROXY_MAX_REQUEST_BYTES);
      const limit = Number.isSafeInteger(configuredLimit) && configuredLimit > 0 ? configuredLimit : defaultRequestLimit;
      const tooLarge = () => response.status(413).json({ message: 'Kích thước yêu cầu vượt giới hạn.' });
      if (Number(request.headers['content-length']) > limit) {
        tooLarge();
        return;
      }
      const chunks = [];
      let length = 0;
      for await (const chunk of request.iterator({ destroyOnReturn: false })) {
        length += chunk.length;
        if (length > limit) {
          tooLarge();
          return;
        }
        chunks.push(chunk);
      }
      body = Buffer.concat(chunks, length);
    }
    const result = await fetch(target, { method: request.method, headers, body, redirect: 'manual' });
    response.status(result.status);
    for (const name of ['content-type', 'x-request-id']) {
      const value = result.headers.get(name);
      if (value) response.setHeader(name, value);
    }
    response.send(Buffer.from(await result.arrayBuffer()));
  } catch {
    response.status(503).json({ message: 'Không kết nối được backend.' });
  }
}
