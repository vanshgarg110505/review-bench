import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import type { Metrics, Report, Variance } from '../api/types'
import { ReportPage } from '../pages/Report'

const metrics = (provider: string, over: Partial<Metrics> = {}): Metrics => ({
  provider, synthetic: true, scope: 'OVERALL', scopeValue: '', tp: 3, fp: 1, fn: 2, cleanCases: 9, cleanCasesFlagged: 1,
  totalExecutions: 36, failedExecutions: 0, skippedExecutions: 0, precision: 0.75, recall: 0.6, f1: 0.667,
  falsePositiveRate: 0.111, severityWeightedRecall: 0.5, criticalDetectionRate: null, duplicateRate: 0,
  averageLatencyMs: 12, failureRate: 0, costPerReview: null, costPerTruePositive: null, actionabilityHeuristic: 0.42,
  actionabilityTruePositives: 0.8, ...over,
})

const finding = (message: string, outcome: string) => ({
  filePath: 'A.java', lineStart: 10, lineEnd: 12, category: 'SQL_INJECTION', severity: 'CRITICAL', message,
  suggestion: 'Use a PreparedStatement', outcome, matchScore: outcome === 'TRUE_POSITIVE' ? 0.9 : null,
})

const report = (): Report => ({
  formatVersion: '1', containsSyntheticProviders: true, notes: ['This run includes SYNTHETIC mock providers.'],
  run: { id: 7, status: 'COMPLETED', createdAt: '2026-12-02T10:00:00Z', startedAt: '2026-12-02T10:00:01Z',
    finishedAt: '2026-12-02T10:00:09Z', appVersion: '0.1.0', configHash: 'cfg-hash-abc',
    configuration: { providers: ['alpha', 'beta'], repeats: 2 }, warnings: ['Unknown provider ghost was not executed'] },
  dataset: { name: 'reviewbench-core', version: '1.0.0', contentHash: 'ds-hash-xyz', caseCount: 36 },
  providers: [
    { key: 'alpha', kind: 'MOCK', synthetic: true, version: 'mock-alpha' },
    { key: 'beta', kind: 'LOCAL_STATIC', synthetic: false, version: null },
  ],
  metrics: [
    metrics('alpha'), metrics('beta', { synthetic: false, precision: null, actionabilityHeuristic: null }),
    metrics('alpha', { scope: 'CATEGORY', scopeValue: 'SQL_INJECTION' }),
  ],
  executions: [
    { caseId: 'RB-0002', provider: 'alpha', repeat: 0, status: 'OK', latencyMs: 20, error: null,
      findings: [finding('Concatenated query is injectable', 'TRUE_POSITIVE'), finding('Spurious complaint', 'FALSE_POSITIVE')] },
    { caseId: 'RB-0003', provider: 'beta', repeat: 0, status: 'TIMEOUT', latencyMs: 60000, error: 'Timed out after PT1S', findings: [] },
  ],
  falsePositives: [{ caseId: 'RB-0002', provider: 'alpha', repeat: 0, finding: finding('Spurious complaint', 'FALSE_POSITIVE') }],
  falseNegatives: [
    { caseId: 'RB-0009', provider: 'alpha', repeat: 0, reason: 'NOT_DETECTED', lineStart: 5, lineEnd: 5, category: 'RACE_CONDITION', severity: 'HIGH', message: 'Unsynchronized counter' },
    { caseId: 'RB-0003', provider: 'beta', repeat: 0, reason: 'EXECUTION_TIMEOUT', lineStart: 7, lineEnd: 8, category: 'MEMORY_LEAK', severity: 'MEDIUM', message: 'Cache never evicts' },
  ],
  errors: [{ caseId: 'RB-0003', provider: 'beta', repeat: 0, status: 'TIMEOUT', message: 'Timed out after PT1S' }],
})

const stat = (mean: number | null, sd: number | null, n = 2) => ({ n, mean, stdDev: sd, min: mean, max: mean })
const variance = (): Variance[] => [{
  provider: 'alpha', synthetic: true, repeats: 2, note: 'Synthetic provider: mock scenarios are deterministic, so repeats are expected to be identical.',
  precision: stat(0.75, 0.05), recall: stat(0.6, 0), f1: stat(0.667, null, 1), falsePositiveRate: stat(0.1, 0),
  failureRate: stat(0, 0), averageLatencyMs: stat(12, 3),
}]

const renderAt = (path: string) =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes><Route path="/reports/:runId" element={<ReportPage />} /></Routes>
    </MemoryRouter>,
  )

afterEach(() => vi.restoreAllMocks())

