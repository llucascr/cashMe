import { Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { Account, ACCOUNT_TYPE_LABEL, AccountType } from '../models';
import { brl, dateBr, fromCents, toCents, todayIso } from '../money';
import { AvatarMenu, Viewport } from '../mobile';

@Component({
  selector: 'app-accounts',
  imports: [FormsModule, AvatarMenu],
  template: `
    <div class="apoio">
    @if (vp.mobile()) { <div class="cabecalho-apoio"><h1>Contas</h1><app-avatar-menu /></div> } @else { <h1>Contas</h1> }
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <h2>{{ editingId ? 'Editar conta' : 'Nova conta' }}</h2>
      <form class="inline" (ngSubmit)="save()">
        <label>Nome<input [(ngModel)]="name" name="name" required /></label>
        <label>Tipo
          <select [(ngModel)]="type" name="type">
            @for (t of types; track t) { <option [value]="t">{{ typeLabel[t] }}</option> }
          </select>
        </label>
        <label>Saldo inicial (R$)<input class="money" [(ngModel)]="balance" name="balance" /></label>
        <label>Na data<input type="date" [(ngModel)]="balanceDate" name="balanceDate" /></label>
        <button class="primary" type="submit">Salvar</button>
        @if (editingId) { <button type="button" (click)="reset()">Cancelar</button> }
      </form>
      <p class="muted" style="margin-bottom:0">O saldo inicial vale no começo da data; lançamentos anteriores a ela não contam.
        Contas do tipo Reserva ficam fora do saldo projetado.</p>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>Conta</th><th>Tipo</th><th>Saldo inicial</th><th class="num">Saldo hoje</th><th></th></tr></thead>
        <tbody>
          @for (a of list(); track a.id) {
            <tr [class.muted]="a.archived">
              <td>{{ a.name }} @if (a.archived) { <span class="badge">arquivada</span> }</td>
              <td>{{ typeLabel[a.type] }}</td>
              <td>{{ brl(a.initialBalanceCents) }} em {{ dateBr(a.initialBalanceDate) }}</td>
              <td class="num" [class.neg]="a.balanceTodayCents < 0">{{ brl(a.balanceTodayCents) }}</td>
              <td class="actions">
                <button class="link" (click)="edit(a)">Editar</button>
                @if (!a.archived) { <button class="link danger" (click)="archive(a)">Arquivar</button> }
              </td>
            </tr>
          } @empty { <tr><td colspan="5" class="muted">Nenhuma conta ainda.</td></tr> }
        </tbody>
      </table>
    </div>
    </div>
  `,
})
export class AccountsPage implements OnInit {
  protected readonly vp = inject(Viewport);
  private readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly typeLabel = ACCOUNT_TYPE_LABEL;
  protected readonly types = Object.keys(ACCOUNT_TYPE_LABEL) as AccountType[];
  protected readonly list = signal<Account[]>([]);
  protected readonly error = signal('');

  editingId = '';
  name = '';
  type: AccountType = 'CHECKING';
  balance = '0,00';
  balanceDate = todayIso();
  archived = false;

  ngOnInit() { this.load(); }

  async load() {
    try { this.list.set(await this.api.accounts()); } catch (e) { this.error.set(errorMessage(e)); }
  }

  edit(a: Account) {
    this.editingId = a.id;
    this.name = a.name;
    this.type = a.type;
    this.balance = fromCents(a.initialBalanceCents);
    this.balanceDate = a.initialBalanceDate;
    this.archived = a.archived;
  }

  reset() {
    this.editingId = '';
    this.name = '';
    this.type = 'CHECKING';
    this.balance = '0,00';
    this.balanceDate = todayIso();
    this.archived = false;
  }

  /** Meta e descrição (editadas na tela Economias) seguem como estão. */
  private keep() {
    const a = this.list().find((x) => x.id === this.editingId);
    return { goalCents: a?.goalCents ?? null, description: a?.description ?? null };
  }

  async save() {
    try {
      await this.api.saveAccount({
        name: this.name, type: this.type, initialBalanceCents: toCents(this.balance),
        initialBalanceDate: this.balanceDate, archived: this.archived,
        ...this.keep(),
      }, this.editingId || undefined);
      this.reset();
      this.error.set('');
      await this.load();
    } catch (e) { this.error.set(errorMessage(e)); }
  }

  async archive(a: Account) {
    if (!confirm(`Arquivar ${a.name}?`)) return;
    try { await this.api.archiveAccount(a.id); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }
}
