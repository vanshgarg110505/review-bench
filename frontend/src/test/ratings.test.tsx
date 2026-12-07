import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import type { Page, QueueItem, RatingRunSummary, Settings } from '../api/types'
import { HumanRatings } from '../components/HumanRatings'
import { SettingsPage } from '../pages/Settings'

const item = (id: number, over: Partial<QueueItem> = {}): QueueItem => ({
  findingId: id, caseId: `RB-000${id}`, provider: 'alpha', repeat: 0, outcome: 'TRUE_POSITIVE', filePath: 'A.java',
  lineStart: 10, lineEnd: 10, category: 'SQL_INJECTION', severity: 'CRITICAL', message: `Concatenated query ${id}`,
  suggestion: 'Use a PreparedStatement', ratings: [], ...over,
})

const page = (items: QueueItem[]): Page<QueueItem> => ({ items, page: 0, size: 10, totalItems: items.length, totalPages: 1 })

const summary = (over: Partial<RatingRunSummary> = {}): RatingRunSummary => ({
  runId: 5, note: 'QUALITATIVE: human judgement by self-declared reviewers.', providers: [], ...over,
})

beforeEach(() => sessionStorage.clear())
afterEach(() => vi.restoreAllMocks())

const wrap = () => render(<MemoryRouter><HumanRatings runId={5} providers={['alpha', 'beta']} /></MemoryRouter>)

