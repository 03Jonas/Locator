const TOKEN_KEY = 'locator.admin.token';

let token = localStorage.getItem(TOKEN_KEY) || '';

export function getToken() {
  return token;
}

export function setToken(t) {
  token = t || '';
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

export function clearToken() {
  setToken('');
}

export class ApiError extends Error {
  constructor(message, status, data) {
    super(message);
    this.status = status;
    this.data = data || {};
  }
}

function headers(extra = {}) {
  return {
    'Content-Type': 'application/json',
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...extra
  };
}

export async function api(path, { method = 'GET', body } = {}) {
  let res;
  try {
    res = await fetch(`/v1/admin${path}`, {
      method,
      headers: headers(),
      body: body === undefined ? undefined : JSON.stringify(body)
    });
  } catch {
    throw new ApiError('连不上服务，请检查服务端是否在运行', 0);
  }

  if (res.status === 401) {
    clearToken();
    window.dispatchEvent(new CustomEvent('auth:expired'));
    throw new ApiError('登录已失效，请重新登录', 401);
  }

  const type = res.headers.get('content-type') || '';
  if (!type.includes('application/json')) {
    const text = await res.text();
    throw new ApiError(text.slice(0, 160) || `服务返回异常（${res.status}）`, res.status);
  }

  const data = await res.json();
  if (!res.ok || data.ok === false) {
    throw new ApiError(data.message || '请求失败', res.status, data);
  }
  return data;
}

function triggerDownload(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1500);
}

export function downloadText(text, filename) {
  triggerDownload(new Blob([text], { type: 'text/csv;charset=utf-8' }), filename);
}

export async function downloadCsv(path, fallbackName) {
  const res = await fetch(`/v1/admin${path}`, { headers: headers() });
  if (res.status === 401) {
    clearToken();
    window.dispatchEvent(new CustomEvent('auth:expired'));
    throw new ApiError('登录已失效，请重新登录', 401);
  }
  if (!res.ok) throw new ApiError('导出失败，请重试', res.status);
  const blob = await res.blob();
  const cd = res.headers.get('content-disposition') || '';
  const match = /filename="?([^";]+)"?/.exec(cd);
  triggerDownload(blob, match ? match[1] : fallbackName);
}
