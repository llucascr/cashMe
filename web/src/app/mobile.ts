import { Component, Injectable, inject, output, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { ApiService } from './api.service';
import { AuthService } from './auth.service';

/**
 * Largura em que o web vira o layout do app iOS (barra de abas embaixo, títulos grandes, telas em uma coluna).
 * Acima dela o desktop fica exatamente como era.
 */
export const MOBILE_QUERY = '(max-width: 760px)';

/** Diz se a tela está no tamanho de celular, e acompanha a mudança (girar o aparelho, redimensionar a janela). */
@Injectable({ providedIn: 'root' })
export class Viewport {
  private readonly media = typeof matchMedia === 'function' ? matchMedia(MOBILE_QUERY) : null;
  readonly mobile = signal(this.media?.matches ?? false);

  constructor() {
    this.media?.addEventListener('change', (e) => this.mobile.set(e.matches));
  }
}

/** Avatar do canto do título, como no iOS: menu com Tags, Contas, Recorrências, Importar e Sair. */
@Component({
  selector: 'app-avatar-menu',
  imports: [RouterLink],
  template: `
    <button class="avatar m-avatar" (click)="aberto.set(!aberto())" [attr.aria-expanded]="aberto()"
      [attr.aria-label]="'Conta de ' + (auth.user()?.name ?? '')">
      {{ (auth.user()?.name ?? '?').charAt(0).toUpperCase() }}
    </button>
    @if (aberto()) {
      <div class="m-menu-fundo" (click)="aberto.set(false)"></div>
      <div class="menu m-menu" (click)="aberto.set(false)">
        <span class="quem">{{ auth.user()?.name }} · {{ auth.user()?.email }}</span>
        <a routerLink="/tags">Tags</a>
        <a routerLink="/contas">Contas</a>
        <a routerLink="/recorrencias">Recorrências</a>
        <a routerLink="/bancos">Bancos conectados</a>
        <a routerLink="/importar">Importar planilha</a>
        <button class="sair" (click)="logout()">Sair</button>
      </div>
    }
  `,
  styles: `
    :host { position: relative; flex: none; display: block; }
    .m-avatar { width: 36px; height: 36px; border-radius: 18px; font-size: 15px; color: var(--texto); }
    .m-menu-fundo { position: fixed; inset: 0; z-index: 19; }
    .m-menu { top: 44px; min-width: 220px; }
    .m-menu a, .m-menu button { padding: 11px 12px; font-size: 15px; }
    .m-menu .sair { color: var(--negativo); }
  `,
})
export class AvatarMenu {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  protected readonly aberto = signal(false);

  async logout() {
    const refresh = this.auth.refreshToken;
    if (refresh) await this.api.logout(refresh).catch(() => undefined);
    this.auth.clear();
    location.href = '/login';
  }
}

/**
 * Barra de abas do app iOS (RootView.TabBar): Saldos, Lançamentos, o "+" de novo lançamento no centro,
 * Faturas e Economias. Os ícones são os da issue #14: traço quando normal, preenchido quando selecionado.
 */
@Component({
  selector: 'app-tab-bar',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav class="abas" aria-label="Telas">
      <a routerLink="/saldos" routerLinkActive="sel" #s="routerLinkActive" [attr.aria-current]="s.isActive ? 'page' : null">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M3.5 20.5h17" />
          <rect class="p" x="5" y="12.5" width="3.5" height="5" rx="1" />
          <rect class="p" x="10.25" y="8.5" width="3.5" height="9" rx="1" />
          <rect class="p" x="15.5" y="4.5" width="3.5" height="13" rx="1" />
        </svg>
        <span>Saldos</span>
      </a>
      <a routerLink="/lancamentos" routerLinkActive="sel" #l="routerLinkActive" [attr.aria-current]="l.isActive ? 'page' : null">
        @if (l.isActive) {
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <rect x="2.5" y="2.5" width="19" height="19" rx="5.5" class="p" stroke="none" />
            <path class="c" d="M8.6 17V7M6.1 9.5 8.6 7l2.5 2.5M15.4 7v10M12.9 14.5l2.5 2.5 2.5-2.5" />
          </svg>
        } @else {
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 19.5V4.5M4.5 8 8 4.5 11.5 8M16 4.5v15M12.5 16 16 19.5 19.5 16" /></svg>
        }
        <span>Lançamentos</span>
      </a>
      <button class="mais" (click)="novo.emit()" aria-label="Novo lançamento">+</button>
      <a routerLink="/faturas" routerLinkActive="sel" #c="routerLinkActive" [attr.aria-current]="c.isActive ? 'page' : null">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path class="p" d="M5.5 3.5h13v17l-2.2-1.5-2.1 1.5-2.2-1.5-2.2 1.5-2.1-1.5-2.2 1.5z" />
          <path class="c" d="M9 8.5h6M9 12.5h6" />
        </svg>
        <span>Faturas</span>
      </a>
      <a routerLink="/economias" routerLinkActive="sel" #e="routerLinkActive" [attr.aria-current]="e.isActive ? 'page' : null">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path class="p" d="M18.5 8.2V5.5l-2.6 1.6A8.6 8.6 0 0 0 12.5 6.4C8.4 6.4 5 9 5 12.6c0 1.7.8 3.2 2 4.3v2.6h2.6v-1.3c.9.3 1.9.4 2.9.4s2-.1 2.9-.4v1.3H18v-2.6c.9-.7 1.6-1.6 2-2.6h1.5V11h-1.6c-.3-1-.8-2-1.4-2.8Z" />
          <path d="M5 12c-1.2 0-2-.7-2-1.7" />
          <path class="c" d="M10.5 9.3h3" />
          @if (e.isActive) {
            <circle cx="16" cy="10.8" r=".9" class="olho-sel" stroke="none" />
          } @else {
            <circle cx="16" cy="10.8" r=".6" class="olho" />
          }
        </svg>
        <span>Economias</span>
      </a>
    </nav>
  `,
  styles: `
    .abas {
      position: fixed; left: 0; right: 0; bottom: 0; z-index: 30;
      display: flex; align-items: flex-start; justify-content: space-between;
      padding: 8px 20px calc(8px + max(env(safe-area-inset-bottom), 12px));
      background: var(--superficie); border-top: 1px solid var(--borda);
    }
    a { width: 64px; display: flex; flex-direction: column; align-items: center; gap: 2px; padding-top: 6px;
      color: var(--texto-apagado); -webkit-tap-highlight-color: transparent; }
    a span { font-size: 10px; font-weight: 500; color: var(--texto-suave); white-space: nowrap; }
    a.sel { color: var(--marca); }
    a.sel span { color: var(--marca); }
    svg { width: 24px; height: 24px; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
    .olho { fill: currentColor; }
    a.sel .p { fill: currentColor; }
    a.sel .c, .olho-sel { stroke: var(--superficie); }
    .olho-sel { fill: var(--superficie); }
    .mais { width: 52px; height: 52px; margin: 0 6px; flex: none; border: 0; border-radius: 24px; background: var(--marca); color: #fff;
      font-size: 28px; font-weight: 500; line-height: 1; display: flex; align-items: center; justify-content: center;
      -webkit-tap-highlight-color: transparent; }
  `,
})
export class TabBar {
  readonly novo = output<void>();
}
