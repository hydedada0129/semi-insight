import { computed, ref, shallowRef } from 'vue'
import { ApiError, toApiError } from '../api/http'

export type RemoteState = 'loading' | 'error' | 'empty' | 'ready'

/**
 * Wraps one async API call with the four states a chart can be in.
 * - 'loading' only before the first result; a refetch keeps showing the previous
 *   data (with `refreshing` true) so the chart doesn't flash.
 * - 'error' (the request failed, e.g. 400 INVALID_DATE_RANGE) and 'empty' (it
 *   succeeded with no data) are deliberately different states.
 * Out-of-order responses are ignored: only the latest request may update state.
 */
export function useRemote<T>(loader: () => Promise<T>, isEmpty: (data: T) => boolean) {
  const data = shallowRef<T | null>(null)
  const error = ref<ApiError | null>(null)
  const refreshing = ref(false)
  let latest = 0

  async function run() {
    const id = ++latest
    refreshing.value = true
    try {
      const result = await loader()
      if (id !== latest) return
      data.value = result
      error.value = null
    } catch (e) {
      if (id !== latest) return
      error.value = toApiError(e)
      data.value = null
    } finally {
      if (id === latest) refreshing.value = false
    }
  }

  const state = computed<RemoteState>(() => {
    if (error.value) return 'error'
    if (data.value === null) return 'loading'
    return isEmpty(data.value) ? 'empty' : 'ready'
  })

  return { data, error, refreshing, state, run }
}
