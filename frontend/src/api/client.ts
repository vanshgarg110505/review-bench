import type { HumanRating, QueueItem, RatingRunSummary, RotationResult, Report, Variance, Diff, History, ProviderSetting, ProviderUpdate, Settings, CaseDetail, CaseSummary, Comparison, Dataset, Metrics, Overview, Page, Provider, Run, RunRequest } from './types'

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

const KEY_STORAGE = 'reviewbench.apiKey'

export const apiKey = {
  get: () => sessionStorage.getItem(KEY_STORAGE) ?? '',
  set: (v: string) => (v ? sessionStorage.setItem(KEY_STORAGE, v) : sessionStorage.removeItem(KEY_STORAGE)),
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers)
  if (init?.body) headers.set('Content-Type', 'application/json')
  const key = apiKey.get()
  if (key) headers.set('X-API-Key', key)

  let res: Response
  try {
    res = await fetch(path, { ...init, headers })
  } catch {
    throw new ApiError(0, 'Cannot reach the ReviewBench API. Is the backend running?')
  }
  if (!res.ok) {
    let message = res.statusText || `Request failed (${res.status})`
    try {
      const body = await res.json()
      if (typeof body?.message === 'string') message = body.message
      if (Array.isArray(body?.details) && body.details.length) message += `: ${body.details.join('; ')}`
    } catch {
      /* non-JSON error body */
    }
    throw new ApiError(res.status, message)
  }
  return (await res.json()) as T
}

const qs = (params: Record<string, string | number | boolean | undefined>) => {
  const p = new URLSearchParams()
  Object.entries(params).forEach(([k, v]) => v !== undefined && v !== '' && p.set(k, String(v)))
  const s = p.toString()
  return s ? `?${s}` : ''
}

export const api = {
  overview: () => request<Overview>('/api/v1/analytics/overview'),
  providers: () => request<Provider[]>('/api/v1/providers'),
  datasets: () => request<Dataset[]>('/api/v1/datasets'),
  cases: (datasetId: number, f: { language?: string; category?: string; severity?: string; clean?: boolean; page?: number; size?: number }) =>
    request<Page<CaseSummary>>(`/api/v1/datasets/${datasetId}/cases${qs(f)}`),
  caseDetail: (datasetId: number, caseId: string) =>
    request<CaseDetail>(`/api/v1/datasets/${datasetId}/cases/${encodeURIComponent(caseId)}`),
  runs: (page = 0, size = 20) => request<Page<Run>>(`/api/v1/benchmarks${qs({ page, size })}`),
  run: (id: number) => request<Run>(`/api/v1/benchmarks/${id}`),
  comparison: (id: number) => request<Comparison>(`/api/v1/benchmarks/${id}/comparison`),
  metrics: (id: number, scope?: string) => request<Metrics[]>(`/api/v1/benchmarks/${id}/results${qs({ scope })}`),
  ratingQueue: (runId: number, f: { provider?: string; unratedOnly?: boolean; page?: number; size?: number }) =>
    request<Page<QueueItem>>(`/api/v1/benchmarks/${runId}/rating-queue${qs(f)}`),
  ratingSummary: (runId: number) => request<RatingRunSummary>(`/api/v1/benchmarks/${runId}/human-ratings`),
  rateFinding: (findingId: number, body: HumanRating) =>
    request<HumanRating>(`/api/v1/findings/${findingId}/rating`, { method: 'PUT', body: JSON.stringify(body) }),
  rotateCredentials: () => request<RotationResult>('/api/v1/settings/rotate-credentials', { method: 'POST' }),
  report: (runId: number) => request<Report>(`/api/v1/reports/${runId}`),
  variance: (runId: number) => request<Variance[]>(`/api/v1/benchmarks/${runId}/variance`),
  history: (provider?: string) => request<History>(`/api/v1/analytics/history${qs({ provider })}`),
  diff: (base: number, other: number) => request<Diff>(`/api/v1/benchmarks/compare${qs({ base, other })}`),
  settings: () => request<Settings>('/api/v1/settings'),
  updateProvider: (key: string, body: ProviderUpdate) =>
    request<ProviderSetting>(`/api/v1/settings/providers/${encodeURIComponent(key)}`, { method: 'PUT', body: JSON.stringify(body) }),
  startRun: (body: RunRequest) =>
    request<{ id: number; status: string }>('/api/v1/benchmarks/run', { method: 'POST', body: JSON.stringify(body) }),
}
