import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { Account, Card, KIND_LABEL, Movement, Tag } from '../models';
import { brl, dateBr, todayIso } from '../money';
import { MovementForm } from './movement-form';

@Component({
  selector: 'app-movements',
  imports: [FormsModule, MovementForm],
  template: `
    <h1>Lançamentos</h1>
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <h2>{{ editing() ? 'Editar lançamento' : 'Novo lançamento' }}</h2>
      <app-movement-form [accounts]="accounts()" [cards]="cards()" [tags]="tags()" [editing]="editing()"
        (saved)="editing.set(null); load()" (cancel)="editing.set(null)" />
    </div>
    <div class="card">
      <form class="inline" (ngSubmit)="load()" style="margin-bottom:12px">
        <label>Mês<input type="month" [(ngModel)]="month" name="month" /></label>
        <label>Conta / cartão
          <select [(ngModel)]="source" name="source">
            <option value="">Todos</option>
            @for (a of accounts(); track a.id) { <option [value]="'a:' + a.id">{{ a.name }}</option> }
            @for (c of cards(); track c.id) { <option [value]="'c:' + c.id">{{ c.name }}</option> }
          </select>
        </label>
        <label>Status
          <select [(ngModel)]="status" name="status">
            <option value="">Todos</option><option value="DONE">Realizados</option><option value="PLANNED">Previstos</option>
          </select>
        </label>
        <label>Tag
          <select [(ngModel)]="tagId" name="tagId">
            <option value="">Todas</option>
            @for (t of tags(); track t.id) { <option [value]="t.id">{{ t.name }}</option> }
          </select>
        </label>
        <button type="submit">Filtrar</button>
      </form>
      <table>
        <thead><tr><th>Data</th><th>Descrição</th><th>Tipo</th><th>Onde</th><th>Status</th><th class="num">Valor</th><th></th></tr></thead>
        <tbody>
          @for (m of list(); track m.id) {
            <tr>
              <td>{{ dateBr(m.occurredOn) }}</td>
              <td>{{ m.description || '—' }}
                @for (id of m.tagIds; track id) {
                  <span class="tag" [style.background]="tagById().get(id)?.color">{{ tagById().get(id)?.name }}</span>
                }
                @if (m.recurrenceId) { <span class="badge">recorrente</span> }
              </td>
              <td>{{ kindLabel[m.kind] }}</td>
              <td>{{ where(m) }}</td>
              <td><span class="badge" [class.planned]="m.status === 'PLANNED'" [class.done]="m.status === 'DONE'">
                {{ m.status === 'DONE' ? 'realizado' : 'previsto' }}</span></td>
              <td class="num" [class.pos]="m.kind === 'INCOME'" [class.neg]="m.kind === 'EXPENSE'">{{ brl(m.amountCents) }}</td>
              <td class="actions">
                @if (m.status === 'PLANNED') { <button class="link" (click)="run(api.confirmMovement(m.id))">Confirmar</button> }
                @if (!m.paidInvoiceId) { <button class="link" (click)="editing.set(m)">Editar</button> }
                <button class="link danger" (click)="remove(m)">Apagar</button>
                @if (m.installmentGroupId) {
                  <button class="link danger" (click)="removeGroup(m)">Apagar parcelamento</button>
                }
              </td>
            </tr>
          } @empty {
            <tr><td colspan="7" class="muted">Nenhum lançamento no período.</td></tr>
          }
        </tbody>
        <tfoot>
          <tr><td colspan="5">Entradas {{ brl(totals().income) }} · Saídas {{ brl(totals().expense) }}</td><td></td><td></td></tr>
        </tfoot>
      </table>
    </div>
  `,
})
export class MovementsPage implements OnInit {
  protected readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly kindLabel = KIND_LABEL;

  protected readonly list = signal<Movement[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly cards = signal<Card[]>([]);
  protected readonly tags = signal<Tag[]>([]);
  protected readonly editing = signal<Movement | null>(null);
  protected readonly error = signal('');
  protected readonly tagById = computed(() => new Map(this.tags().map((t) => [t.id, t])));
  protected readonly totals = computed(() => {
    let income = 0, expense = 0;
    for (const m of this.list()) {
      if (m.kind === 'INCOME') income += m.amountCents;
      if (m.kind === 'EXPENSE') expense += m.amountCents;
    }
    return { income, expense };
  });

  month = todayIso().slice(0, 7);
  source = '';
  status = '';
  tagId = '';

  async ngOnInit() {
    const [accounts, cards, tags] = await Promise.all([this.api.accounts(), this.api.cards(), this.api.tags()]);
    this.accounts.set(accounts);
    this.cards.set(cards);
    this.tags.set(tags);
    await this.load();
  }

  async load() {
    const [y, m] = this.month.split('-').map(Number);
    const last = new Date(y, m, 0).getDate();
    const [type, id] = this.source.split(':');
    try {
      this.list.set(await this.api.movements({
        from: `${this.month}-01`, to: `${this.month}-${last}`,
        accountId: type === 'a' ? id : null, cardId: type === 'c' ? id : null,
        status: this.status, tagId: this.tagId,
      }));
      this.error.set('');
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  where(m: Movement): string {
    const acc = (id: string | null) => this.accounts().find((a) => a.id === id)?.name ?? '?';
    if (m.kind === 'TRANSFER') return `${acc(m.accountId)} → ${acc(m.destinationAccountId)}`;
    if (m.cardId) return '💳 ' + (this.cards().find((c) => c.id === m.cardId)?.name ?? '?');
    return acc(m.accountId);
  }

  remove(m: Movement) {
    if (confirm('Apagar este lançamento?')) this.run(this.api.deleteMovement(m.id));
  }

  removeGroup(m: Movement) {
    if (confirm(`Apagar as ${m.installmentsCount} parcelas desta compra?`)) {
      this.run(this.api.deleteInstallmentGroup(m.installmentGroupId!));
    }
  }

  async run(p: Promise<unknown>) {
    try {
      await p;
      await this.load();
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }
}
