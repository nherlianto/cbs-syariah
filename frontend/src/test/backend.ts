import { expect, vi } from 'vitest'

export type Call = { method: string; path: string; query: URLSearchParams; body: unknown; token: string | null }
type Answer = { status?: number; body?: unknown }
type Handler = Answer | ((call: Call) => Answer | Promise<Answer>)

let unexpected: string[] = []

/** Run after every test. */
export function expectNoUnexpectedCalls() {
  const found = unexpected
  unexpected = []
  expect(found, 'calls that the test has no answer for').toEqual([])
}

/**
 * A fake backend behind the global fetch. Each route answers with its list of answers in turn, and then
 * keeps giving the last one. A call to anything else fails the test.
 */
export function backend(routes: Record<string, Handler | Handler[]>) {
  const calls: Call[] = []
  vi.stubGlobal('fetch', async (url: string, init: RequestInit = {}) => {
    const { pathname, searchParams } = new URL(url, 'http://localhost')
    const call: Call = {
      method: init.method ?? 'GET',
      path: pathname,
      query: searchParams,
      body: init.body ? JSON.parse(init.body as string) : undefined,
      token: new Headers(init.headers).get('Authorization'),
    }
    calls.push(call)
    const key = `${call.method} ${pathname}`
    const route = routes[key]
    if (!route) {
      unexpected.push(key)
      throw new TypeError(`no route ${key}`)
    }
    const handler = Array.isArray(route) ? (route.length > 1 ? route.shift()! : route[0]) : route
    const { status = 200, body = {} } = typeof handler === 'function' ? await handler(call) : handler
    return new Response(typeof body === 'string' ? body : JSON.stringify(body), { status })
  })
  return {
    calls,
    /** The calls of one route, without /api/me. */
    to: (key: string) => calls.filter((call) => `${call.method} ${call.path}` === key),
  }
}
