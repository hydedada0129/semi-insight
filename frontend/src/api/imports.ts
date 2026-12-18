import { ApiError, postForm, toApiError } from './http'

// Mirrors docs/api-contract.md: POST /api/imports and GET /api/imports/{id}.

export type ImportStatus = 'PROCESSING' | 'COMPLETED' | 'COMPLETED_WITH_REJECTIONS' | 'FAILED'

export interface ImportRejection {
  rowNumber: number
  reason: string
  message: string
  raw: Record<string, string>
}

export interface ImportJob {
  id: number
  fileName: string
  status: ImportStatus
  lotId: number | null
  lotCode: string | null
  totalRows: number
  acceptedRows: number
  rejectedRows: number
  errorCode: string | null
  errorMessage: string | null
  createdAt: string
  finishedAt: string | null
  rejectionSummary: { reason: string; count: number }[]
  rejections: ImportRejection[]
  events: { stage: string; message: string; at: string }[]
}

export type UploadOutcome =
  | { ok: true; job: ImportJob }
  | { ok: false; error: ApiError; job: ImportJob | null }

/** Upload one CSV. Never throws: failures come back with the backend's error and, if one was created, the job. */
export async function uploadCsv(file: File): Promise<UploadOutcome> {
  const form = new FormData()
  form.append('file', file)
  try {
    return { ok: true, job: await postForm<ImportJob>('/api/imports', form) }
  } catch (e) {
    const error = toApiError(e)
    return { ok: false, error, job: (error.body?.importJob as ImportJob | undefined) ?? null }
  }
}
