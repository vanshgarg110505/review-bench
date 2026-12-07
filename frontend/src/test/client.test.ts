import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, apiKey } from '../api/client'

const jsonResponse = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

beforeEach(() => sessionStorage.clear())
afterEach(() => vi.restoreAllMocks())

describe('api client', () => {
  it('sends the API key only when one is stored, and JSON content type only with a body', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(jsonResponse([]))
    await api.providers()
    let headers = fetchMock.mock.calls[0][1]!.headers as Headers
    expect(headers.has('X-API-Key')).toBe(false)
    expect(headers.has('Content-Type')).toBe(false)

    apiKey.set('abc')
    fetchMock.mockResolvedValue(jsonResponse({ id: 1, status: 'PENDING' }, 202))
    await api.startRun({ providers: ['x'] })
    headers = fetchMock.mock.calls[1][1]!.headers as Headers
    expect(headers.get('X-API-Key')).toBe('abc')
    expect(headers.get('Content-Type')).toBe('application/json')
  })

  it('turns error bodies into ApiError with message and validation details', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      jsonResponse({ status: 400, message: 'Validation failed', details: ['repeats: must be at most 20'] }, 400),
    )
    const err = await api.startRun({ providers: ['x'] }).catch((e) => e)
    expect(err).toBeInstanceOf(ApiError)
    expect(err.status).toBe(400)
    expect(err.message).toBe('Validation failed: repeats: must be at most 20')
  })

  it('reports a friendly message when the backend is unreachable', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))
    const err = await api.overview().catch((e) => e)
    expect(err).toBeInstanceOf(ApiError)
    expect(err.status).toBe(0)
    expect(err.message).toMatch(/cannot reach/i)
  })

  it('survives non-JSON error bodies', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('<html>bad gateway</html>', { status: 502, statusText: 'Bad Gateway' }))
    const err = await api.overview().catch((e) => e)
    expect(err.status).toBe(502)
    expect(err.message).toBe('Bad Gateway')
  })

  it('encodes filters and path segments', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => jsonResponse({ items: [] }))
    await api.cases(1, { language: 'java', category: '', clean: false, page: 2 })
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/datasets/1/cases?language=java&clean=false&page=2')
    await api.caseDetail(1, 'RB 1/../x')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/datasets/1/cases/RB%201%2F..%2Fx')
  })
})
