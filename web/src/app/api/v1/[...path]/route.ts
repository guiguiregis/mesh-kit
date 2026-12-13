import { getEngine, Problem, type Result } from "@/server/engine"

const MAX_BODY = 65_536

/**
 * Dispatch a request to the engine.
 * @param request 
 * @param path 
 * @returns 
 */
async function dispatch(request: Request, path: string[]) {
  const denied = assertWrite(request)
  if (denied) return denied
  const length = request.headers.get("content-length")
  if (length && Number(length) > MAX_BODY) {
    return json(problemResult(413, "urn:meshline:problem:payload-too-large", "Payload too large", "Request body must be 64KB or smaller"))
  }
  const upstream = process.env.MESHLINE_API_URL
  if (upstream) return proxy(request, upstream)
  const raw = request.method === "GET" || request.method === "HEAD" ? "" : await request.text()
  if (raw.length > MAX_BODY) {
    return json(problemResult(413, "urn:meshline:problem:payload-too-large", "Payload too large", "Request body must be 64KB or smaller"))
  }
  try {
    const url = new URL(request.url)
    const result = getEngine().handle(request.method, path, url.searchParams, raw, request.headers)
    return json(result)
  } catch (error) {
    if (error instanceof Problem) {
      return json(problemResult(error.status, error.type, error.title, error.message))
    }
    console.error(error)
    return json(problemResult(500, "urn:meshline:problem:internal", "Internal error", "The control plane failed while handling this request."))
  }
}

function assertWrite(request: Request) {
  if (request.method === "GET" || request.method === "HEAD") return null
  const site = request.headers.get("sec-fetch-site")
  if (site && site !== "same-origin" && site !== "none") {
    return json(problemResult(403, "urn:meshline:problem:forbidden", "Forbidden", "This request did not come from the console."))
  }
  if (!site) {
    const origin = request.headers.get("origin")
    if (!origin || origin === "null") {
      return json(problemResult(403, "urn:meshline:problem:forbidden", "Forbidden", "This request did not come from the console."))
    }
  }
  return null
}

async function proxy(request: Request, upstream: string) {
  const incoming = new URL(request.url)
  const target = new URL(incoming.pathname + incoming.search, upstream.endsWith("/") ? upstream : upstream + "/")
  const headers = new Headers()
  const contentType = request.headers.get("content-type")
  if (contentType) headers.set("content-type", contentType)
  const key = request.headers.get("idempotency-key")
  if (key) headers.set("idempotency-key", key)
  const match = request.headers.get("if-match")
  if (match) headers.set("if-match", match)
  const init: RequestInit = { method: request.method, headers }
  if (request.method !== "GET" && request.method !== "HEAD") init.body = await request.text()
  const response = await fetch(target, init)
  const text = await response.text()
  const out = new Headers()
  out.set("API-Version", "1")
  const type = response.headers.get("content-type")
  if (type) out.set("content-type", type)
  for (const name of ["location", "etag", "idempotent-replayed"]) {
    const value = response.headers.get(name)
    if (value) out.set(name, value)
  }
  return new Response(text, { status: response.status, headers: out })
}

function problemResult(status: number, type: string, title: string, detail: string): Result {
  return { status, body: { type, title, status, detail } }
}

function json(result: Result) {
  const headers = new Headers(result.headers)
  headers.set("API-Version", "1")
  if (result.status === 204) return new Response(null, { status: 204, headers })
  headers.set("content-type", result.status >= 400 ? "application/problem+json" : "application/json")
  return new Response(JSON.stringify(result.body), { status: result.status, headers })
}

export function GET(request: Request, context: { params: Promise<{ path: string[] }> }) {
  return context.params.then((params) => dispatch(request, params.path))
}

export function POST(request: Request, context: { params: Promise<{ path: string[] }> }) {
  return context.params.then((params) => dispatch(request, params.path))
}
