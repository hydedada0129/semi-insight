/** Error body returned by the backend (docs/api-contract.md, "共通規則"). */
export interface ApiErrorBody {
  status: number
  error: string
  message: string
  path: string
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

type Params = Record<string, string | number | null | undefined>

/**
 * GET a JSON resource from the Spring Boot backend (same origin, via the Vite proxy).
 * Empty / null params are omitted. Non-2xx responses throw ApiError with the backend's code.
 */
export async function getJson<T>(path: string, params: Params = {}): Promise<T> {
  const query = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== null && v !== undefined && v !== '') query.set(k, String(v))
  }
  const url = query.size ? `${path}?${query}` : path

  let res: Response
  try {
    res = await fetch(url, { headers: { Accept: 'application/json' } })
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Cannot reach the backend')
  }
  if (!res.ok) {
    const body = (await res.json().catch(() => null)) as Partial<ApiErrorBody> | null
    throw new ApiError(res.status, body?.error ?? `HTTP_${res.status}`, body?.message ?? res.statusText)
  }
  return (await res.json()) as T
}

export function toApiError(e: unknown): ApiError {
  return e instanceof ApiError ? e : new ApiError(0, 'UNKNOWN', e instanceof Error ? e.message : String(e))
}
