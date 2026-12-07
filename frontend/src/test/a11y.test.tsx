import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { axe } from 'vitest-axe'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import type { CaseDetail, Comparison, Diff, History, Metrics, Overview, Report, Run, Settings } from '../api/types'
import { AppRoutes } from '../App'
import { ThemeProvider } from '../theme/ThemeProvider'

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver = ResizeObserverStub as unknown as typeof ResizeObserver

// jsdom has no layout engine, so axe cannot evaluate colour contrast here; that rule is disabled and must be checked in
// a real browser. Everything else (names, roles, labels, table structure, landmarks, ARIA validity) is checked.
const RULES = { rules: { 'color-contrast': { enabled: false } } }

const metrics = (provider: string, over: Partial<Metrics> = {}): Metrics => ({
  provider, synthetic: true, scope: 'OVERALL', scopeValue: '', tp: 3, fp: 1, fn: 2, cleanCases: 9, cleanCasesFlagged: 1,
  totalExecutions: 36, failedExecutions: 0, skippedExecutions: 0, precision: 0.75, recall: 0.6, f1: 0.667,
  falsePositiveRate: 0.1, severityWeightedRecall: 0.5, criticalDetectionRate: null, duplicateRate: 0, averageLatencyMs: 12,
  failureRate: 0, costPerReview: null, costPerTruePositive: null, actionabilityHeuristic: 0.4, actionabilityTruePositives: 0.8, ...over,
})

const run = (id: number): Run => ({
  id, status: 'COMPLETED', createdAt: '2026-12-02T10:00:00Z', startedAt: null, finishedAt: null, datasetName: 'core',
  datasetVersion: '1', datasetHash: 'h', appVersion: '0.1.0', configHash: 'c', configuration: null, totalExecutions: 10,
  completedExecutions: 10, errorMessage: null, warnings: [], synthetic: true,
})

const overview: Overview = {
  totalRuns: 2, completedRuns: 2, providersEvaluated: 2, datasetCases: 36, cleanCases: 9, averagePrecision: 0.5,
  averageRecall: 0.5, averageF1: 0.5, providerFailureRate: 0, includesSynthetic: true, latestRunId: 2,
}

const finding = { filePath: 'A.java', lineStart: 3, lineEnd: 3, category: 'SQL_INJECTION', severity: 'HIGH', message: 'Query is built by concatenation',
  suggestion: 'Use a prepared statement', outcome: 'TRUE_POSITIVE', matchScore: 0.9 }

const report: Report = {
  formatVersion: '1', containsSyntheticProviders: true, notes: ['Synthetic'],
  run: { id: 2, status: 'COMPLETED', createdAt: '2026-12-02T10:00:00Z', startedAt: null, finishedAt: null, appVersion: '0.1.0',
    configHash: 'cfg', configuration: { providers: ['a'] }, warnings: [] },
  dataset: { name: 'core', version: '1', contentHash: 'dh', caseCount: 36 },
  providers: [{ key: 'alpha', kind: 'MOCK', synthetic: true, version: 'v' }],
  metrics: [metrics('alpha'), metrics('alpha', { scope: 'CATEGORY', scopeValue: 'SQL_INJECTION' })],
  executions: [{ caseId: 'RB-1', provider: 'alpha', repeat: 0, status: 'OK', latencyMs: 5, error: null, findings: [finding] }],
  falsePositives: [], falseNegatives: [{ caseId: 'RB-2', provider: 'alpha', repeat: 0, reason: 'NOT_DETECTED', lineStart: 4, lineEnd: 4,
    category: 'RACE_CONDITION', severity: 'HIGH', message: 'Unsynchronized counter' }],
  errors: [{ caseId: 'RB-3', provider: 'alpha', repeat: 0, status: 'TIMEOUT', message: 'Timed out' }],
}

const detail: CaseDetail = {
  id: 'RB-1', language: 'java', category: 'SQL_INJECTION', severity: 'HIGH', clean: false, description: 'Add search', filePath: 'A.java',
  originalCode: 'a', modifiedCode: 'b', gitDiff: 'd', explanation: 'e', remediation: 'r', verifiedBy: 'authors', verifiedAt: '2026-12-02',
  expectedFindings: [{ lineStart: 3, lineEnd: 3, category: 'SQL_INJECTION', severity: 'HIGH', message: 'm', rootCause: null, remediation: null }],
}

