import { useState, type FormEvent } from 'react'
import { api, ApiError, apiKey } from '../api/client'
import type { ProviderSetting, RotationResult } from '../api/types'
import { Badge, Card, ErrorState, Loading } from '../components/ui'
import { useAsync } from '../components/useAsync'

function ProviderRow({ p, storageEnabled, onChanged }: { p: ProviderSetting; storageEnabled: boolean; onChanged: () => void }) {
  const [credential, setCredential] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<Error | null>(null)
  const [saved, setSaved] = useState(false)

  async function apply(body: Parameters<typeof api.updateProvider>[1]) {
    setBusy(true)
    setError(null)
    setSaved(false)
    try {
      await api.updateProvider(p.key, body)
      setCredential('')
      setSaved(true)
      onChanged()
    } catch (e) {
      setError(e instanceof Error ? e : new Error(String(e)))
    } finally {
      setBusy(false)
    }
  }

  const submitCredential = (e: FormEvent) => {
    e.preventDefault()
    void apply({ credential })
  }

  return (
    <li className="space-y-2 py-3">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono text-sm">{p.key}</span>
        <Badge>{p.kind.toLowerCase().replace('_', ' ')}</Badge>
        {p.synthetic && <Badge>synthetic</Badge>}
        <label className="ml-auto flex items-center gap-2 text-sm">
          <input type="checkbox" checked={p.enabled} disabled={busy} onChange={(e) => void apply({ enabled: e.target.checked })} />
          Enabled
        </label>
      </div>
      {p.usesCredential && (
        <div className="space-y-2 text-sm">
          <p>
            Credential:{' '}
            {p.credentialFromEnvironment
              ? 'provided by environment variable (takes precedence)'
              : p.hasStoredCredential
                ? 'stored (encrypted, hidden)'
                : 'not set'}
            {p.configured != null && ` · adapter ${p.configured ? 'configured' : 'not configured'}`}
          </p>
          <form onSubmit={submitCredential} className="flex flex-wrap items-center gap-2">
            <label className="sr-only" htmlFor={`cred-${p.key}`}>
              New credential for {p.key}
            </label>
            <input
              id={`cred-${p.key}`}
              type="password"
              autoComplete="off"
              value={credential}
              disabled={!storageEnabled || busy}
              placeholder={storageEnabled ? 'Paste new credential' : 'Credential storage disabled'}
              onChange={(e) => setCredential(e.target.value)}
              className="w-72 rounded border border-slate-300 bg-white px-2 py-1 disabled:opacity-50 dark:border-slate-700 dark:bg-slate-900"
            />
            <button
              type="submit"
              disabled={!storageEnabled || busy || credential.length < 8}
              className="rounded bg-indigo-600 px-3 py-1 text-white disabled:opacity-40"
            >
              Save
            </button>
            {p.hasStoredCredential && (
              <button
                type="button"
                disabled={busy}
                onClick={() => void apply({ clearCredential: true })}
                className="rounded border border-slate-300 px-3 py-1 dark:border-slate-700"
              >
                Remove stored credential
              </button>
            )}
          </form>
        </div>
      )}
      {saved && (
        <p role="status" className="text-sm text-emerald-700 dark:text-emerald-400">
          Saved.
        </p>
      )}
      {error && <ErrorState error={error} />}
    </li>
  )
}

