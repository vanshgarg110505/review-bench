export interface Settings {
  apiUrl: string;
  timeoutMs?: number;
}

export function getApiUrl(settings: Settings): string {
  return settings.apiUrl;
}

export function getTimeoutMs(settings: Settings): number {
  const value = settings.timeoutMs;
  if (value === undefined || !Number.isFinite(value) || value <= 0) {
    return 30_000;
  }
  return value;
}
