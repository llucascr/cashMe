import { Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../api.service';
import { Account, Card, Movement, Tag, Today } from '../models';
import { brl, dateBr, fromCents, toCents } from '../money';
import { MovementForm } from './movement-form';

@Component({
  selector: 'app-today',
  imports: [FormsModule, RouterLink, MovementForm],
  template: `
    <h1>Hoje <span class="muted" style="font-weight:400;font-size:15px">{{ dateBr(t()?.today) }}</span></h1>
    @if (error()) { <div class="error">{{ error() }}</div> }
    @if (!accounts().length && loaded()) {
      <div class="card">Comece cadastrando uma conta em <a routerLink="/contas">Contas</a>.</div>
    }
    @if (t(); as t) {
      <div class="grid">
        <div class="card kpi hero">
          <div class="label">Diário disponível</div>
          <div class="value" [class.neg]="t.dailyAvailableCents < 0">{{ brl(t.dailyAvailableCents) }}</div>
          <div class="hint">Ainda dá para gastar hoje:
            <strong [class.neg]="t.remainingTodayCents < 0">{{ brl(t.remainingTodayCents) }}</strong>
            · gasto hoje {{ brl(t.spentTodayCents) }}</div>
        </div>
        <div class="card kpi">
          <div class="label">Saldo hoje</div>
          <div class="value" [class.neg]="t.balanceTodayCents < 0">{{ brl(t.balanceTodayCents) }}</div>
          <div class="hint">Contas fora de reserva</div>
        </div>
        <div class="card kpi">
          <div class="label">Previsto no fim do mês</div>
          <div class="value" [class.neg]="t.endOfMonthBalanceCents < 0">{{ brl(t.endOfMonthBalanceCents) }}</div>
          <div class="hint">{{ t.daysRemaining }} dias restantes, contando hoje</div>
        </div>
        <div class="card kpi">
          <div class="label">Meta de sobra do mês</div>
          <form class="row" (ngSubmit)="saveGoal()" style="margin-top:6px">
            <input class="money" [(ngModel)]="goal" name="goal" />
            <button type="submit">Salvar</button>
          </form>
          <div class="hint">O diário disponível já desconta a meta</div>
        </div>
      </div>
      @if (t.firstNegativeDate) {
        <div class="error">Atenção: o saldo fica negativo em {{ dateBr(t.firstNegativeDate) }}.
          <a routerLink="/projecao">Ver projeção</a></div>
      }
    }

    @if (accounts().length) {
      <div class="card">
        <h2>Lançamento rápido</h2>
        <app-movement-form [accounts]="accounts()" [cards]="cards()" [tags]="tags()" (saved)="load()" />
      </div>
    }

    <div class="grid">
      <div class="card">
        <h2>Previstos para confirmar ({{ pending().length }})</h2>
        @if (!pending().length) { <p class="muted">Nada pendente.</p> }
        <table>
          @for (m of pending(); track m.id) {
            <tr>
              <td>{{ dateBr(m.occurredOn) }}</td>
              <td>{{ m.description || '—' }}</td>
              <td class="num" [class.pos]="m.kind === 'INCOME'">{{ brl(m.amountCents) }}</td>
              <td class="actions">
                <button class="link" (click)="confirm(m)">Confirmar</button>
                <button class="link" (click)="confirmWithValue(m)">Outro valor</button>
              </td>
            </tr>
          }
        </table>
      </div>
      <div class="card">
        <h2>Próximos 7 dias</h2>
        @if (!t()?.upcoming?.length) { <p class="muted">Nenhum vencimento.</p> }
        <table>
          @for (u of t()?.upcoming ?? []; track u.id + u.date) {
            <tr>
              <td>{{ dateBr(u.date) }}</td>
              <td>{{ u.description || '—' }} @if (u.type === 'INVOICE') { <span class="badge">fatura</span> }</td>
              <td class="num" [class.pos]="u.kind === 'INCOME'">{{ brl(u.amountCents) }}</td>
            </tr>
          }
        </table>
      </div>
    </div>
  `,
})
export class TodayPage implements OnInit {
  private readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;

  protected readonly t = signal<Today | null>(null);
  protected readonly pending = signal<Movement[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly cards = signal<Card[]>([]);
  protected readonly tags = signal<Tag[]>([]);
  protected readonly error = signal('');
  protected readonly loaded = signal(false);
  goal = '';

  ngOnInit() {
    this.load();
  }

  async load() {
    try {
      const [t, pending, accounts, cards, tags] = await Promise.all([
        this.api.today(), this.api.pending(), this.api.accounts(), this.api.cards(), this.api.tags(),
      ]);
      this.goal = fromCents(t.savingsGoalCents);
      this.t.set(t);
      this.pending.set(pending);
      this.accounts.set(accounts);
      this.cards.set(cards);
      this.tags.set(tags);
      this.error.set('');
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.loaded.set(true);
    }
  }

  async saveGoal() {
    const month = this.t()?.today.slice(0, 7);
    if (!month) return;
    await this.run(() => this.api.savePlan(month, toCents(this.goal)));
  }

  confirm(m: Movement) {
    return this.run(() => this.api.confirmMovement(m.id));
  }

  confirmWithValue(m: Movement) {
    const value = prompt('Valor realizado (R$)', fromCents(m.amountCents));
    if (value === null) return;
    return this.run(() => this.api.confirmMovement(m.id, { amountCents: toCents(value) }));
  }

  private async run(action: () => Promise<unknown>) {
    try {
      await action();
      await this.load();
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }
}