describe('Report page', () => {
  it('shows loading, then configuration, hashes, providers, methodology and the synthetic banner', async () => {
    vi.spyOn(api, 'report').mockResolvedValue(report())
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')
    expect(screen.getByRole('status')).toHaveTextContent(/loading report/i)
    expect(await screen.findByText('Benchmark configuration')).toBeInTheDocument()
    expect(screen.getByText('cfg-hash-abc')).toBeInTheDocument()
    expect(screen.getByText('ds-hash-xyz')).toBeInTheDocument()
    expect(screen.getByText(/reviewbench-core 1.0.0 \(36 cases\)/)).toBeInTheDocument()
    expect(screen.getByText(/Unknown provider ghost/)).toBeInTheDocument()
    expect(screen.getByText('mock-alpha', { exact: false })).toBeInTheDocument()
    expect(screen.getByText(/version not recorded/)).toBeInTheDocument()
    expect(screen.getByText('Evaluation methodology')).toBeInTheDocument()
    expect(screen.getAllByRole('note')[0]).toHaveTextContent(/SYNTHETIC/)
    expect(screen.getByRole('link', { name: 'findings CSV' })).toHaveAttribute('href', '/api/v1/reports/7/findings.csv')
  })

  it('shows undefined metrics as a dash and labels actionability as a heuristic', async () => {
    vi.spyOn(api, 'report').mockResolvedValue(report())
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')
    const table = await screen.findByRole('table', { name: /overall metrics per provider/i })
    const rows = Array.from(table.querySelectorAll('tbody tr'))
    expect(rows[0]).toHaveTextContent('75.0%')
    expect(rows[0]).toHaveTextContent('42.0%')
    const betaCells = Array.from(rows[1].querySelectorAll('td')).map((c) => c.textContent)
    expect(betaCells[2]).toBe('—')
    expect(betaCells[betaCells.length - 1]).toBe('—')
    expect(screen.getByText(/Actionability \(heuristic\)/)).toBeInTheDocument()
  })

  it('lists detected, missed, false-positive and error items per selected provider', async () => {
    vi.spyOn(api, 'report').mockResolvedValue(report())
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')

    expect(await screen.findByText('Detected issues (1)')).toBeInTheDocument()
    expect(screen.getByText('Concatenated query is injectable')).toBeInTheDocument()
    expect(screen.getByText('Missed issues (1)')).toBeInTheDocument()
    expect(screen.getByText('Unsynchronized counter')).toBeInTheDocument()
    expect(screen.getByText('False positives (1)')).toBeInTheDocument()
    expect(screen.getAllByText('Spurious complaint').length).toBeGreaterThan(0)
    expect(screen.getByText('Execution errors (0)')).toBeInTheDocument()
    expect(screen.getByText('Metric breakdown by category and language (1)')).toBeInTheDocument()

    await userEvent.selectOptions(screen.getByLabelText('Provider detail'), 'beta')
    expect(screen.getByText('Detected issues (0)')).toBeInTheDocument()
    expect(screen.getByText('Cache never evicts')).toBeInTheDocument()
    expect(screen.getByText('execution timeout')).toBeInTheDocument()
    const errors = screen.getByText('Execution errors (1)').closest('section')!
    expect(within(errors).getByText('Timed out after PT1S')).toBeInTheDocument()
  })

  it('shows variance with ± only when more than one repeat exists', async () => {
    vi.spyOn(api, 'report').mockResolvedValue(report())
    vi.spyOn(api, 'variance').mockResolvedValue(variance())
    renderAt('/reports/7')
    const table = await screen.findByRole('table', { name: /sample standard deviation/i })
    const cells = Array.from(table.querySelectorAll('tbody td')).map((c) => c.textContent)
    expect(cells[2]).toBe('75.0% ± 5.0 pp (n=2)')
    expect(cells[3]).toBe('60.0% ± 0.0 pp (n=2)')
    expect(cells[4]).toBe('66.7% (1 run, no spread)')
    expect(cells[5]).toBe('12 ms ± 3 ms (n=2)')
    expect(screen.getByText(/deterministic/)).toBeInTheDocument()
  })

  it('omits the variance section when the run had no repeats', async () => {
    vi.spyOn(api, 'report').mockResolvedValue(report())
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')
    await screen.findByText('Benchmark configuration')
    expect(screen.queryByText('Variance across repeats')).not.toBeInTheDocument()
  })

  it('explains a missing or unfinished report instead of failing', async () => {
    vi.spyOn(api, 'report').mockRejectedValue(new ApiError(409, 'Report is only available for completed runs (status: RUNNING)'))
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')
    expect(await screen.findByText('No report for this run')).toBeInTheDocument()
    expect(screen.getByText(/only available for completed runs/)).toBeInTheDocument()
  })

  it('shows other errors with retry, and rejects invalid ids without calling the API', async () => {
    const spy = vi.spyOn(api, 'report').mockRejectedValue(new ApiError(500, 'Internal server error'))
    vi.spyOn(api, 'variance').mockResolvedValue([])
    renderAt('/reports/7')
    expect(await screen.findByRole('alert')).toHaveTextContent('Internal server error')
    expect(screen.getByRole('button', { name: /retry/i })).toBeInTheDocument()

    spy.mockClear()
    renderAt('/reports/abc')
    expect(await screen.findByText('Invalid run id')).toBeInTheDocument()
    expect(spy).not.toHaveBeenCalled()
  })
})
