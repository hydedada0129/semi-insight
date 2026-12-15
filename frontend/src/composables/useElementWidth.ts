import { onBeforeUnmount, onMounted, ref, type Ref } from 'vue'

/** Reactive content width of an element, for sizing SVG charts in pixels. */
export function useElementWidth(el: Ref<HTMLElement | null>, fallback = 600) {
  const width = ref(fallback)
  let observer: ResizeObserver | null = null

  onMounted(() => {
    if (!el.value) return
    width.value = el.value.clientWidth || fallback
    observer = new ResizeObserver(([entry]) => {
      if (entry) width.value = Math.floor(entry.contentRect.width)
    })
    observer.observe(el.value)
  })
  onBeforeUnmount(() => observer?.disconnect())

  return width
}
