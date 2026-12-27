import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { cardOptions } from '../bank';
import { ApiService, errorMessage } from '../api.service';
import { Account, Card, Frequency, FREQUENCY_LABEL, KIND_LABEL, MovementKind, Recurrence, Tag } from '../models';
import { brl, dateBr, fromCents, toCents, todayIso } from '../money';
import { AvatarMenu, Viewport } from '../mobile';

@Component({
  selector: 'app-recurrences',
  imports: [FormsModule, AvatarMenu],
  template: `
    <div class="apoio">
    @if (vp.mobile()) { <div class="cabecalho-apoio"><h1>Recorrências</h1><app-avatar-menu /></div> } @else { <h1>Recorrências</h1> }
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <h2>{{ editingId ? 'Editar (vale desta ocorrência em diante)' : 'Nova recorrência' }}</h2>
      <form class="inline" (ngSubmit)="save()">
        <label>Tipo
          <select [(ngModel)]="kind" name="kind">
            <option value="EXPENSE">Saída</option><option value="INCOME">Entrada</option><option value="TRANSFER">Transferência</option>
          </select>
        </label>
        <label>Descrição<input [(ngModel)]="description" name="description" required /></label>
        <label>Valor (R$)<input class="money" [(ngModel)]="amount" name="amount" /></label>
        <label>{{ kind === 'TRANSFER' ? 'De' : 'Conta ou cartão' }}
          <select [(ngModel)]="source" name="source">
            @for (a of activeAccounts(); track a.id) { <option [value]="'a:' + a.id">{{ a.name }}</option> }
            @if (kind === 'EXPENSE') { @for (c of cardOptions(cards()); track c.value) { <option [value]="c.value">💳 {{ c.label }}</option> } }
          </select>
        </label>
        @if (kind === 'TRANSFER') {
          <label>Para
            <select [(ngModel)]="destination" name="destination">
              @for (a of activeAccounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
            </select>
          </label>
        }
        <label>Frequência
          <select [(ngModel)]="frequency" name="frequency">
            <option value="MONTHLY">Mensal</option><option value="WEEKLY">Semanal</option><option value="YEARLY">Anual</option>
          </select>
        </label>
        <label>A cada<input type="number" min="1" style="width:60px" [(ngModel)]="interval" name="interval" /></label>
        <label>Início<input type="date" [(ngModel)]="startDate" name="startDate" /></label>
        <label>Fim (opcional)<input type="date" [(ngModel)]="endDate" name="endDate" /></label>
        @if (tags().length) {
          <label>Tags
            <select multiple [(ngModel)]="tagIds" name="tagIds" style="min-height:34px">
              @for (t of tags(); track t.id) { <option [value]="t.id">{{ t.name }}</option> }
            </select>
          </label>
        }
        <button class="primary" type="submit">Salvar</button>
        @if (editingId) { <button type="button" (click)="reset()">Cancelar</button> }
      </form>
      <p class="muted" style="margin-bottom:0">A API gera os lançamentos previstos dos próximos 12 meses. Ocorrências com data passada aparecem em "Previstos para confirmar".</p>
    </div>
    <div class="card">
      <table>
        <thead><tr><th>Descrição</th><th>Tipo</th><th>Frequência</th><th>Período</th><th>Próxima</th><th class="num">Valor</th><th></th></tr></thead>
        <tbody>
          @for (r of list(); track r.id) {
            <tr>
              <td>{{ r.description }}</td><td>{{ kindLabel[r.kind] }}</td>
              <td>{{ freqLabel[r.frequency] }}{{ r.intervalCount > 1 ? ' (a cada ' + r.intervalCount + ')' : '' }}</td>
              <td>{{ dateBr(r.startDate) }}{{ r.endDate ? ' até ' + dateBr(r.endDate) : '' }}</td>
              <td>{{ dateBr(r.nextOccurrence) || '—' }}</td>
              <td class="num">{{ brl(r.amountCents) }}</td>
              <td class="actions">
                <button class="link" (click)="edit(r)">Editar</button>
                <button class="link danger" (click)="remove(r)">Encerrar</button>
              </td>
            </tr>
          } @empty { <tr><td colspan="7" class="muted">Nenhuma recorrência ainda.</td></tr> }
        </tbody>
      </table>
    </div>
    </div>
  `,
})
export class RecurrencesPage implements OnInit {
  protected readonly cardOptions = cardOptions;
  protected readonly vp = inject(Viewport);
  private readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly kindLabel = KIND_LABEL;
  protected readonly freqLabel = FREQUENCY_LABEL;
  protected readonly list = signal<Recurrence[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly cards = signal<Card[]>([]);
  protected readonly tags = signal<Tag[]>([]);
  protected readonly activeAccounts = computed(() => this.accounts().filter((a) => !a.archived));
  protected readonly error = signal('');

  editingId = '';
  kind: MovementKind = 'EXPENSE';
  description = '';
  amount = '';
  source = '';
  destination = '';
  frequency: Frequency = 'MONTHLY';
  interval = 1;
  startDate = todayIso();
  endDate = '';
  tagIds: string[] = [];

  async ngOnInit() {
    const [accounts, cards, tags] = await Promise.all([this.api.accounts(), this.api.cards(), this.api.tags()]);
    this.accounts.set(accounts);
    this.cards.set(cards.filter((c) => !c.archived));
    this.tags.set(tags);
    this.reset();
    await this.load();
  }

  async load() {
    try { this.list.set(await this.api.recurrences()); } catch (e) { this.error.set(errorMessage(e)); }
  }

  edit(r: Recurrence) {
    this.editingId = r.id;
    this.kind = r.kind;
    this.description = r.description;
    this.amount = fromCents(r.amountCents);
    this.source = r.cardId ? this.cardSource(r) : 'a:' + r.accountId;
    this.destination = r.destinationAccountId ?? '';
    this.frequency = r.frequency;
    this.interval = r.intervalCount;
    this.startDate = r.startDate;
    this.endDate = r.endDate ?? '';
    this.tagIds = [...r.tagIds];
  }

  /** Assinatura sem cartão informado aparece no primeiro da fatura. */
  private cardSource(r: Recurrence): string {
    const number = r.cardNumberId ?? this.cards().find((c) => c.id === r.cardId)?.numbers[0]?.id ?? '';
    return `c:${r.cardId}:${number}`;
  }

  reset() {
    const accounts = this.activeAccounts();
    this.editingId = '';
    this.description = '';
    this.amount = '';
    const main = accounts.find((a) => a.type !== 'RESERVE') ?? accounts[0];
    this.source = main ? 'a:' + main.id : '';
    this.destination = accounts.find((a) => a.id !== main?.id)?.id ?? '';
    this.endDate = '';
    this.tagIds = [];
  }

  async save() {
    const [type, id, numberId] = this.source.split(':');
    try {
      await this.api.saveRecurrence({
        kind: this.kind, description: this.description, amountCents: toCents(this.amount),
        accountId: type === 'a' ? id : null, cardId: type === 'c' && this.kind === 'EXPENSE' ? id : null, cardNumberId: type === 'c' && numberId ? numberId : null,
        destinationAccountId: this.kind === 'TRANSFER' ? this.destination : null,
        frequency: this.frequency, intervalCount: this.interval, startDate: this.startDate,
        endDate: this.endDate || null, tagIds: this.tagIds,
      }, this.editingId || undefined);
      this.reset();
      this.error.set('');
      await this.load();
    } catch (e) { this.error.set(errorMessage(e)); }
  }

  async remove(r: Recurrence) {
    if (!confirm(`Encerrar "${r.description}"? Os previstos futuros serão apagados.`)) return;
    try { await this.api.deleteRecurrence(r.id); await this.load(); } catch (e) { this.error.set(errorMessage(e)); }
  }
}
