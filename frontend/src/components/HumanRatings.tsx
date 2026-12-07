import { useState, type FormEvent } from 'react'
import { api, apiKey } from '../api/client'
import { label, pct } from '../api/format'
import type { HumanRating, QueueItem } from '../api/types'
import { Badge, Card, EmptyState, ErrorState, Loading } from './ui'
import { useAsync } from './useAsync'

const ITEMS: { key: 'specificity' | 'location' | 'explanation' | 'remediation'; text: string; hint: string }[] = [
  { key: 'specificity', text: 'Specificity', hint: 'Names the concrete problem in the code, not generalities' },
  { key: 'location', text: 'Location', hint: 'Points at the right lines' },
  { key: 'explanation', text: 'Explanation', hint: 'Says why it is a problem' },
  { key: 'remediation', text: 'Remediation', hint: 'Gives a correct, usable fix' },
]

const REVIEWER_KEY = 'reviewbench.reviewer'

function RateForm({ item, onSaved }: { item: QueueItem; onSaved: () => void }) {
  const [reviewer, setReviewer] = useState(sessionStorage.getItem(REVIEWER_KEY) ?? '')
  const mine = item.ratings.find((r) => r.reviewer === reviewer.trim())
  const [scores, setScores] = useState<Record<string, number>>({ specificity: 0, location: 0, explanation: 0, remediation: 0 })
  const [notes, setNotes] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<Error | null>(null)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      sessionStorage.setItem(REVIEWER_KEY, reviewer.trim())
      const body: HumanRating = {
        reviewer: reviewer.trim(),
        specificity: scores.specificity,
        location: scores.location,
        explanation: scores.explanation,
        remediation: scores.remediation,
        notes: notes.trim() || null,
      }
      await api.rateFinding(item.findingId, body)
      onSaved()
    } catch (err) {
      setError(err instanceof Error ? err : new Error(String(err)))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} className="mt-2 space-y-2 rounded border border-slate-200 p-3 text-sm dark:border-slate-800">
      <label className="block">
        <span className="mr-2">Your name</span>
        <input
          value={reviewer}
          onChange={(e) => setReviewer(e.target.value)}
          maxLength={64}
          className="w-48 rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
        />
      </label>
      <div className="grid gap-2 md:grid-cols-2">
        {ITEMS.map((it) => (
          <label key={it.key} className="block" title={it.hint}>
            <span className="mr-2">{it.text} (0–3)</span>
            <select
              aria-label={`${it.text} for finding ${item.findingId}`}
              value={scores[it.key]}
              onChange={(e) => setScores((s) => ({ ...s, [it.key]: Number(e.target.value) }))}
              className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
            >
              {[0, 1, 2, 3].map((n) => <option key={n} value={n}>{n}</option>)}
            </select>
            <span className="ml-2 text-xs text-slate-500">{it.hint}</span>
          </label>
        ))}
      </div>
      <label className="block">
        <span className="mr-2">Notes</span>
        <input value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={1000}
          className="w-full max-w-lg rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900" />
      </label>
      <button type="submit" disabled={busy || !reviewer.trim()} className="rounded bg-indigo-600 px-3 py-1 text-white disabled:opacity-40">
        {mine ? 'Update my rating' : 'Save rating'}
      </button>
      {error && <ErrorState error={error} />}
    </form>
  )
}

function Row({ item, onSaved }: { item: QueueItem; onSaved: () => void }) {
  const [open, setOpen] = useState(false)
  return (
    <li className="space-y-1 py-2 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono">{item.caseId}</span>
        <span className="font-mono text-xs">L{item.lineStart}{item.lineEnd !== item.lineStart ? `–${item.lineEnd}` : ''}</span>
        <Badge tone={item.severity}>{item.severity.toLowerCase()}</Badge>
        <span className="text-slate-500">{label(item.category)}</span>
        <Badge>{label(item.outcome)}</Badge>
        <span className="font-mono text-xs text-slate-500">{item.provider}</span>
        <span className="ml-auto text-xs text-slate-500">{item.ratings.length} rating{item.ratings.length === 1 ? '' : 's'}</span>
      </div>
      <p>{item.message}</p>
      {item.suggestion && <p className="text-slate-500">Suggested: {item.suggestion}</p>}
      {item.ratings.length > 0 && (
        <ul className="text-xs text-slate-500">
          {item.ratings.map((r) => (
            <li key={r.reviewer}>
              {r.reviewer}: specificity {r.specificity}, location {r.location}, explanation {r.explanation}, remediation {r.remediation}
              {r.notes ? ` — ${r.notes}` : ''}
            </li>
          ))}
        </ul>
      )}
      <button onClick={() => setOpen((o) => !o)} aria-expanded={open} className="text-xs text-indigo-600 underline dark:text-indigo-400">
        {open ? 'Close' : 'Rate this finding'}
      </button>
      {open && <RateForm item={item} onSaved={() => { setOpen(false); onSaved() }} />}
    </li>
  )
}

