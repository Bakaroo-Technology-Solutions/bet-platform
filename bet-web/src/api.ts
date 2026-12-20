export type Json = Record<string, unknown>;

export class ApiError extends Error {
  constructor(message: string, readonly status?: number) {
    super(message);
    this.name = 'ApiError';
  }
}

/** Player API client. Credentials stay in memory; the browser never persists bearer tokens. */
export class PlayerApi {
  private accessToken: string | null = null;
  private refreshToken: string | null = null;
  private refreshInFlight: Promise<void> | null = null;
  private readonly root = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');

  get authenticated() { return this.accessToken !== null; }
  setTokens(access: string, refresh: string) {
    this.accessToken = access;
    this.refreshToken = refresh;
  }
  clear() {
    this.accessToken = null;
    this.refreshToken = null;
  }
  get<T = unknown>(path: string) { return this.request<T>('GET', path); }
  post<T = unknown>(path: string, body?: Json) { return this.request<T>('POST', path, body); }
  put<T = unknown>(path: string, body?: Json) { return this.request<T>('PUT', path, body); }
  delete<T = unknown>(path: string) { return this.request<T>('DELETE', path); }

  private async request<T>(method: string, path: string, body?: Json, retry = true): Promise<T> {
    let response: Response;
    try {
      response = await fetch(`${this.root}${path}`, {
        method,
        credentials: 'same-origin',
        headers: {
          Accept: 'application/json',
          'Accept-Language': localStorage.getItem('sunset-player-language') ?? 'en',
          ...(body ? { 'Content-Type': 'application/json' } : {}),
          ...(this.accessToken ? { Authorization: `Bearer ${this.accessToken}` } : {}),
        },
        body: body ? JSON.stringify(body) : undefined,
        cache: 'no-store',
        redirect: 'error',
      });
    } catch {
      throw new ApiError('Sunset Bet could not be reached. Check your connection and retry.');
    }
    if (response.status === 401 && retry && this.refreshToken && path !== '/api/v1/auth/refresh') {
      await this.refresh();
      return this.request<T>(method, path, body, false);
    }
    if (!response.ok) {
      let message = `Request failed (${response.status}).`;
      try {
        const data = await response.json() as Json;
        if (typeof data.detail === 'string') message = data.detail;
        else if (typeof data.message === 'string') message = data.message;
        else if (typeof data.title === 'string') message = data.title;
      } catch { /* Use a stable generic message for non-JSON error pages. */ }
      throw new ApiError(message, response.status);
    }
    if (response.status === 204) return undefined as T;
    return await response.json() as T;
  }

  private async refresh() {
    if (!this.refreshInFlight) {
      const token = this.refreshToken;
      if (!token) throw new ApiError('Your session has expired. Sign in again.', 401);
      this.refreshInFlight = (async () => {
        try {
          const result = await this.request<{ accessToken: string; refreshToken: string }>(
            'POST', '/api/v1/auth/refresh', { refreshToken: token, deviceName: 'Sunset Bet Web' }, false,
          );
          this.setTokens(result.accessToken, result.refreshToken);
        } catch (error) {
          this.clear();
          throw error;
        } finally {
          this.refreshInFlight = null;
        }
      })();
    }
    await this.refreshInFlight;
  }
}

export const api = new PlayerApi();

export function asList(value: unknown): Json[] {
  if (Array.isArray(value)) return value.filter((item): item is Json => !!item && typeof item === 'object');
  if (value && typeof value === 'object' && Array.isArray((value as Json).content)) {
    return asList((value as Json).content);
  }
  return [];
}

export function money(value: unknown, currency = 'ETB') {
  if (value === null || value === undefined || value === '') return '—';
  const raw = String(value);
  if (!/^-?\d+(\.\d+)?$/.test(raw)) return `— ${currency}`;
  const [integer, fraction = ''] = raw.split('.');
  const grouped = integer.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return `${grouped}.${fraction.padEnd(2, '0')} ${currency}`;
}

export function localDate(value: unknown) {
  if (typeof value !== 'string') return 'Time unavailable';
  const date = new Date(value);
  const locale = localStorage.getItem('sunset-player-language') === 'am' ? 'am-ET' : 'en-ET';
  const timeZone = localStorage.getItem('sunset-player-timezone') || Intl.DateTimeFormat().resolvedOptions().timeZone;
  const calendar = localStorage.getItem('sunset-player-calendar') === 'ETHIOPIAN' ? 'ethiopic' : 'gregory';
  return Number.isNaN(date.valueOf()) ? 'Time unavailable' : new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short', timeZone, calendar }).format(date);
}

export function newIdempotencyKey(prefix: string) {
  return `${prefix}-${crypto.randomUUID()}`;
}
