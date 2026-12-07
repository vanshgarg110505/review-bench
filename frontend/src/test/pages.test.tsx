import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import { pct } from '../api/format'
import type { Comparison as ComparisonData, Overview as OverviewData, Run } from '../api/types'
import { Comparison } from '../pages/Comparison'
import { Execution } from '../pages/Execution'
import { Overview } from '../pages/Overview'
import { ThemeProvider } from '../theme/ThemeProvider'

// Recharts needs layout APIs jsdom lacks.
class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver = ResizeObserverStub as unknown as typeof ResizeObserver

const overview: OverviewData = {
  totalRuns: 3,
  completedRuns: 2,
  providersEvaluated: 4,
  datasetCases: 36,
  cleanCases: 9,
  averagePrecision: 0.5,
  averageRecall: 0.625,
  averageF1: null,
  providerFailureRate: 0.1,
  includesSynthetic: true,
  latestRunId: 7,
}

const run = (over: Partial<Run> = {}): Run => ({
  id: 7, status: 'COMPLETED', createdAt: '2026-12-02T10:00:00Z', startedAt: null, finishedAt: null,
  datasetName: 'reviewbench-core', datasetVersion: '1.0.0', datasetHash: 'h', appVersion: '0.1.0', configHash: 'c',
  configuration: null, totalExecutions: 10, completedExecutions: 10, errorMessage: null, warnings: [], synthetic: true, ...over,
})

const metrics = (provider: string, f1: number | null) => ({
  provider, synthetic: true, scope: 'OVERALL', scopeValue: '', tp: 1, fp: 1, fn: 1, cleanCases: 9, cleanCasesFlagged: 3,
  totalExecutions: 36, failedExecutions: 0, skippedExecutions: 0, precision: f1, recall: f1, f1,
  falsePositiveRate: 0.33, severityWeightedRecall: 0.5, criticalDetectionRate: null, duplicateRate: 0,
  averageLatencyMs: 12, failureRate: 0, costPerReview: null, costPerTruePositive: null,
})

const wrap = (ui: React.ReactElement) =>
  render(
    <ThemeProvider>
      <MemoryRouter>{ui}</MemoryRouter>
    </ThemeProvider>,
  )

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
})
afterEach(() => vi.restoreAllMocks())

describe('formatting', () => {
  it('renders undefined metrics as a dash, never as zero', () => {
    expect(pct(null)).toBe('—')
    expect(pct(0)).toBe('0.0%')
    expect(pct(0.8333)).toBe('83.3%')
  })
})