export function HumanRatings({ runId, providers }: { runId: number; providers: string[] }) {
  const [provider, setProvider] = useState('')
  const [unrated, setUnrated] = useState(true)
  const [page, setPage] = useState(0)
  const keyPresent = Boolean(apiKey.get())

  const summary = useAsync(() => api.ratingSummary(runId), [runId])
  const queue = useAsync(
    () => api.ratingQueue(runId, { provider: provider || undefined, unratedOnly: unrated, page, size: 10 }),
    [runId, provider, unrated, page],
  )
  const refresh = () => { queue.reload(); summary.reload() }

  return (
    <Card title="Human actionability ratings (qualitative)">
      <p role="note" className="mb-3 rounded border border-amber-300 bg-amber-50 p-2 text-xs text-amber-900 dark:border-amber-800 dark:bg-amber-950 dark:text-amber-200">
        {summary.data?.note ?? 'Qualitative human judgement, kept separate from every objective metric.'}
      </p>

      {summary.data && summary.data.providers.length > 0 && (
        <div className="mb-4 overflow-x-auto">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Mean human ratings per provider, scaled 0 to 100 percent</caption>
            <thead>
              <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                <th scope="col" className="py-2 pr-3">Provider</th><th scope="col" className="pr-3">Findings rated</th>
                <th scope="col" className="pr-3">Reviewers</th><th scope="col" className="pr-3">Specificity</th>
                <th scope="col" className="pr-3">Location</th><th scope="col" className="pr-3">Explanation</th>
                <th scope="col" className="pr-3">Remediation</th><th scope="col">Overall</th>
              </tr>
            </thead>
            <tbody>
              {summary.data.providers.map((p) => (
                <tr key={p.provider} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                  <td className="py-2 pr-3 font-mono">{p.provider}</td><td className="pr-3">{p.findingsRated}</td>
                  <td className="pr-3">{p.reviewers}{p.reviewers < 2 ? ' (single reviewer)' : ''}</td>
                  <td className="pr-3">{pct(p.specificity)}</td><td className="pr-3">{pct(p.location)}</td>
                  <td className="pr-3">{pct(p.explanation)}</td><td className="pr-3">{pct(p.remediation)}</td>
                  <td className="font-semibold">{pct(p.overall)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {summary.data && summary.data.providers.length === 0 && <p className="mb-3 text-sm text-slate-500">No ratings yet.</p>}

      {!keyPresent && (
        <p className="mb-2 text-sm text-slate-500">Saving a rating needs the API key; enter it in Settings or the Execution center.</p>
      )}
      <div className="mb-2 flex flex-wrap items-center gap-3 text-sm">
        <label>
          <span className="mr-2">Provider</span>
          <select value={provider} onChange={(e) => { setProvider(e.target.value); setPage(0) }}
            className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900">
            <option value="">All</option>
            {providers.map((p) => <option key={p} value={p}>{p}</option>)}
          </select>
        </label>
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={unrated} onChange={(e) => { setUnrated(e.target.checked); setPage(0) }} />
          Only unrated
        </label>
      </div>

      {queue.loading && <Loading what="findings to rate" />}
      {queue.error && <ErrorState error={queue.error} onRetry={queue.reload} />}
      {queue.data && queue.data.items.length === 0 && <EmptyState title={unrated ? 'Nothing left to rate' : 'No findings'} />}
      {queue.data && queue.data.items.length > 0 && (
        <>
          <ul className="divide-y divide-slate-100 dark:divide-slate-800">
            {queue.data.items.map((it) => <Row key={it.findingId} item={it} onSaved={refresh} />)}
          </ul>
          <div className="mt-3 flex items-center justify-between text-sm">
            <button disabled={page === 0} onClick={() => setPage((p) => p - 1)} className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40 dark:border-slate-700">Previous</button>
            <span>Page {queue.data.page + 1} of {Math.max(1, queue.data.totalPages)} · {queue.data.totalItems} findings</span>
            <button disabled={page + 1 >= queue.data.totalPages} onClick={() => setPage((p) => p + 1)} className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40 dark:border-slate-700">Next</button>
          </div>
        </>
      )}
    </Card>
  )
}