function mockApi() {
  vi.spyOn(api, 'overview').mockResolvedValue(overview)
  vi.spyOn(api, 'providers').mockResolvedValue([{ key: 'alpha', displayName: 'A', kind: 'MOCK', synthetic: true, version: 'v' }])
  vi.spyOn(api, 'runs').mockResolvedValue({ items: [run(2), run(1)], page: 0, size: 50, totalItems: 2, totalPages: 1 })
  const cmp: Comparison = { runId: 2, containsSyntheticProviders: true, note: 'Synthetic', leaderboard: [metrics('alpha'), metrics('beta', { precision: null })] }
  vi.spyOn(api, 'comparison').mockResolvedValue(cmp)
  vi.spyOn(api, 'datasets').mockResolvedValue([{ id: 1, name: 'core', version: '1', contentHash: 'h', caseCount: 36, cleanCount: 9 }])
  vi.spyOn(api, 'cases').mockResolvedValue({
    items: [{ id: 'RB-1', language: 'java', category: 'SQL_INJECTION', severity: 'HIGH', clean: false, description: 'Add search', filePath: 'A.java', expectedFindingCount: 1 }],
    page: 0, size: 10, totalItems: 1, totalPages: 1,
  })
  vi.spyOn(api, 'caseDetail').mockResolvedValue(detail)
  const h: History = {
    points: [1, 2].map((id) => ({ runId: id, runAt: '2026-12-02T10:00:00Z', provider: 'alpha', synthetic: true, datasetHash: 'h', configHash: 'c',
      precision: 0.5, recall: 0.5, f1: 0.5, falsePositiveRate: 0.1, failureRate: 0, averageLatencyMs: 5, failedExecutions: 0, totalExecutions: 36 })),
    mixedDatasets: false, warnings: [],
  }
  vi.spyOn(api, 'history').mockResolvedValue(h)
  const d: Diff = { baseRunId: 1, otherRunId: 2, comparable: true, warnings: [], providers: [{ provider: 'alpha', synthetic: true, inBase: true, inOther: true,
    precision: 0.5, recall: 0.5, f1: 0.5, falsePositiveRate: 0.1, failureRate: 0, precisionDelta: 0.1, recallDelta: 0, f1Delta: 0.05, falsePositiveRateDelta: -0.1, failureRateDelta: 0 }] }
  vi.spyOn(api, 'diff').mockResolvedValue(d)
  const st: Settings = { credentialStorageEnabled: true, limits: { maxParallelism: 8, defaultTimeoutSeconds: 60, maxTimeoutSeconds: 600, rateLimitPerMinute: 60 },
    providers: [{ key: 'ext', displayName: 'E', kind: 'EXTERNAL', synthetic: false, enabled: true, usesCredential: true, hasStoredCredential: false,
      credentialFromEnvironment: false, configured: false, configVersion: 0, updatedAt: null }] }
  vi.spyOn(api, 'settings').mockResolvedValue(st)
  vi.spyOn(api, 'report').mockResolvedValue(report)
  vi.spyOn(api, 'variance').mockResolvedValue([])
  vi.spyOn(api, 'ratingSummary').mockResolvedValue({ runId: 2, note: 'QUALITATIVE', providers: [] })
  vi.spyOn(api, 'ratingQueue').mockResolvedValue({
    items: [{ findingId: 1, caseId: 'RB-1', provider: 'alpha', repeat: 0, outcome: 'TRUE_POSITIVE', filePath: 'A.java', lineStart: 3, lineEnd: 3,
      category: 'SQL_INJECTION', severity: 'HIGH', message: 'Query is built by concatenation', suggestion: null, ratings: [] }],
    page: 0, size: 10, totalItems: 1, totalPages: 1,
  })
}

const renderAt = (path: string) =>
  render(
    <ThemeProvider>
      <MemoryRouter initialEntries={[path]}><AppRoutes /></MemoryRouter>
    </ThemeProvider>,
  )

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  mockApi()
})
afterEach(() => vi.restoreAllMocks())

async function assertAccessible(container: HTMLElement) {
  const results = await axe(container, RULES)
  const summary = results.violations.map((v) => `${v.id} (${v.impact}): ${v.help} -> ${v.nodes.map((n) => n.target.join(' ')).join(' | ')}`)
  expect(summary, summary.join('\n')).toEqual([])
}

describe('accessibility (axe, colour contrast excluded)', () => {
  it.each([
    ['overview', '/', 'Benchmark runs'],
    ['provider comparison', '/compare?run=2', 'Leaderboard (ranked by F1)'],
    ['history', '/history', 'F1 across runs'],
    ['benchmark explorer', '/explorer', '1 cases'],
    ['execution center', '/execute', 'Configure benchmark'],
    ['report', '/reports/2', 'Benchmark configuration'],
  ])('%s has no axe violations', async (_name, path, marker) => {
    const { container } = renderAt(path)
    await screen.findByText(marker)
    await assertAccessible(container)
  })

  it('settings has no axe violations before and after unlocking', async () => {
    const { container, unmount } = renderAt('/settings')
    await screen.findByText(/enter the api key/i)
    await assertAccessible(container)
    unmount()

    sessionStorage.setItem('reviewbench.apiKey', 'k')
    const second = renderAt('/settings')
    await screen.findAllByText('Providers')
    await assertAccessible(second.container)
  })

  it('an opened case, an opened rating form and error states have no axe violations', async () => {
    const explorer = renderAt('/explorer')
    await userEvent.click(await screen.findByRole('button', { name: /RB-1/ }))
    await screen.findByText('Expected findings')
    await assertAccessible(explorer.container)
    explorer.unmount()

    const report = renderAt('/reports/2')
    await userEvent.click(await screen.findByRole('button', { name: /rate this finding/i }))
    await screen.findByLabelText('Your name')
    await assertAccessible(report.container)
    report.unmount()

    vi.spyOn(api, 'overview').mockRejectedValue(new ApiError(500, 'Internal server error'))
    const failing = renderAt('/')
    await screen.findByRole('alert')
    await assertAccessible(failing.container)
    failing.unmount()

    vi.spyOn(api, 'runs').mockResolvedValue({ items: [], page: 0, size: 50, totalItems: 0, totalPages: 0 })
    const empty = renderAt('/compare')
    await screen.findByText('No completed runs')
    await assertAccessible(empty.container)
  })

  it('the page has a single main landmark, a labelled nav and a h1 on every route', async () => {
    for (const path of ['/', '/compare', '/history', '/explorer', '/execute', '/settings', '/reports/2']) {
      const view = renderAt(path)
      await screen.findByRole('heading', { level: 1 })
      expect(screen.getAllByRole('main'), path).toHaveLength(1)
      expect(screen.getByRole('navigation', { name: 'Main' }), path).toBeInTheDocument()
      view.unmount()
    }
  })
})
