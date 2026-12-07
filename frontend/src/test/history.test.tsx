import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import { pctDelta } from '../api/format'
import type { Diff, History, HistoryPoint } from '../api/types'
import { HistoryPage } from '../pages/History'

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
globalThis.ResizeObserver = ResizeObserverStub as unknown as typeof ResizeObserver

const point = (runId: number, provider: string, f1: number | null, over: Partial<HistoryPoint> = {}): HistoryPoint => ({
  runId, runAt: '2026-12-02T10:00:00Z', provider, synthetic: true, datasetHash: 'h', configHash: 'c', precision: f1,
  recall: f1, f1, falsePositiveRate: 0.1, failureRate: 0, averageLatencyMs: 10, failedExecutions: 0, totalExecutions: 36, ...over,
})

const wrap = () => render(<MemoryRouter><HistoryPage /></MemoryRouter>)
afterEach(() => vi.restoreAllMocks())

describe('pctDelta', () => {
  it('signs deltas in percentage points and shows undefined as a dash', () => {
    expect(pctDelta(0.05)).toBe('+5.0 pp')
    expect(pctDelta(-0.1234)).toBe('-12.3 pp')
    expect(pctDelta(0)).toBe('0.0 pp')
    expect(pctDelta(null)).toBe('—')
  })
})

describe('History page', () => {
  it('shows an empty state with no runs', async () => {
    vi.spyOn(api, 'history').mockResolvedValue({ points: [], mixedDatasets: false, warnings: [] })
    wrap()
    expect(await screen.findByText('No completed runs yet')).toBeInTheDocument()
  })

  it('shows loading then an error with retry', async () => {
    vi.spyOn(api, 'history').mockRejectedValue(new ApiError(500, 'Internal server error'))
    wrap()
    expect(screen.getByRole('status')).toBeInTheDocument()
    expect(await screen.findByRole('alert')).toHaveTextContent('Internal server error')
    expect(screen.getByRole('button', { name: /retry/i })).toBeInTheDocument()
  })

  it('says a trend needs two runs when there is only one, and hides the comparison', async () => {
    vi.spyOn(api, 'history').mockResolvedValue({ points: [point(1, 'a', 0.5)], mixedDatasets: false, warnings: [] })
    wrap()
    expect(await screen.findByText(/needs at least two/i)).toBeInTheDocument()
    expect(screen.queryByText('Compare two runs')).not.toBeInTheDocument()
  })

  it('surfaces server warnings and the synthetic banner', async () => {
    const h: History = {
      points: [point(1, 'a', 0.5), point(2, 'a', 0.6)], mixedDatasets: true,
      warnings: ['Runs span more than one dataset content hash; scores across different datasets are not directly comparable.'],
    }
    vi.spyOn(api, 'history').mockResolvedValue(h)
    vi.spyOn(api, 'diff').mockResolvedValue({ baseRunId: 1, otherRunId: 2, comparable: true, warnings: [], providers: [] })
    wrap()
    const notes = await screen.findAllByRole('note')
    expect(notes.map((n) => n.textContent).join(' ')).toMatch(/dataset content hash/)
    expect(notes.map((n) => n.textContent).join(' ')).toMatch(/Synthetic data/)
  })

  it('compares runs: shows deltas with sign, warnings, and a dash for undefined metrics', async () => {
    vi.spyOn(api, 'history').mockResolvedValue({
      points: [point(1, 'a', 0.5), point(2, 'a', 0.75), point(2, 'silent', null)], mixedDatasets: false, warnings: [],
    })
    const diff: Diff = {
      baseRunId: 1, otherRunId: 2, comparable: false,
      warnings: ['The runs used different execution configurations (providers, filters, repeats or timeouts); only compare like for like.'],
      providers: [
        { provider: 'a', synthetic: true, inBase: true, inOther: true, precision: 0.75, recall: 0.75, f1: 0.75,
          falsePositiveRate: 0.2, failureRate: 0, precisionDelta: 0.25, recallDelta: 0.25, f1Delta: 0.25,
          falsePositiveRateDelta: -0.1, failureRateDelta: 0 },
        { provider: 'silent', synthetic: true, inBase: false, inOther: true, precision: null, recall: 0, f1: null,
          falsePositiveRate: 0, failureRate: 0, precisionDelta: null, recallDelta: null, f1Delta: null,
          falsePositiveRateDelta: null, failureRateDelta: null },
      ],
    }
    const spy = vi.spyOn(api, 'diff').mockResolvedValue(diff)
    wrap()

    const table = await screen.findByRole('table', { name: /change in metrics/i })
    expect(spy).toHaveBeenCalledWith(1, 2)
    const rows = Array.from(table.querySelectorAll('tbody tr'))
    expect(rows[0]).toHaveTextContent('+25.0 pp')
    expect(rows[0]).toHaveTextContent('-10.0 pp')
    expect(rows[1]).toHaveTextContent('only in other run')
    expect(rows[1].querySelectorAll('td')[1]).toHaveTextContent('—')
    expect(screen.getAllByRole('note').map((n) => n.textContent).join(' ')).toMatch(/different execution configurations/)
    expect(screen.queryByText(/like-for-like comparison/)).not.toBeInTheDocument()
  })

  it('recomputes when a different run is chosen', async () => {
    vi.spyOn(api, 'history').mockResolvedValue({
      points: [point(1, 'a', 0.5), point(2, 'a', 0.6), point(3, 'a', 0.7)], mixedDatasets: false, warnings: [],
    })
    const spy = vi.spyOn(api, 'diff').mockResolvedValue({ baseRunId: 2, otherRunId: 3, comparable: true, warnings: [], providers: [] })
    wrap()
    await screen.findByText('Compare two runs')
    expect(spy).toHaveBeenLastCalledWith(2, 3)
    await userEvent.selectOptions(screen.getByLabelText('Base run'), '1')
    expect(spy).toHaveBeenLastCalledWith(1, 3)
  })
})
