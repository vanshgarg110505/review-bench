import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { api, apiKey } from '../api/client'
import { Badge, Card, EmptyState, ErrorState, Loading } from '../components/ui'
import { useAsync } from '../components/useAsync'
import type { Run } from '../api/types'

export function Execution() {
  const providers = useAsync(() => api.providers(), [])
  const runs = useAsync(() => api.runs(0, 10), [])
  const [selected, setSelected] = useState<string[]>([])
  const [repeats, setRepeats] = useState(1)
  const [timeout, setTimeoutSeconds] = useState(60)
  const [key, setKey] = useState(apiKey.get())
  const [submitError, setSubmitError] = useState<Error | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [active, setActive] = useState<Run | null>(null)

  useEffect(() => {
    if (!active || active.status === 'COMPLETED' || active.status === 'FAILED') return
    const t = setInterval(() => {
      api.run(active.id).then((r) => {
        setActive(r)
        if (r.status === 'COMPLETED' || r.status === 'FAILED') runs.reload()
      }).catch(() => undefined)
    }, 1000)
    return () => clearInterval(t)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active?.id, active?.status])

  const toggle = (k: string) => setSelected((s) => (s.includes(k) ? s.filter((x) => x !== k) : [...s, k]))

  async function submit(e: FormEvent) {
    e.preventDefault()
    setSubmitError(null)
    setSubmitting(true)
    try {
      apiKey.set(key.trim())
      const created = await api.startRun({ providers: selected, repeats, timeoutSeconds: timeout })
      setActive(await api.run(created.id))
    } catch (err) {
      setSubmitError(err instanceof Error ? err : new Error(String(err)))
    } finally {
      setSubmitting(false)
    }
  }

  if (providers.loading) return <Loading what="providers" />
  if (providers.error) return <ErrorState error={providers.error} onRetry={providers.reload} />

  const progress = active && active.totalExecutions > 0 ? Math.round((active.completedExecutions / active.totalExecutions) * 100) : 0

  return (
    <>
      <h1 className="text-xl font-semibold">Execution center</h1>
      <Card title="Configure benchmark">
        <form onSubmit={submit} className="space-y-4">
          <fieldset>
            <legend className="mb-1 text-sm font-medium">Providers</legend>
            <div className="flex flex-wrap gap-3">
              {providers.data?.map((p) => (
                <label key={p.key} className="flex items-center gap-2 rounded border border-slate-200 px-3 py-2 text-sm dark:border-slate-800">
                  <input type="checkbox" checked={selected.includes(p.key)} onChange={() => toggle(p.key)} />
                  <span className="font-mono">{p.key}</span>
                  {p.synthetic && <Badge>synthetic</Badge>}
                </label>
              ))}
            </div>
            {providers.data?.length === 0 && <EmptyState title="No providers configured" />}
          </fieldset>
          <div className="flex flex-wrap gap-4 text-sm">
            <label>
              <span className="mr-2">Repeats</span>
              <input type="number" min={1} max={20} value={repeats} onChange={(e) => setRepeats(Number(e.target.value))}
                className="w-20 rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900" />
            </label>
            <label>
              <span className="mr-2">Timeout (s)</span>
              <input type="number" min={1} max={600} value={timeout} onChange={(e) => setTimeoutSeconds(Number(e.target.value))}
                className="w-24 rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900" />
            </label>
            <label>
              <span className="mr-2">API key</span>
              <input type="password" autoComplete="off" value={key} onChange={(e) => setKey(e.target.value)}
                className="w-56 rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900" />
            </label>
          </div>
          <p className="text-xs text-slate-500">The API key is kept in this browser tab only (session storage) and sent as X-API-Key.</p>
          <button
            type="submit"
            disabled={selected.length === 0 || submitting}
            className="rounded bg-indigo-600 px-4 py-2 text-sm font-medium text-white disabled:opacity-40"
          >
            {submitting ? 'Starting…' : 'Start benchmark'}
          </button>
          {submitError && <ErrorState error={submitError} />}
        </form>
      </Card>

      {active && (
        <Card title={`Run #${active.id}`}>
          <p className="text-sm">
            Status: <Badge>{active.status.toLowerCase()}</Badge> · {active.completedExecutions}/{active.totalExecutions} executions
          </p>
          <div role="progressbar" aria-valuenow={progress} aria-valuemin={0} aria-valuemax={100} aria-label="Run progress"
            className="mt-2 h-2 overflow-hidden rounded bg-slate-200 dark:bg-slate-800">
            <div className="h-full bg-indigo-600 transition-all" style={{ width: `${progress}%` }} />
          </div>
          {active.errorMessage && <ErrorState error={new Error(active.errorMessage)} />}
          {active.status === 'COMPLETED' && (
            <p className="mt-3 text-sm">
              <Link className="text-indigo-600 underline dark:text-indigo-400" to={`/compare?run=${active.id}`}>View comparison</Link>
            </p>
          )}
        </Card>
      )}

      <Card title="Recent runs">
        {runs.loading && <Loading what="runs" />}
        {runs.error && <ErrorState error={runs.error} onRetry={runs.reload} />}
        {runs.data && runs.data.items.length === 0 && <EmptyState title="No runs yet" />}
        {runs.data && runs.data.items.length > 0 && (
          <ul className="divide-y divide-slate-100 text-sm dark:divide-slate-800">
            {runs.data.items.map((r) => (
              <li key={r.id} className="flex flex-wrap items-center gap-3 py-2">
                <span className="font-mono">#{r.id}</span>
                <Badge>{r.status.toLowerCase()}</Badge>
                {r.synthetic && <Badge>synthetic</Badge>}
                <span className="text-slate-500">{new Date(r.createdAt).toLocaleString()}</span>
                {r.status === 'COMPLETED' && (
                  <Link className="ml-auto text-indigo-600 underline dark:text-indigo-400" to={`/compare?run=${r.id}`}>Compare</Link>
                )}
                {r.errorMessage && <span className="text-red-600">{r.errorMessage}</span>}
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  )
}
