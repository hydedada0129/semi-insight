export interface HealthResponse {
  status: string
  service: string
  version?: string
  time?: string
}

export type ServiceState =
  | { state: 'loading' }
  | { state: 'up'; data: HealthResponse }
  | { state: 'down'; error: string }

/** Fetch a health endpoint through the Vite dev proxy. Never throws. */
export async function checkHealth(url: string): Promise<ServiceState> {
  try {
    const res = await fetch(url, { headers: { Accept: 'application/json' } })
    if (!res.ok) return { state: 'down', error: `HTTP ${res.status}` }
    const data = (await res.json()) as HealthResponse
    return data.status === 'UP' ? { state: 'up', data } : { state: 'down', error: data.status }
  } catch (e) {
    return { state: 'down', error: e instanceof Error ? e.message : String(e) }
  }
}
