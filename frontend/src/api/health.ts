import { getJson, toApiError } from './http'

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

/** Check the backend's health endpoint. Never throws. */
export async function checkHealth(): Promise<ServiceState> {
  try {
    const data = await getJson<HealthResponse>('/api/health')
    return data.status === 'UP' ? { state: 'up', data } : { state: 'down', error: data.status }
  } catch (e) {
    return { state: 'down', error: toApiError(e).message }
  }
}
