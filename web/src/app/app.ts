import { Component, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { ApiService } from './api.service';
import { AuthService } from './auth.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    @if (auth.loggedIn()) {
      <header class="topbar">
        <strong class="brand">CashMe <small>teste</small></strong>
        <nav>
          <a routerLink="/hoje" routerLinkActive="active">Hoje</a>
          <a routerLink="/lancamentos" routerLinkActive="active">Lançamentos</a>
          <a routerLink="/projecao" routerLinkActive="active">Projeção</a>
          <a routerLink="/contas" routerLinkActive="active">Contas</a>
          <a routerLink="/cartoes" routerLinkActive="active">Cartões</a>
          <a routerLink="/recorrencias" routerLinkActive="active">Recorrências</a>
          <a routerLink="/tags" routerLinkActive="active">Tags</a>
        </nav>
        <span class="who">{{ auth.user()?.name }} <button class="link" (click)="logout()">Sair</button></span>
      </header>
    }
    <main><router-outlet /></main>
  `,
})
export class App {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);

  async logout() {
    const refresh = this.auth.refreshToken;
    if (refresh) await this.api.logout(refresh).catch(() => undefined);
    this.auth.clear();
    this.router.navigateByUrl('/login');
  }
}
