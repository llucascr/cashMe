import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { ApiService, errorMessage } from '../api.service';
import { AuthService } from '../auth.service';

@Component({
  selector: 'app-login',
  imports: [FormsModule],
  template: `
    <div class="card" style="max-width:380px;margin:60px auto">
      <img src="logo.svg" alt="" width="48" height="48" style="display:block;margin-bottom:12px" />
      <h1>CashMe</h1>
      <p class="muted">{{ mode() === 'login' ? 'Entre para testar a API.' : 'Crie uma conta de teste.' }}</p>
      @if (error()) { <div class="error">{{ error() }}</div> }
      <form (ngSubmit)="submit()" style="display:flex;flex-direction:column;gap:10px">
        @if (mode() === 'register') { <label>Nome<input [(ngModel)]="name" name="name" required /></label> }
        <label>Email<input type="email" [(ngModel)]="email" name="email" required /></label>
        <label>Senha<input type="password" [(ngModel)]="password" name="password" required minlength="8" /></label>
        <button class="primary" type="submit" [disabled]="busy()">{{ mode() === 'login' ? 'Entrar' : 'Criar conta' }}</button>
      </form>
      <p style="margin-top:14px">
        <button class="link" (click)="mode.set(mode() === 'login' ? 'register' : 'login')">
          {{ mode() === 'login' ? 'Não tem conta? Criar uma' : 'Já tenho conta' }}
        </button>
      </p>
    </div>
  `,
})
export class LoginPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly mode = signal<'login' | 'register'>('login');
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  name = '';
  email = '';
  password = '';

  async submit() {
    this.error.set('');
    this.busy.set(true);
    try {
      const res = this.mode() === 'login'
        ? await this.api.login({ email: this.email, password: this.password })
        : await this.api.register({
            name: this.name, email: this.email, password: this.password,
            timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
          });
      this.auth.save(res);
      this.router.navigateByUrl('/saldos');
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
