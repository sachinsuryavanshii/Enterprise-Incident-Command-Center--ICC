import type { components } from './generated/assignment';

export type AuthUser = components['schemas']['UserResponse'];

const STORAGE_KEY = 'icc.session.v2';

interface StoredSession {
  token: string;
  user: AuthUser;
}

/** Reads and validates the persisted session from sessionStorage, clearing any legacy v1 entry. */
function readStored(): StoredSession | null {
  try {
    sessionStorage.removeItem('icc.session.v1');
    const raw = sessionStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as StoredSession;
    return parsed?.token && parsed?.user ? parsed : null;
  } catch {
    return null;
  }
}

let cached: StoredSession | null = readStored();
let unauthorizedHandler: (() => void) | null = null;

export const session = {
  /** Returns the current JWT bearer token from the in-memory session cache, or null if signed out. */
  getToken: (): string | null => cached?.token ?? null,
  /** Returns the authenticated user profile from the in-memory session cache, or null. */
  getUser: (): AuthUser | null => cached?.user ?? null,
  /** Stores the JWT token and user profile in memory and persists them to sessionStorage. */
  setSession: (token: string, user: AuthUser): void => {
    cached = { token, user };
    try {
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify(cached));
    } catch {
      /* ignore storage errors */
    }
  },
  /** Updates the cached token in memory, or clears the session when given a null or empty value. */
  setToken: (value: string | null): void => {
    if (!value) {
      session.clear();
    } else if (cached) {
      cached = { ...cached, token: value };
    }
  },
  /** Clears the in-memory session cache and removes the stored session from sessionStorage. */
  clear: (): void => {
    cached = null;
    try {
      sessionStorage.removeItem(STORAGE_KEY);
    } catch {
      /* ignore */
    }
  },
  /** Registers or clears the callback invoked when an authenticated request fails with HTTP 401. */
  onUnauthorized: (handler: (() => void) | null): void => {
    unauthorizedHandler = handler;
  },
  /** Clears the active session and invokes the registered unauthorized callback. */
  notifyUnauthorized: (): void => {
    session.clear();
    unauthorizedHandler?.();
  },
};
