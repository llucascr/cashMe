import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { ApiService } from './api.service';
import { AuthService } from './auth.service';
import { MovementDialog } from './dialogs/movement-dialog';
import { InvoiceDialog } from './dialogs/simple-dialogs';
import { Dialogs } from './ui';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MovementDialog, InvoiceDialog],
  template: `
    @if (auth.loggedIn()) {
      <header class="topbar">
        <a class="logo" routerLink="/saldos"><img class="marca" src="logo.svg" alt="" width="28" height="28" /><span class="nome">CashMe</span></a>
        <nav class="nav">
          <a routerLink="/saldos" routerLinkActive="ativo">Saldos</a>
          <a routerLink="/lancamentos" routerLinkActive="ativo">Lançamentos</a>
          <a routerLink="/cartoes" routerLinkActive="ativo">Cartões</a>
          <a routerLink="/economias" routerLinkActive="ativo">Economias</a>
          <a routerLink="/tags" routerLinkActive="ativo">Tags</a>
        </nav>
        <span class="spacer"></span>
        <button class="btn primario" (click)="dialogs.newMovement()">+  Lançar</button>
        <div class="menu-avatar">
          <button class="avatar" (click)="menu.set(!menu())" [attr.aria-label]="'Conta de ' + (auth.user()?.name ?? '')">
            {{ (auth.user()?.name ?? '?').charAt(0).toUpperCase() }}
          </button>
          @if (menu()) {
            <div class="menu" (click)="menu.set(false)">
              <span class="quem">{{ auth.user()?.name }} · {{ auth.user()?.email }}</span>
              <a routerLink="/contas">Contas</a>
              <a routerLink="/recorrencias">Recorrências</a>
              <a routerLink="/importar">Importar planilha</a>
              <button (click)="logout()">Sair</button>
            </div>
          }
        </div>
      </header>
    }
    <main><router-outlet /></main>
    @if (dialogs.movement(); as d) {
      <app-movement-dialog [preset]="d.preset" [editing]="d.editing" (close)="dialogs.movement.set(null)" />
    }
    @if (dialogs.invoice(); as cardId) {
      <app-invoice-dialog [cardId]="cardId" (close)="dialogs.invoice.set(null)" />
    }
    @if (dialogs.notice(); as n) { <div class="aviso-global" [class.erro]="n.error" role="status">{{ n.text }}</div> }
  `,
  styles: `
    .aviso-global { position: fixed; left: 50%; bottom: 28px; transform: translateX(-50%); z-index: 60; padding: 10px 16px; border-radius: 10px;
      background: var(--texto); color: #fff; font-size: 13px; box-shadow: 0 12px 32px rgba(0,0,0,.18); }
    .aviso-global.erro { background: var(--negativo); }
  `,
})
export class App {
  protected readonly auth = inject(AuthService);
  protected readonly dialogs = inject(Dialogs);
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  protected readonly menu = signal(false);

  async logout() {
    const refresh = this.auth.refreshToken;
    if (refresh) await this.api.logout(refresh).catch(() => undefined);
    this.auth.clear();
    location.href = '/login';
  }
}
