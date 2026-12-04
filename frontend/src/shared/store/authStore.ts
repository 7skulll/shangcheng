import { create } from 'zustand'
import { persist } from 'zustand/middleware'
import type { UserRole } from '../api/types'

export interface AuthSession {
  token: string
  userId: number
  username: string
  nickname?: string
  role: UserRole
}

interface AuthState {
  session: AuthSession | null
  setSession: (session: AuthSession) => void
  clearSession: () => void
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      session: null,
      setSession: (session) => set({ session }),
      clearSession: () => set({ session: null }),
    }),
    {
      name: 'shangcheng-auth-session',
    },
  ),
)
