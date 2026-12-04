import { create } from 'zustand'

export type ToastKind = 'success' | 'error' | 'info'

export interface ToastItem {
  id: string
  kind: ToastKind
  title: string
  actionLabel?: string
  actionTo?: string
}

interface ToastState {
  items: ToastItem[]
  push: (item: Omit<ToastItem, 'id'>, durationMs?: number) => void
  dismiss: (id: string) => void
}

export const useToastStore = create<ToastState>((set) => ({
  items: [],
  push: (item, durationMs = 3600) => {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`
    set((state) => ({ items: [...state.items.slice(-3), { ...item, id }] }))
    if (durationMs > 0) {
      window.setTimeout(() => {
        set((state) => ({ items: state.items.filter((t) => t.id !== id) }))
      }, durationMs)
    }
  },
  dismiss: (id) => set((state) => ({ items: state.items.filter((t) => t.id !== id) })),
}))

export const toast = {
  success: (title: string, opts?: { actionLabel?: string; actionTo?: string }) =>
    useToastStore.getState().push({ kind: 'success', title, ...opts }),
  error: (title: string) => useToastStore.getState().push({ kind: 'error', title }, 4600),
  info: (title: string, opts?: { actionLabel?: string; actionTo?: string }) =>
    useToastStore.getState().push({ kind: 'info', title, ...opts }),
}
