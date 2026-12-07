import { useMemo, useState } from 'react'
import { CartesianGrid, Legend, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { api } from '../api/client'
import { ms, pct, pctDelta } from '../api/format'
import type { HistoryPoint } from '../api/types'
import { Badge, Card, EmptyState, ErrorState, Loading, SyntheticBanner } from '../components/ui'
import { useAsync } from '../components/useAsync'

const COLORS = ['#6366f1', '#10b981', '#f59e0b', '#ef4444', '#06b6d4', '#a855f7']

function Warnings({ items }: { items: string[] }) {
  if (items.length === 0) return null
  return (
    <ul role="note" className="list-disc space-y-1 rounded-lg border border-amber-300 bg-amber-50 p-3 pl-7 text-sm text-amber-900 dark:border-amber-800 dark:bg-amber-950 dark:text-amber-200">
      {items.map((w) => (
        <li key={w}>{w}</li>
      ))}
    </ul>
  )
}

function Trend({ points }: { points: HistoryPoint[] }) {
  const providers = [...new Set(points.map((p) => p.provider))].sort()
  const runIds = [...new Set(points.map((p) => p.runId))].sort((a, b) => a - b)
  const data = runIds.map((id) => {
    const row: Record<string, number | string | null> = { run: `#${id}` }
    providers.forEach((prov) => {
      const pt = points.find((p) => p.runId === id && p.provider === prov)
      row[prov] = pt?.f1 == null ? null : +(pt.f1 * 100).toFixed(1)
    })
    return row
  })
  return (
    <div className="h-72" role="img" aria-label="Line chart of F1 score per provider across runs">
      <ResponsiveContainer width="100%" height="100%">
        <LineChart data={data}>
          <CartesianGrid strokeDasharray="3 3" opacity={0.3} />
          <XAxis dataKey="run" />
          <YAxis domain={[0, 100]} unit="%" />
          <Tooltip />
          <Legend />
          {providers.map((p, i) => (
            <Line key={p} type="monotone" dataKey={p} stroke={COLORS[i % COLORS.length]} isAnimationActive={false} connectNulls={false} />
          ))}
        </LineChart>
      </ResponsiveContainer>
    </div>
  )
}

function Delta({ v, lowerIsBetter = false }: { v: number | null; lowerIsBetter?: boolean }) {
  if (v == null) return <span>—</span>
  const good = lowerIsBetter ? v < 0 : v > 0
  const cls = v === 0 ? '' : good ? 'text-emerald-600 dark:text-emerald-400' : 'text-red-600 dark:text-red-400'
  return <span className={`tabular-nums ${cls}`}>{pctDelta(v)}</span>
}

function Compare({ runIds }: { runIds: number[] }) {
  const [base, setBase] = useState<number | ''>(runIds.length > 1 ? runIds[1] : '')
  const [other, setOther] = useState<number | ''>(runIds[0] ?? '')
  const ready = base !== '' && other !== '' && base !== other
  const diff = useAsync(() => (ready ? api.diff(base, other) : Promise.resolve(null)), [base, other, ready])

  const select = (label: string, value: number | '', set: (v: number) => void) => (
    <label className="text-sm">
      <span className="mr-2">{label}</span>
      <select
        value={value}
        onChange={(e) => set(Number(e.target.value))}
        className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
      >
        {runIds.map((id) => (
          <option key={id} value={id}>#{id}</option>
        ))}
      </select>
    </label>
  )

  return (
    <Card title="Compare two runs">
      <div className="flex flex-wrap gap-4">
        {select('Base run', base, setBase)}
        {select('Other run', other, setOther)}
      </div>
      {!ready && <p className="mt-3 text-sm text-slate-500">Choose two different runs.</p>}
      {ready && diff.loading && <Loading what="comparison" />}
      {ready && diff.error && <ErrorState error={diff.error} onRetry={diff.reload} />}
      {ready && diff.data && (
        <div className="mt-3 space-y-3">
          <Warnings items={diff.data.warnings} />
          {diff.data.comparable && (
            <p className="text-sm text-emerald-700 dark:text-emerald-400">Same dataset, configuration and app version: a like-for-like comparison.</p>
          )}
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <caption className="sr-only">Change in metrics from run {diff.data.baseRunId} to run {diff.data.otherRunId}</caption>
              <thead>
                <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                  <th scope="col" className="py-2 pr-3">Provider</th>
                  <th scope="col" className="pr-3">F1</th>
                  <th scope="col" className="pr-3">Precision</th>
                  <th scope="col" className="pr-3">Recall</th>
                  <th scope="col" className="pr-3">FP rate</th>
                  <th scope="col">Failure rate</th>
                </tr>
              </thead>
              <tbody>
                {diff.data.providers.map((p) => (
                  <tr key={p.provider} className="border-b border-slate-100 dark:border-slate-800/60">
                    <td className="py-2 pr-3 font-mono">
                      {p.provider} {p.synthetic && <Badge>synthetic</Badge>}
                      {!(p.inBase && p.inOther) && <span className="ml-2 text-xs text-slate-500">only in {p.inBase ? 'base' : 'other'} run</span>}
                    </td>
                    <td className="pr-3">{pct(p.f1)} <Delta v={p.f1Delta} /></td>
                    <td className="pr-3">{pct(p.precision)} <Delta v={p.precisionDelta} /></td>
                    <td className="pr-3">{pct(p.recall)} <Delta v={p.recallDelta} /></td>
                    <td className="pr-3">{pct(p.falsePositiveRate)} <Delta v={p.falsePositiveRateDelta} lowerIsBetter /></td>
                    <td>{pct(p.failureRate)} <Delta v={p.failureRateDelta} lowerIsBetter /></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="text-xs text-slate-500">
            Values show the second run; deltas are in percentage points (other − base). “—” means undefined on either side, never zero.
            With few cases, small deltas are within noise.
          </p>
        </div>
      )}
    </Card>
  )
}

export function HistoryPage() {
  const { data, error, loading, reload } = useAsync(() => api.history(), [])

  const tableRows = useMemo(() => [...(data?.points ?? [])].reverse().slice(0, 100), [data])

  if (loading) return <Loading what="history" />
  if (error) return <ErrorState error={error} onRetry={reload} />
  if (!data || data.points.length === 0) {
    return (
      <>
        <h1 className="text-xl font-semibold">History</h1>
        <EmptyState title="No completed runs yet">Run a benchmark in the Execution center; each completed run appears here.</EmptyState>
      </>
    )
  }

  const runIds = [...new Set(data.points.map((p) => p.runId))].sort((a, b) => b - a)
  return (
    <>
      <h1 className="text-xl font-semibold">History</h1>
      {data.points.some((p) => p.synthetic) && <SyntheticBanner />}
      <Warnings items={data.warnings} />
      <Card title="F1 across runs">
        {runIds.length < 2 ? <p className="text-sm text-slate-500">Only one completed run so far; a trend needs at least two.</p> : null}
        <Trend points={data.points} />
      </Card>
      {runIds.length >= 2 && <Compare runIds={runIds} />}
      <Card title="All results">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Overall metrics per provider per run</caption>
            <thead>
              <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                <th scope="col" className="py-2 pr-3">Run</th>
                <th scope="col" className="pr-3">When</th>
                <th scope="col" className="pr-3">Provider</th>
                <th scope="col" className="pr-3">Precision</th>
                <th scope="col" className="pr-3">Recall</th>
                <th scope="col" className="pr-3">F1</th>
                <th scope="col" className="pr-3">Latency</th>
                <th scope="col">Failed</th>
              </tr>
            </thead>
            <tbody>
              {tableRows.map((p) => (
                <tr key={`${p.runId}-${p.provider}`} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                  <td className="py-2 pr-3">#{p.runId}</td>
                  <td className="pr-3">{new Date(p.runAt).toLocaleString()}</td>
                  <td className="pr-3 font-mono">{p.provider} {p.synthetic && <Badge>synthetic</Badge>}</td>
                  <td className="pr-3">{pct(p.precision)}</td>
                  <td className="pr-3">{pct(p.recall)}</td>
                  <td className="pr-3">{pct(p.f1)}</td>
                  <td className="pr-3">{ms(p.averageLatencyMs)}</td>
                  <td>{p.failedExecutions}/{p.totalExecutions}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>
    </>
  )
}
