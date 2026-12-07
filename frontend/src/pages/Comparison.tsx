import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Link, useSearchParams } from 'react-router-dom'
import { api } from '../api/client'
import { ms, pct, usd } from '../api/format'
import { Badge, Card, EmptyState, ErrorState, Loading, SyntheticBanner } from '../components/ui'
import { useAsync } from '../components/useAsync'

export function Comparison() {
  const [params, setParams] = useSearchParams()
  const runs = useAsync(() => api.runs(0, 50), [])
  const completed = runs.data?.items.filter((r) => r.status === 'COMPLETED') ?? []
  const selected = Number(params.get('run')) || completed[0]?.id

  const cmp = useAsync(() => (selected ? api.comparison(selected) : Promise.resolve(null)), [selected])

  if (runs.loading) return <Loading what="runs" />
  if (runs.error) return <ErrorState error={runs.error} onRetry={runs.reload} />
  if (completed.length === 0) {
    return (
      <>
        <h1 className="text-xl font-semibold">Provider comparison</h1>
        <EmptyState title="No completed runs">Run a benchmark in the Execution center to compare providers.</EmptyState>
      </>
    )
  }

  const rows = cmp.data?.leaderboard ?? []
  const chart = rows.map((m) => ({
    provider: m.provider,
    Precision: m.precision == null ? null : +(m.precision * 100).toFixed(1),
    Recall: m.recall == null ? null : +(m.recall * 100).toFixed(1),
    F1: m.f1 == null ? null : +(m.f1 * 100).toFixed(1),
  }))

  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h1 className="text-xl font-semibold">Provider comparison</h1>
        <label className="text-sm">
          <span className="mr-2">Run</span>
          <select
            value={selected}
            onChange={(e) => setParams({ run: e.target.value })}
            className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
          >
            {completed.map((r) => (
              <option key={r.id} value={r.id}>
                #{r.id} — {new Date(r.createdAt).toLocaleString()}
                {r.synthetic ? ' (synthetic)' : ''}
              </option>
            ))}
          </select>
        </label>
      </div>

      {cmp.loading && <Loading what="comparison" />}
      {cmp.error && <ErrorState error={cmp.error} onRetry={cmp.reload} />}
      {cmp.data && (
        <>
          {cmp.data.containsSyntheticProviders && <SyntheticBanner note={cmp.data.note} />}
          <Card
            title="Leaderboard (ranked by F1)"
            action={
              <span className="flex gap-3 text-xs">
                <Link className="text-indigo-600 underline dark:text-indigo-400" to={`/reports/${cmp.data.runId}`}>Detailed report</Link>
                <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${cmp.data.runId}?download=true`}>JSON report</a>
                <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${cmp.data.runId}/findings.csv`}>Findings CSV</a>
                <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${cmp.data.runId}/metrics.csv`}>Metrics CSV</a>
              </span>
            }
          >
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <caption className="sr-only">Provider leaderboard</caption>
                <thead>
                  <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                    <th scope="col" className="py-2 pr-3">#</th>
                    <th scope="col" className="pr-3">Provider</th>
                    <th scope="col" className="pr-3">Precision</th>
                    <th scope="col" className="pr-3">Recall</th>
                    <th scope="col" className="pr-3">F1</th>
                    <th scope="col" className="pr-3">FP rate</th>
                    <th scope="col" className="pr-3">Sev-weighted recall</th>
                    <th scope="col" className="pr-3">Critical found</th>
                    <th scope="col" className="pr-3">Latency</th>
                    <th scope="col" className="pr-3">Failures</th>
                    <th scope="col" className="pr-3" title="Automated heuristic over specificity, location, explanation and remediation. Not a human judgement.">Actionability (heuristic)</th>
                    <th scope="col">Cost / review</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((m, i) => (
                    <tr key={m.provider} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                      <td className="py-2 pr-3">{i + 1}</td>
                      <td className="pr-3 font-mono">
                        {m.provider} {m.synthetic && <Badge>synthetic</Badge>}
                      </td>
                      <td className="pr-3">{pct(m.precision)}</td>
                      <td className="pr-3">{pct(m.recall)}</td>
                      <td className="pr-3 font-semibold">{pct(m.f1)}</td>
                      <td className="pr-3">{pct(m.falsePositiveRate)}</td>
                      <td className="pr-3">{pct(m.severityWeightedRecall)}</td>
                      <td className="pr-3">{pct(m.criticalDetectionRate)}</td>
                      <td className="pr-3">{ms(m.averageLatencyMs)}</td>
                      <td className="pr-3">{pct(m.failureRate)}</td>
                      <td className="pr-3">{pct(m.actionabilityHeuristic)}</td>
                      <td>{usd(m.costPerReview)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className="mt-2 text-xs text-slate-500">
              “—” means undefined (zero denominator or not applicable), not zero. Cost is only reported for non-synthetic providers that
              report token cost.
            </p>
          </Card>
          <Card title="Precision, recall and F1">
            <div className="h-72" role="img" aria-label="Bar chart of precision, recall and F1 per provider">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={chart}>
                  <CartesianGrid strokeDasharray="3 3" opacity={0.3} />
                  <XAxis dataKey="provider" tick={{ fontSize: 12 }} />
                  <YAxis domain={[0, 100]} unit="%" />
                  <Tooltip />
                  <Legend />
                  <Bar dataKey="Precision" fill="#6366f1" isAnimationActive={false} />
                  <Bar dataKey="Recall" fill="#10b981" isAnimationActive={false} />
                  <Bar dataKey="F1" fill="#f59e0b" isAnimationActive={false} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          </Card>
        </>
      )}
    </>
  )
}