describe('Overview', () => {
  it('shows a loading state, then the stats and the synthetic banner', async () => {
    vi.spyOn(api, 'overview').mockResolvedValue(overview)
    wrap(<Overview />)
    expect(screen.getByRole('status')).toHaveTextContent(/loading/i)
    expect(await screen.findByText('Benchmark runs')).toBeInTheDocument()
    expect(screen.getByText('36')).toBeInTheDocument()
    expect(screen.getByText('50.0%')).toBeInTheDocument()
    expect(screen.getByText('10.0%')).toBeInTheDocument()
    expect(screen.getByRole('note')).toHaveTextContent(/synthetic/i)
  })

  it('shows an error with retry that recovers', async () => {
    const spy = vi.spyOn(api, 'overview')
      .mockRejectedValueOnce(new ApiError(0, 'Cannot reach the ReviewBench API.'))
      .mockResolvedValueOnce(overview)
    wrap(<Overview />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Cannot reach the ReviewBench API.')
    await userEvent.click(screen.getByRole('button', { name: /retry/i }))
    expect(await screen.findByText('Benchmark runs')).toBeInTheDocument()
    expect(spy).toHaveBeenCalledTimes(2)
  })

  it('shows an empty state and no synthetic banner when there are no runs', async () => {
    vi.spyOn(api, 'overview').mockResolvedValue({
      ...overview, totalRuns: 0, completedRuns: 0, includesSynthetic: false, latestRunId: null,
      averagePrecision: null, averageRecall: null, averageF1: null, providerFailureRate: null,
    })
    wrap(<Overview />)
    expect(await screen.findByText('No benchmark runs yet')).toBeInTheDocument()
    expect(screen.queryByRole('note')).not.toBeInTheDocument()
  })
})

describe('Comparison', () => {
  it('ranks providers by F1 and marks synthetic ones', async () => {
    vi.spyOn(api, 'runs').mockResolvedValue({ items: [run()], page: 0, size: 50, totalItems: 1, totalPages: 1 })
    const data: ComparisonData = {
      runId: 7, containsSyntheticProviders: true, note: 'Contains SYNTHETIC mock providers.',
      leaderboard: [metrics('alpha', 0.9), metrics('beta', null)],
    }
    vi.spyOn(api, 'comparison').mockResolvedValue(data)
    wrap(<Comparison />)

    const table = await screen.findByRole('table', { name: /leaderboard/i })
    const rows = Array.from(table.querySelectorAll('tbody tr'))
    expect(rows).toHaveLength(2)
    expect(rows[0]).toHaveTextContent('alpha')
    expect(rows[0]).toHaveTextContent('90.0%')
    expect(rows[1]).toHaveTextContent('beta')
    expect(rows[1]).toHaveTextContent('—')
    expect(screen.getByRole('note')).toHaveTextContent('SYNTHETIC')
  })

  it('shows an empty state when no run has completed', async () => {
    vi.spyOn(api, 'runs').mockResolvedValue({
      items: [run({ status: 'FAILED' })], page: 0, size: 50, totalItems: 1, totalPages: 1,
    })
    wrap(<Comparison />)
    expect(await screen.findByText('No completed runs')).toBeInTheDocument()
  })

  it('surfaces API errors', async () => {
    vi.spyOn(api, 'runs').mockRejectedValue(new ApiError(500, 'Internal server error'))
    wrap(<Comparison />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Internal server error')
  })
})

describe('Execution center', () => {
  const providers = [
    { key: 'mock-a', displayName: 'A', kind: 'MOCK', synthetic: true, version: 'v' },
    { key: 'mock-b', displayName: 'B', kind: 'MOCK', synthetic: true, version: 'v' },
  ]

  it('keeps Start disabled until a provider is chosen, then starts a run with the API key', async () => {
    vi.spyOn(api, 'providers').mockResolvedValue(providers)
    vi.spyOn(api, 'runs').mockResolvedValue({ items: [], page: 0, size: 10, totalItems: 0, totalPages: 0 })
    const start = vi.spyOn(api, 'startRun').mockResolvedValue({ id: 9, status: 'PENDING' })
    vi.spyOn(api, 'run').mockResolvedValue(run({ id: 9, status: 'RUNNING', completedExecutions: 5, totalExecutions: 10 }))

    wrap(<Execution />)
    const button = await screen.findByRole('button', { name: /start benchmark/i })
    expect(button).toBeDisabled()

    await userEvent.click(screen.getByRole('checkbox', { name: /mock-a/ }))
    await userEvent.type(screen.getByLabelText(/api key/i), 'secret')
    expect(button).toBeEnabled()
    await userEvent.click(button)

    await waitFor(() => expect(start).toHaveBeenCalledWith({ providers: ['mock-a'], repeats: 1, timeoutSeconds: 60 }))
    expect(sessionStorage.getItem('reviewbench.apiKey')).toBe('secret')
    const bar = await screen.findByRole('progressbar')
    expect(bar).toHaveAttribute('aria-valuenow', '50')
  })

  it('shows the server error when starting fails', async () => {
    vi.spyOn(api, 'providers').mockResolvedValue(providers)
    vi.spyOn(api, 'runs').mockResolvedValue({ items: [], page: 0, size: 10, totalItems: 0, totalPages: 0 })
    vi.spyOn(api, 'startRun').mockRejectedValue(new ApiError(401, 'Missing or invalid X-API-Key'))
    wrap(<Execution />)
    await userEvent.click(await screen.findByRole('checkbox', { name: /mock-b/ }))
    await userEvent.click(screen.getByRole('button', { name: /start benchmark/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Missing or invalid X-API-Key')
  })
})