function RotateCard({ onDone }: { onDone: () => void }) {
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState<RotationResult | null>(null)
  const [error, setError] = useState<Error | null>(null)

  async function rotate() {
    setBusy(true)
    setError(null)
    setResult(null)
    try {
      setResult(await api.rotateCredentials())
      onDone()
    } catch (e) {
      setError(e instanceof Error ? e : new Error(String(e)))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card title="Key rotation">
      <p className="text-sm">
        To rotate the encryption key: set <code>REVIEWBENCH_SECRET_KEY</code> to the new key and <code>REVIEWBENCH_SECRET_KEY_PREVIOUS</code> to
        the old one, restart the server, then re-encrypt every stored credential below. Afterwards remove the previous key. If a stored value
        cannot be decrypted, nothing is changed.
      </p>
      <button onClick={() => void rotate()} disabled={busy} className="mt-2 rounded border border-slate-300 px-3 py-1 text-sm disabled:opacity-40 dark:border-slate-700">
        {busy ? 'Re-encrypting…' : 'Re-encrypt stored credentials'}
      </button>
      {result && (
        <p role="status" className="mt-2 text-sm text-emerald-700 dark:text-emerald-400">
          Key {result.currentKeyId}: {result.rotated} re-encrypted, {result.alreadyCurrent} already current ({result.total} stored).
          {result.rotated === 0 ? ' Nothing left on an old key; the previous key can be removed.' : ''}
        </p>
      )}
      {error && <ErrorState error={error} />}
    </Card>
  )
}

export function SettingsPage() {
  const [key, setKey] = useState(apiKey.get())
  const [authed, setAuthed] = useState(Boolean(apiKey.get()))
  const settings = useAsync(() => (authed ? api.settings() : Promise.resolve(null)), [authed])

  const unauthorized = settings.error instanceof ApiError && settings.error.status === 401

  return (
    <>
      <h1 className="text-xl font-semibold">Settings</h1>
      <Card title="API key">
        <form
          onSubmit={(e) => {
            e.preventDefault()
            apiKey.set(key.trim())
            setAuthed(Boolean(key.trim()))
            settings.reload()
          }}
          className="flex flex-wrap items-center gap-2 text-sm"
        >
          <label htmlFor="settings-key">API key</label>
          <input
            id="settings-key"
            type="password"
            autoComplete="off"
            value={key}
            onChange={(e) => setKey(e.target.value)}
            className="w-64 rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
          />
          <button type="submit" className="rounded bg-indigo-600 px-3 py-1 text-white">
            Unlock
          </button>
          <span className="text-xs text-slate-500">Kept in this tab only (session storage). Settings are never shown without it.</span>
        </form>
      </Card>

      {!authed && <p className="text-sm text-slate-500">Enter the API key to view and change settings.</p>}
      {authed && settings.loading && <Loading what="settings" />}
      {unauthorized && <ErrorState error={new Error('The API key was rejected by the server.')} />}
      {settings.error && !unauthorized && <ErrorState error={settings.error} onRetry={settings.reload} />}

      {settings.data && (
        <>
          {!settings.data.credentialStorageEnabled && (
            <div role="note" className="rounded-lg border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900 dark:border-amber-800 dark:bg-amber-950 dark:text-amber-200">
              Credential storage is disabled. Set <code>REVIEWBENCH_SECRET_KEY</code> (base64, 32 bytes) on the server to store credentials
              encrypted; until then, provide them through environment variables.
            </div>
          )}
          <Card title="Providers">
            <ul className="divide-y divide-slate-100 dark:divide-slate-800">
              {settings.data.providers.map((p) => (
                <ProviderRow key={p.key} p={p} storageEnabled={settings.data!.credentialStorageEnabled} onChanged={settings.reload} />
              ))}
            </ul>
            <p className="mt-2 text-xs text-slate-500">
              Credentials are write-only: once saved they cannot be read back through the UI or API. Every change is stored as a new
              configuration version.
            </p>
          </Card>
          {settings.data.credentialStorageEnabled && <RotateCard onDone={settings.reload} />}
          <Card title="Execution limits (server configuration, read-only)">
            <dl className="grid grid-cols-2 gap-3 text-sm md:grid-cols-4">
              <div><dt className="text-slate-500">Max parallelism</dt><dd>{settings.data.limits.maxParallelism}</dd></div>
              <div><dt className="text-slate-500">Default timeout</dt><dd>{settings.data.limits.defaultTimeoutSeconds}s</dd></div>
              <div><dt className="text-slate-500">Max timeout</dt><dd>{settings.data.limits.maxTimeoutSeconds}s</dd></div>
              <div><dt className="text-slate-500">Write rate limit</dt><dd>{settings.data.limits.rateLimitPerMinute}/min</dd></div>
            </dl>
            <p className="mt-2 text-xs text-slate-500">These are set through environment variables and application configuration, not editable here.</p>
          </Card>
        </>
      )}
    </>
  )
}