describe('HumanRatings', () => {
  it('labels the section qualitative and shows an empty state when nothing is left to rate', async () => {
    vi.spyOn(api, 'ratingSummary').mockResolvedValue(summary())
    vi.spyOn(api, 'ratingQueue').mockResolvedValue(page([]))
    wrap()
    expect(await screen.findByText('Nothing left to rate')).toBeInTheDocument()
    expect(screen.getByRole('note')).toHaveTextContent('QUALITATIVE')
    expect(screen.getByText('No ratings yet.')).toBeInTheDocument()
  })

  it('submits a rating with the reviewer name, scores and notes, then refreshes', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    const queue = vi.spyOn(api, 'ratingQueue').mockResolvedValue(page([item(1)]))
    vi.spyOn(api, 'ratingSummary').mockResolvedValue(summary())
    const rate = vi.spyOn(api, 'rateFinding').mockResolvedValue({ reviewer: 'Priya', specificity: 3, location: 2, explanation: 1, remediation: 3, notes: null })
    wrap()

    await userEvent.click(await screen.findByRole('button', { name: /rate this finding/i }))
    const save = screen.getByRole('button', { name: 'Save rating' })
    expect(save).toBeDisabled()
    await userEvent.type(screen.getByLabelText('Your name'), 'Priya')
    await userEvent.selectOptions(screen.getByLabelText('Specificity for finding 1'), '3')
    await userEvent.selectOptions(screen.getByLabelText('Location for finding 1'), '2')
    await userEvent.selectOptions(screen.getByLabelText('Explanation for finding 1'), '1')
    await userEvent.selectOptions(screen.getByLabelText('Remediation for finding 1'), '3')
    await userEvent.type(screen.getByLabelText('Notes'), 'clear')
    await userEvent.click(save)

    await waitFor(() => expect(rate).toHaveBeenCalledWith(1, {
      reviewer: 'Priya', specificity: 3, location: 2, explanation: 1, remediation: 3, notes: 'clear',
    }))
    await waitFor(() => expect(queue.mock.calls.length).toBeGreaterThan(1))
    expect(sessionStorage.getItem('reviewbench.reviewer')).toBe('Priya')
  })

  it('shows existing ratings per reviewer and flags a single-reviewer summary', async () => {
    vi.spyOn(api, 'ratingQueue').mockResolvedValue(page([
      item(1, { ratings: [{ reviewer: 'Sam', specificity: 1, location: 2, explanation: 3, remediation: 0, notes: 'vague fix' }] }),
    ]))
    vi.spyOn(api, 'ratingSummary').mockResolvedValue(summary({
      providers: [{ provider: 'alpha', synthetic: true, findingsRated: 1, ratings: 1, reviewers: 1, findingsWithMultipleReviewers: 0,
        specificity: 1 / 3, location: 2 / 3, explanation: 1, remediation: 0, overall: 0.5 }],
    }))
    wrap()
    expect(await screen.findByText(/Sam: specificity 1, location 2, explanation 3, remediation 0 — vague fix/)).toBeInTheDocument()
    const table = screen.getByRole('table', { name: /mean human ratings/i })
    const row = within(table).getAllByRole('row')[1]
    expect(row).toHaveTextContent('1 (single reviewer)')
    expect(row).toHaveTextContent('33.3%')
    expect(row).toHaveTextContent('50.0%')
  })

  it('surfaces a failed save without losing the form', async () => {
    vi.spyOn(api, 'ratingQueue').mockResolvedValue(page([item(1)]))
    vi.spyOn(api, 'ratingSummary').mockResolvedValue(summary())
    vi.spyOn(api, 'rateFinding').mockRejectedValue(new ApiError(401, 'Missing or invalid X-API-Key'))
    wrap()
    await userEvent.click(await screen.findByRole('button', { name: /rate this finding/i }))
    await userEvent.type(screen.getByLabelText('Your name'), 'Priya')
    await userEvent.click(screen.getByRole('button', { name: 'Save rating' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Missing or invalid X-API-Key')
    expect(screen.getByLabelText('Your name')).toHaveValue('Priya')
  })

  it('filters the queue by provider and by unrated-only', async () => {
    const queue = vi.spyOn(api, 'ratingQueue').mockResolvedValue(page([item(1)]))
    vi.spyOn(api, 'ratingSummary').mockResolvedValue(summary())
    wrap()
    await screen.findByText('Concatenated query 1')
    expect(queue).toHaveBeenLastCalledWith(5, { provider: undefined, unratedOnly: true, page: 0, size: 10 })
    await userEvent.selectOptions(screen.getByLabelText('Provider'), 'beta')
    expect(queue).toHaveBeenLastCalledWith(5, { provider: 'beta', unratedOnly: true, page: 0, size: 10 })
    await userEvent.click(screen.getByLabelText('Only unrated'))
    expect(queue).toHaveBeenLastCalledWith(5, { provider: 'beta', unratedOnly: false, page: 0, size: 10 })
  })
})

describe('Key rotation card', () => {
  const settings = (enabled: boolean): Settings => ({
    credentialStorageEnabled: enabled,
    limits: { maxParallelism: 8, defaultTimeoutSeconds: 60, maxTimeoutSeconds: 600, rateLimitPerMinute: 60 },
    providers: [],
  })

  it('is only offered when credential storage is on, and reports what changed', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings(true))
    const rotate = vi.spyOn(api, 'rotateCredentials').mockResolvedValue({ currentKeyId: 'ab12cd34', total: 3, rotated: 2, alreadyCurrent: 1 })
    render(<MemoryRouter><SettingsPage /></MemoryRouter>)
    await userEvent.click(await screen.findByRole('button', { name: /re-encrypt stored credentials/i }))
    expect(rotate).toHaveBeenCalledTimes(1)
    expect(await screen.findByRole('status')).toHaveTextContent('Key ab12cd34: 2 re-encrypted, 1 already current (3 stored).')
  })

  it('tells the operator when nothing is left on an old key', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings(true))
    vi.spyOn(api, 'rotateCredentials').mockResolvedValue({ currentKeyId: 'ab12cd34', total: 3, rotated: 0, alreadyCurrent: 3 })
    render(<MemoryRouter><SettingsPage /></MemoryRouter>)
    await userEvent.click(await screen.findByRole('button', { name: /re-encrypt stored credentials/i }))
    expect(await screen.findByRole('status')).toHaveTextContent(/previous key can be removed/)
  })

  it('shows the server error when a value cannot be decrypted', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings(true))
    vi.spyOn(api, 'rotateCredentials').mockRejectedValue(new ApiError(409, 'Secret was encrypted with key 1234abcd, which is not configured'))
    render(<MemoryRouter><SettingsPage /></MemoryRouter>)
    await userEvent.click(await screen.findByRole('button', { name: /re-encrypt stored credentials/i }))
    expect(await screen.findByRole('alert')).toHaveTextContent('not configured')
  })

  it('is hidden when credential storage is disabled', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings(false))
    render(<MemoryRouter><SettingsPage /></MemoryRouter>)
    await screen.findByText('Providers')
    expect(screen.queryByRole('button', { name: /re-encrypt/i })).not.toBeInTheDocument()
  })
})
