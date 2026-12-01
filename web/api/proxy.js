export const config = { api: { bodyParser: false } };

export default async function handler(request, response) {
  const backend = process.env.BACKEND_URL;
  if (!backend) {
    response.status(503).json({ message: 'Backend chưa được cấu hình.' });
    return;
  }

  const incoming = new URL(request.url, 'http://localhost');
  const path = incoming.searchParams.get('path');
  if (!path) {
    response.status(400).json({ message: 'Thiếu đường dẫn API.' });
    return;
  }
  incoming.searchParams.delete('path');
  const target = new URL('/api/v1/' + path + incoming.search, backend);
  const headers = new Headers();
  for (const name of ['authorization', 'content-type', 'idempotency-key', 'x-request-id']) {
    const value = request.headers[name];
    if (value) headers.set(name, value);
  }
  headers.set('ngrok-skip-browser-warning', 'true');

  try {
    const body = ['GET', 'HEAD'].includes(request.method)
      ? undefined
      : Buffer.concat(await Array.fromAsync(request));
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
