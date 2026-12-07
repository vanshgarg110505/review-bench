export interface Settings {
  apiUrl: string;
  timeoutMs?: number;
}

export function getApiUrl(settings: Settings): string {
  return settings.apiUrl;
}
