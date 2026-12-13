export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export async function api<T>(path: string, init: { method?: string; body?: unknown; key?: string; ifMatch?: string } = {}) {
  const headers: Record<string, string> = {}
  if (init.body !== undefined) headers["content-type"] = "application/json"
  if (init.key) headers["Idempotency-Key"] = init.key
  if (init.ifMatch) headers["If-Match"] = init.ifMatch
  const response = await fetch(path, {
    method: init.method ?? (init.body === undefined ? "GET" : "POST"),
    headers,
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
  })
  if (response.status === 204) return { status: 204, body: null as T, etag: response.headers.get("etag") }
  const text = await response.text()
  const body = text ? JSON.parse(text) : null
  if (!response.ok) {
    throw new ApiError(response.status, body?.detail || "The control plane rejected the request.")
  }
  return { status: response.status, body: body as T, etag: response.headers.get("etag") }
}
