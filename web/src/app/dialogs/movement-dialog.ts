import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { parseCents } from '../fmt';
import { Movement, MovementKind, MovementStatus } from '../models';
import { Store, tagStyle } from '../store';
import { MovementPreset } from '../ui';

/** Novo lançamento / editar lançamento (web), no estilo do diálogo "Nova tag" do design. */
@Component({
  selector: 'app-movement-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo largo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ editing() ? 'Editar lançamento' : 'Novo lançamento' }}</h2>
          <span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }

        <input class="valor-grande" [(ngModel)]="amount" name="amount" placeholder="R$ 0,00" inputmode="decimal" autofocus />

        @if (!editing()) {
          <div class="segmento" style="justify-content: stretch">
            @for (k of kinds; track k.v) {
              <button type="button" style="flex:1" [class.ativo]="kind() === k.v" (click)="setKind(k.v)">{{ k.l }}</button>
            }
          </div>
        }

        <label class="campo"><span>Descrição</span><input [(ngModel)]="description" name="description" placeholder="Padaria" /></label>
        <div class="linha-campos">
          <label class="campo"><span>{{ kind() === 'TRANSFER' ? 'De' : 'Conta ou cartão' }}</span>
            <select [(ngModel)]="source" name="source">
              <optgroup label="Contas">
                @for (a of accounts(); track a.id) { <option [value]="'a:' + a.id">{{ a.name }}</option> }
              </optgroup>
              @if (kind() === 'EXPENSE' && cards().length) {
                <optgroup label="Cartões">
                  @for (c of cards(); track c.id) { <option [value]="'c:' + c.id">{{ c.name }}</option> }
                </optgroup>
              }
            </select>
          </label>
          @if (kind() === 'TRANSFER') {
            <label class="campo"><span>Para</span>
              <select [(ngModel)]="destination" name="destination">
                @for (a of accounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
              </select>
            </label>
          }
          <label class="campo"><span>Data</span><input type="date" [(ngModel)]="date" name="date" required /></label>
        </div>

        @if (store.tags().length) {
          <div class="campo">
            <span>Tags</span>
            <div class="chips">
              @for (t of store.tags(); track t.id) {
                <button type="button" class="tag" [class.ativo]="tagIds().includes(t.id)" [style.color]="style(t.color).color"
                  [style.background]="style(t.color).background" (click)="toggleTag(t.id)">
                  <span class="h">#</span><span class="n">{{ t.name }}</span>
                </button>
              }
            </div>
          </div>
        }

        @if (!editing()) {
          <div class="linha-campos">
            <label class="campo"><span>Repetir</span>
              <select [(ngModel)]="repeat" name="repeat">
                <option [ngValue]="false">Não</option>
                <option [ngValue]="true">Todo mês</option>
              </select>
            </label>
            <label class="campo"><span>Parcelar</span>
              <select [(ngModel)]="installments" name="installments" [disabled]="repeat || kind() !== 'EXPENSE'">
                <option [ngValue]="1">Não</option>
                @for (n of parcelas; track n) { <option [ngValue]="n">{{ n }}x</option> }
              </select>
            </label>
            <label class="campo"><span>Situação</span>
              <select [(ngModel)]="status" name="status" [disabled]="repeat">
                <option value="">Automática</option>
                <option value="DONE">Realizado</option>
                <option value="PLANNED">Previsto</option>
              </select>
            </label>
          </div>
        } @else {
          <label class="campo"><span>Situação</span>
            <select [(ngModel)]="status" name="status">
              <option value="DONE">Realizado</option>
              <option value="PLANNED">Previsto</option>
            </select>
          </label>
        }

        <div class="acoes">
          @if (editing(); as m) {
            <button type="button" class="btn perigo" (click)="remove(m)" [disabled]="busy()">Excluir</button>
            @if (m.installmentGroupId) {
              <button type="button" class="btn perigo" (click)="removeGroup(m)" [disabled]="busy()">Excluir parcelas</button>
            }
            <span class="spacer"></span>
          }
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          <button type="submit" class="btn primario" [disabled]="busy()">{{ editing() ? 'Salvar' : 'Lançar' }}</button>
        </div>
      </form>
    </div>
  `,
})
export class MovementDialog implements OnInit {
  protected readonly store = inject(Store);
  private readonly api = inject(ApiService);

  readonly preset = input<MovementPreset | undefined>(undefined);
  readonly editing = input<Movement | undefined>(undefined);
  readonly close = output<void>();

  protected readonly kinds: { v: MovementKind; l: string }[] = [
    { v: 'EXPENSE', l: 'Saída' }, { v: 'INCOME', l: 'Entrada' }, { v: 'TRANSFER', l: 'Transferência' },
  ];
  protected readonly parcelas = Array.from({ length: 23 }, (_, i) => i + 2);
  protected readonly kind = signal<MovementKind>('EXPENSE');
  protected readonly tagIds = signal<string[]>([]);
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  protected readonly accounts = computed(() => this.store.accounts().filter((a) => !a.archived));
  protected readonly cards = computed(() => this.store.cards().filter((c) => !c.archived));

  amount = '';
  description = '';
  source = '';
  destination = '';
  date = '';
  repeat = false;
  installments = 1;
  status: MovementStatus | '' = '';

  protected style = tagStyle;

  ngOnInit() {
    this.date = this.store.todayIso();
    const m = this.editing();
    const accounts = this.accounts();
    if (m) {
      this.kind.set(m.kind);
      this.amount = (m.amountCents / 100).toFixed(2).replace('.', ',');
      this.description = m.description ?? '';
      this.source = m.cardId ? 'c:' + m.cardId : 'a:' + m.accountId;
      this.destination = m.destinationAccountId ?? '';
      this.date = m.occurredOn;
      this.status = m.status;
      this.tagIds.set([...m.tagIds]);
      return;
    }
    const p = this.preset() ?? {};
    this.kind.set(p.kind ?? 'EXPENSE');
    this.repeat = !!p.repeat;
    const main = accounts.find((a) => a.type === 'CHECKING') ?? accounts.find((a) => a.type !== 'RESERVE') ?? accounts[0];
    this.source = p.cardId ? 'c:' + p.cardId : 'a:' + (p.accountId ?? main?.id ?? '');
    const dest = p.destinationAccountId ?? accounts.find((a) => a.type === 'RESERVE')?.id ?? accounts.find((a) => a.id !== main?.id)?.id;
    this.destination = dest ?? '';
  }

  setKind(k: MovementKind) {
    this.kind.set(k);
    if (k !== 'EXPENSE' && this.source.startsWith('c:')) {
      const main = this.accounts().find((a) => a.type !== 'RESERVE');
      this.source = 'a:' + (main?.id ?? '');
    }
  }

  toggleTag(id: string) {
    this.tagIds.update((ids) => (ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id]));
  }

  async save() {
    this.error.set('');
    const cents = parseCents(this.amount);
    if (!cents || cents <= 0 || Number.isNaN(cents)) {
      this.error.set('Informe um valor maior que zero');
      return;
    }
    const [type, id] = this.source.split(':');
    const kind = this.kind();
    const base = {
      kind,
      amountCents: cents,
      description: this.description.trim() || null,
      accountId: type === 'a' ? id : null,
      cardId: type === 'c' && kind === 'EXPENSE' ? id : null,
      destinationAccountId: kind === 'TRANSFER' ? this.destination : null,
      tagIds: this.tagIds(),
    };
    if (!base.accountId && !base.cardId) {
      this.error.set('Escolha uma conta ou cartão');
      return;
    }
    this.busy.set(true);
    try {
      const m = this.editing();
      if (m) {
        await this.api.updateMovement(m.id, { ...base, occurredOn: this.date, status: (this.status || m.status) as MovementStatus });
      } else if (this.repeat) {
        if (!base.description) throw new Error('Dê um nome para o lançamento que se repete');
        await this.api.saveRecurrence({ ...base, description: base.description, frequency: 'MONTHLY', intervalCount: 1, startDate: this.date });
      } else {
        await this.api.createMovement({
          ...base, occurredOn: this.date, status: this.status || null, installments: this.installments > 1 ? this.installments : null,
        });
      }
      await this.store.reload();
      this.close.emit();
    } catch (e) {
      this.error.set(errorMessage(e).replace(/^Error: /, ''));
    } finally {
      this.busy.set(false);
    }
  }

  async remove(m: Movement) {
    await this.run(() => this.api.deleteMovement(m.id));
  }

  async removeGroup(m: Movement) {
    await this.run(() => this.api.deleteInstallmentGroup(m.installmentGroupId!));
  }

  private async run(fn: () => Promise<unknown>) {
    this.busy.set(true);
    try {
      await fn();
      await this.store.reload();
      this.close.emit();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
