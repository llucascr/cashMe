import { Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { Account, Card, Invoice, Movement } from '../models';
import { brl, dateBr, fromCents, toCents } from '../money';

@Component({
  selector: 'app-cards',
  imports: [FormsModule],
  template: `
    <h1>Cartões</h1>
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <h2>{{ editingId ? 'Editar cartão' : 'Novo cartão' }}</h2>
      <form class="inline" (ngSubmit)="save()">
        <label>Nome<input [(ngModel)]="name" name="name" required /></label>
        <label>Limite (R$)<input class="money" [(ngModel)]="limit" name="limit" /></label>
        <label>Fecha dia<input type="number" min="1" max="31" style="width:70px" [(ngModel)]="closingDay" name="closingDay" /></label>
        <label>Vence dia<input type="number" min="1" max="31" style="width:70px" [(ngModel)]="dueDay" name="dueDay" /></label>
        <label>Paga com
          <select [(ngModel)]="paymentAccountId" name="paymentAccountId">
            @for (a of accounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
          </select>
        </label>
        <button class="primary" type="submit">Salvar</button>
        @if (editingId) { <button type="button" (click)="reset()">Cancelar</button> }
      </form>
      <p class="muted" style="margin-bottom:0">Compra antes do dia de fechamento entra na fatura do mês; no dia ou depois, na do mês seguinte.
        A fatura em aberto sai da conta de pagamento no vencimento.</p>
    </div>

    @for (c of list(); track c.id) {
      <div class="card">
        <div class="row" style="justify-content:space-between">
          <h2>{{ c.name }} @if (c.archived) { <span class="badge">arquivado</span> }</h2>
          <span>
            <button class="link" (click)="edit(c)">Editar</button>
            <button class="link" (click)="toggle(c)">{{ open() === c.id ? 'Esconder faturas' : 'Ver faturas' }}</button>
            @if (!c.archived) { <button class="link danger" (click)="archive(c)">Arquivar</button> }
          </span>
        </div>
        <p class="muted">Limite {{ brl(c.limitCents) }} · disponível {{ brl(c.availableLimitCents) }} ·
          fecha dia {{ c.closingDay }} · vence dia {{ c.dueDay }} · paga com {{ accountName(c.paymentAccountId) }}</p>
        @if (open() === c.id) {
          <table>
            <thead><tr><th>Competência</th><th>Fecha</th><th>Vence</th><th>Status</th><th class="num">Total</th><th></th></tr></thead>
            <tbody>
              @for (i of invoices(); track i.id) {
                <tr>
                  <td>{{ i.referenceMonth }}</td><td>{{ dateBr(i.closingDate) }}</td><td>{{ dateBr(i.dueDate) }}</td>
                  <td><span class="badge" [class.done]="i.status === 'PAID'">{{ statusLabel[i.status] }}</span></td>
                  <td class="num">{{ brl(i.totalCents) }}</td>
                  <td class="actions">
                    <button class="link" (click)="showItems(i)">Itens</button>
                    @if (i.status !== 'PAID') { <button class="link" (click)="pay(i, c)">Pagar</button> }
                    @else { <button class="link danger" (click)="unpay(i, c)">Desfazer pagamento</button> }
                  </td>
                </tr>
                @if (itemsOf() === i.id) {
                  @for (m of items(); track m.id) {
                    <tr class="muted"><td></td><td colspan="3">{{ dateBr(m.occurredOn) }} · {{ m.description || '—' }}</td>
                      <td class="num">{{ brl(m.amountCents) }}</td><td></td></tr>
                  }
                }
              } @empty { <tr><td colspan="6" class="muted">Nenhuma fatura ainda: lance uma compra no cartão.</td></tr> }
            </tbody>
          </table>
        }
      </div>
    } @empty { <div class="card muted">Nenhum cartão ainda.</div> }
  `,
})
export class CardsPage implements OnInit {
  private readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly statusLabel = { OPEN: 'aberta', CLOSED: 'fechada', PAID: 'paga' };
  protected readonly list = signal<Card[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly invoices = signal<Invoice[]>([]);
  protected readonly items = signal<Movement[]>([]);
  protected readonly open = signal('');
  protected readonly itemsOf = signal('');
  protected readonly error = signal('');

  editingId = '';
  name = '';
  limit = '0,00';
  closingDay = 1;
  dueDay = 10;
  paymentAccountId = '';

  async ngOnInit() {
    await this.load();
  }

  async load() {
    try {
      const [cards, accounts] = await Promise.all([this.api.cards(), this.api.accounts()]);
      this.list.set(cards);
      this.accounts.set(accounts.filter((a) => !a.archived));
      const main = this.accounts().find((a) => a.type !== 'RESERVE') ?? this.accounts()[0];
      if (!this.paymentAccountId && main) this.paymentAccountId = main.id;
      if (this.open()) this.invoices.set(await this.api.invoices(this.open()));
    } catch (e) { this.error.set(errorMessage(e)); }
  }

  accountName(id: string) { return this.accounts().find((a) => a.id === id)?.name ?? '?'; }

  edit(c: Card) {
    this.editingId = c.id;
    this.name = c.name;
    this.limit = fromCents(c.limitCents);
    this.closingDay = c.closingDay;
    this.dueDay = c.dueDay;
    this.paymentAccountId = c.paymentAccountId;
  }

  reset() {
    this.editingId = '';
    this.name = '';
    this.limit = '0,00';
  }

  async save() {
    try {
      await this.api.saveCard({
        name: this.name, limitCents: toCents(this.limit), closingDay: this.closingDay, dueDay: this.dueDay,
        paymentAccountId: this.paymentAccountId, archived: false,
      }, this.editingId || undefined);
      this.reset();
      this.error.set('');
      await this.load();
    } catch (e) { this.error.set(errorMessage(e)); }
  }

  async toggle(c: Card) {
    if (this.open() === c.id) { this.open.set(''); return; }
    this.open.set(c.id);
    this.itemsOf.set('');
    await this.load();
  }

  async showItems(i: Invoice) {
    if (this.itemsOf() === i.id) { this.itemsOf.set(''); return; }
    this.items.set(await this.api.invoiceMovements(i.id));
    this.itemsOf.set(i.id);
  }

  async pay(i: Invoice, c: Card) {
    if (!confirm(`Pagar ${brl(i.totalCents)} da fatura ${i.referenceMonth} com ${this.accountName(c.paymentAccountId)}?`)) return;
    try { await this.api.payInvoice(i.id, {}); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }

  async unpay(i: Invoice, c: Card) {
    try { await this.api.unpayInvoice(i.id); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }

  async archive(c: Card) {
    if (!confirm(`Arquivar ${c.name}?`)) return;
    try { await this.api.archiveCard(c.id); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }
}
