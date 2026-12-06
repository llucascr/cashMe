import { Injectable, computed, signal } from '@angular/core';
import { AuthResponse, User } from './models';

const KEY = 'cashme.auth';

/** Guarda os tokens no localStorage. Suficiente para o front de teste. */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly state = signal<AuthResponse | null>(this.load());
  readonly user = computed<User | null>(() => this.state()?.user ?? null);
  readonly loggedIn = computed(() => this.state() !== null);

  get accessToken(): string | null { return this.state()?.accessToken ?? null; }
  get refreshToken(): string | null { return this.state()?.refreshToken ?? null; }

  save(auth: AuthResponse): void {
    localStorage.setItem(KEY, JSON.stringify(auth));
    this.state.set(auth);
  }

  clear(): void {
    localStorage.removeItem(KEY);
    this.state.set(null);
  }

  private load(): AuthResponse | null {
    try {
      const raw = localStorage.getItem(KEY);
      return raw ? (JSON.parse(raw) as AuthResponse) : null;
    } catch {
      return null;
    }
  }
}
