import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import type { ProviderSetting, Settings } from '../api/types'
import { SettingsPage } from '../pages/Settings'

const provider = (over: Partial<ProviderSetting> = {}): ProviderSetting => ({
  key: 'acme-review', displayName: 'Acme', kind: 'EXTERNAL', synthetic: false, enabled: true, usesCredential: true,
  hasStoredCredential: false, credentialFromEnvironment: false, configured: false, configVersion: 0, updatedAt: null, ...over,
})

const settings = (over: Partial<Settings> = {}): Settings => ({
  credentialStorageEnabled: true,
  limits: { maxParallelism: 8, defaultTimeoutSeconds: 60, maxTimeoutSeconds: 600, rateLimitPerMinute: 60 },
  providers: [provider(), provider({ key: 'mock-a', kind: 'MOCK', synthetic: true, usesCredential: false, configured: null })],
  ...over,
})

const wrap = () => render(<MemoryRouter><SettingsPage /></MemoryRouter>)

beforeEach(() => sessionStorage.clear())
afterEach(() => vi.restoreAllMocks())

describe('Settings page', () => {
  it('shows nothing sensitive and does not call the API until a key is entered', async () => {
    const spy = vi.spyOn(api, 'settings').mockResolvedValue(settings())
    wrap()
    expect(screen.getByText(/enter the api key/i)).toBeInTheDocument()
    expect(spy).not.toHaveBeenCalled()

    await userEvent.type(screen.getByLabelText('API key'), 'k')
    await userEvent.click(screen.getByRole('button', { name: /unlock/i }))
    expect(await screen.findByText('acme-review')).toBeInTheDocument()
    expect(sessionStorage.getItem('reviewbench.apiKey')).toBe('k')
  })

  it('reports a rejected key', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'bad')
    vi.spyOn(api, 'settings').mockRejectedValue(new ApiError(401, 'Missing or invalid X-API-Key'))
    wrap()
    expect(await screen.findByRole('alert')).toHaveTextContent(/rejected/i)
  })

  it('saves a credential, clears the input and never displays it back', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings())
    const update = vi.spyOn(api, 'updateProvider').mockResolvedValue(provider({ hasStoredCredential: true }))
    wrap()

    const input = await screen.findByLabelText(/new credential for acme-review/i)
    const save = screen.getByRole('button', { name: 'Save' })
    expect(save).toBeDisabled()
    await userEvent.type(input, 'sk-very-secret-123')
    expect(save).toBeEnabled()
    await userEvent.click(save)

    await waitFor(() => expect(update).toHaveBeenCalledWith('acme-review', { credential: 'sk-very-secret-123' }))
    await waitFor(() => expect(input).toHaveValue(''))
    expect(document.body).not.toHaveTextContent('sk-very-secret-123')
  })

  it('toggles enabled and can remove a stored credential', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(
      settings({ providers: [provider({ hasStoredCredential: true })] }),
    )
    const update = vi.spyOn(api, 'updateProvider').mockResolvedValue(provider())
    wrap()

    await userEvent.click(await screen.findByRole('checkbox', { name: /enabled/i }))
    expect(update).toHaveBeenCalledWith('acme-review', { enabled: false })
    await userEvent.click(screen.getByRole('button', { name: /remove stored credential/i }))
    expect(update).toHaveBeenCalledWith('acme-review', { clearCredential: true })
  })

  it('disables credential entry and explains why when server storage is off', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings({ credentialStorageEnabled: false }))
    wrap()
    expect(await screen.findByRole('note')).toHaveTextContent('REVIEWBENCH_SECRET_KEY')
    expect(screen.getByLabelText(/new credential/i)).toBeDisabled()
  })

  it('shows server errors from a failed save', async () => {
    sessionStorage.setItem('reviewbench.apiKey', 'k')
    vi.spyOn(api, 'settings').mockResolvedValue(settings())
    vi.spyOn(api, 'updateProvider').mockRejectedValue(new ApiError(409, 'Credential storage is disabled'))
    wrap()
    await userEvent.type(await screen.findByLabelText(/new credential for acme-review/i), 'abcdefghij')
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Credential storage is disabled')
  })
})
