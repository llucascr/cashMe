import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { Account, Card, Movement, MovementKind, MovementStatus, Tag } from '../models';
import { fromCents, toCents, todayIso } from '../money';

/** Formulário de lançamento: cria (com parcelas) ou edita um lançamento. */
@Component({
  selector: 'app-movement-form',
  imports: [FormsModule],
  template: `
    @if (error()) { <div class="error">{{ error() }}</div> }
    <form class="inline" (ngSubmit)="save()">
      <label>Tipo
        <select [(ngModel)]="kind" name="kind">
          <option value="EXPENSE">Saída</option>
          <option value="INCOME">Entrada</option>
          <option value="TRANSFER">Transferência</option>
        </select>
      </label>
      <label>Valor (R$)<input class="money" [(ngModel)]="amount" name="amount" placeholder="0,00" required /></label>
      <label>Data<input type="date" [(ngModel)]="date" name="date" required /></label>
      <label>{{ kind === 'TRANSFER' ? 'De' : 'Conta ou cartão' }}
        <select [(ngModel)]="source" name="source">
          <optgroup label="Contas">
            @for (a of activeAccounts(); track a.id) { <option [value]="'a:' + a.id">{{ a.name }}</option> }
          </optgroup>
          @if (kind === 'EXPENSE') {
            <optgroup label="Cartões">
              @for (c of activeCards(); track c.id) { <option [value]="'c:' + c.id">{{ c.name }}</option> }
            </optgroup>
          }
        </select>
      </label>
      @if (kind === 'TRANSFER') {
        <label>Para
          <select [(ngModel)]="destination" name="destination">
            @for (a of activeAccounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
          </select>
        </label>
      }
      <label>Descrição<input [(ngModel)]="description" name="description" /></label>
      @if (!editing() && kind === 'EXPENSE') {
        <label>Parcelas<input type="number" min="1" max="120" style="width:70px" [(ngModel)]="installments" name="installments" /></label>
      }
      <label>Status
        <select [(ngModel)]="status" name="status">
          <option value="">Automático</option>
          <option value="DONE">Realizado</option>
          <option value="PLANNED">Previsto</option>
        </select>
      </label>
      @if (tags().length) {
        <label>Tags
          <select multiple [(ngModel)]="tagIds" name="tagIds" style="min-height:34px">
            @for (t of tags(); track t.id) { <option [value]="t.id">{{ t.name }}</option> }
          </select>
        </label>
      }
      <button class="primary" type="submit" [disabled]="busy()">{{ editing() ? 'Salvar' : 'Lançar' }}</button>
      @if (editing()) { <button type="button" (click)="cancel.emit()">Cancelar</button> }
    </form>
  `,
})
export class MovementForm {
  private readonly api = inject(ApiService);

  readonly accounts = input.required<Account[]>();
  readonly cards = input<Card[]>([]);
  readonly tags = input<Tag[]>([]);
  readonly editing = input<Movement | null>(null);
  readonly saved = output<void>();
  readonly cancel = output<void>();

  protected readonly activeAccounts = computed(() => this.accounts().filter((a) => !a.archived));
  protected readonly activeCards = computed(() => this.cards().filter((c) => !c.archived));
  protected readonly error = signal('');
  protected readonly busy = signal(false);

  kind: MovementKind = 'EXPENSE';
  amount = '';
  date = todayIso();
  source = '';
  destination = '';
  description = '';
  installments = 1;
  status: MovementStatus | '' = '';
  tagIds: string[] = [];

  constructor() {
    effect(() => {
      const m = this.editing();
      const accounts = this.activeAccounts();
      if (m) {
        this.kind = m.kind;
        this.amount = fromCents(m.amountCents);
        this.date = m.occurredOn;
        this.source = m.cardId ? 'c:' + m.cardId : 'a:' + m.accountId;
        this.destination = m.destinationAccountId ?? '';
        this.description = m.description ?? '';
        this.status = m.status;
        this.tagIds = [...m.tagIds];
      } else {
        const main = accounts.find((a) => a.type !== 'RESERVE') ?? accounts[0];
        if (!this.source && main) this.source = 'a:' + main.id;
        const other = accounts.find((a) => a.id !== main?.id);
        if (!this.destination && other) this.destination = other.id;
      }
    });
  }

  async save() {
    this.error.set('');
    const cents = toCents(this.amount);
    if (!cents || cents <= 0 || Number.isNaN(cents)) {
      this.error.set('Informe um valor maior que zero');
      return;
    }
    const [type, id] = this.source.split(':');
    const body = {
      kind: this.kind,
      status: this.status || null,
      amountCents: cents,
      occurredOn: this.date,
      description: this.description || null,
      accountId: type === 'a' ? id : null,
      cardId: type === 'c' && this.kind === 'EXPENSE' ? id : null,
      destinationAccountId: this.kind === 'TRANSFER' ? this.destination : null,
      tagIds: this.tagIds,
      installments: this.installments > 1 ? this.installments : null,
    };
    if (body.cardId === null && body.accountId === null) {
      this.error.set('Escolha uma conta');
      return;
    }
    this.busy.set(true);
    try {
      const m = this.editing();
      if (m) {
        await this.api.updateMovement(m.id, { ...body, status: body.status ?? m.status });
      } else {
        await this.api.createMovement(body);
        this.amount = '';
        this.description = '';
        this.installments = 1;
      }
      this.saved.emit();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
