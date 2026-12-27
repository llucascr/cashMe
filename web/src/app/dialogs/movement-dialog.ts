import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { cardOptions } from '../bank';
import { parseCents } from '../fmt';
import { Account, Movement, MovementKind, MovementRequest, MovementStatus } from '../models';
import { Category, MovementChange, Store, tagStyle } from '../store';
import { Dialogs, MovementPreset } from '../ui';

/**
 * Novo lançamento / editar lançamento (web), no estilo do diálogo "Nova tag" do design.
 * Como no botão + do iOS, o lançamento começa pela categoria, que define o tipo e de onde sai o dinheiro:
 * entrada = receita numa conta; saída = gasto fora da carteira; diário = gasto na carteira;
 * economia = transferência para (ou de) uma reserva; cartão = compra no cartão. Não há mais parcelar.
 */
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

        @if (canChangeCategory()) {
          <div class="segmento categorias" role="radiogroup" aria-label="Categoria">
            @for (c of categories; track c.v) {
              <button type="button" role="radio" [attr.aria-checked]="category() === c.v" [class.ativo]="category() === c.v"
                [attr.data-categoria]="c.v" (click)="setCategory(c.v)">{{ c.l }}</button>
            }
          </div>
        }

        <label class="campo"><span>Descrição</span><input [(ngModel)]="description" name="description" placeholder="Padaria" /></label>
        <div class="linha-campos">
          <label class="campo"><span>{{ sourceLabel() }}</span>
            <select [ngModel]="source()" (ngModelChange)="setSource($event)" name="source">
              @if (category() === 'cartao') {
                @for (c of options(); track c.value) { <option [value]="c.value">{{ c.label }}</option> }
                @empty { <option value="">Nenhum cartão</option> }
              } @else {
                @for (a of sourceAccounts(); track a.id) { <option [value]="'a:' + a.id">{{ a.name }}</option> }
                @empty { <option value="">{{ category() === 'diario' ? 'Nenhuma carteira' : 'Nenhuma conta' }}</option> }
              }
            </select>
          </label>
          @if (kind() === 'TRANSFER') {
            <label class="campo"><span>Para</span>
              <select [(ngModel)]="destination" name="destination">
                @for (a of destinationAccounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
                @empty { <option value="">Nenhuma reserva</option> }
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
  styles: `
    .categorias { justify-content: stretch; padding: 4px; background: var(--superficie-sutil); border: 0; }
    .categorias button { flex: 1; padding: 10px 6px; border-radius: 8px; font-size: 14px; }
    /* A categoria escolhida fica em verde-escuro (cor da marca), como no iOS. */
    .categorias button.ativo { background: var(--marca); color: #fff; font-weight: 600; }
  `,
})
export class MovementDialog implements OnInit {
  protected readonly store = inject(Store);
  private readonly api = inject(ApiService);
  private readonly dialogs = inject(Dialogs);

  readonly preset = input<MovementPreset | undefined>(undefined);
  readonly editing = input<Movement | undefined>(undefined);
  readonly close = output<void>();

  /** As mesmas cinco categorias, na mesma ordem, do botão + do iOS. */
  protected readonly categories: { v: Category; l: string }[] = [
    { v: 'entrada', l: 'Entrada' }, { v: 'saida', l: 'Saída' }, { v: 'diario', l: 'Diário' },
    { v: 'economia', l: 'Economia' }, { v: 'cartao', l: 'Cartão' },
  ];
  protected readonly category = signal<Category>('saida');
  protected readonly source = signal('');
  protected readonly kind = computed<MovementKind>(() => kindOf(this.category()));
  protected readonly tagIds = signal<string[]>([]);
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  protected readonly accounts = computed(() => this.store.accounts().filter((a) => !a.archived));
  protected readonly cards = computed(() => this.store.cards().filter((c) => !c.archived));

  /** Um item por cartão; a compra antiga sem cartão informado continua assim até alguém escolher um. */
  protected readonly options = computed(() => {
    const m = this.editing();
    const list = cardOptions(this.cards());
    const missing = m?.cardId && !m.cardNumberId ? this.cards().find((c) => c.id === m.cardId && c.numbers.length) : undefined;
    return missing ? [{ value: `c:${missing.id}:`, label: `${missing.bank || missing.name} (sem número)` }, ...list] : list;
  });

  /** Contas que valem como origem para a categoria escolhida (mesma regra do iOS e da tela de Saldos). */
  protected readonly sourceAccounts = computed(() => {
    const active = this.accounts();
    const reserves = this.store.reserveIds();
    switch (this.category()) {
      case 'entrada': return active.filter((a) => !reserves.has(a.id));
      case 'saida': return active.filter((a) => a.type !== 'WALLET' && !reserves.has(a.id));
      case 'diario': return active.filter((a) => a.type === 'WALLET');
      case 'cartao': return [];
      default: return active;
    }
  });

  /** Destinos de uma economia: guardar (conta → reserva) ou resgatar (reserva → conta). */
  protected readonly destinationAccounts = computed(() => {
    const sourceId = this.sourceAccountId();
    const active = this.accounts().filter((a) => a.id !== sourceId);
    if (this.category() !== 'economia') return active;
    const reserves = this.store.reserveIds();
    const fromReserve = !!sourceId && reserves.has(sourceId);
    return active.filter((a) => reserves.has(a.id) !== fromReserve);
  });

  protected readonly sourceLabel = computed(() => {
    switch (this.category()) {
      case 'cartao': return 'Cartão';
      case 'economia': case 'neutro': return 'De';
      default: return 'Conta';
    }
  });

  /** Fatura paga e parcelas mudam-se na tela do cartão; o resto pode trocar de categoria, como no iOS. */
  protected readonly canChangeCategory = computed(() => {
    const m = this.editing();
    return !m || (!m.paidInvoiceId && !m.installmentGroupId);
  });

  private readonly sourceAccountId = computed(() => (this.source().startsWith('a:') ? this.source().slice(2) : ''));

  amount = '';
  description = '';
  destination = '';
  date = '';
  repeat = false;
  status: MovementStatus | '' = '';

  protected style = tagStyle;

  ngOnInit() {
    this.date = this.store.todayIso();
    const m = this.editing();
    if (m) {
      // A categoria vem da mesma regra da lista. Gasto ou entrada direto numa reserva aparece como economia na
      // lista, mas aqui é editado pelo tipo dele.
      const c = this.store.toEntry(m).category;
      this.category.set(
        c === 'economia' && m.kind === 'INCOME' ? 'entrada'
          : c === 'economia' && m.kind === 'EXPENSE' ? 'saida'
          : c === 'cartao' && !m.cardId ? 'saida'
          : c,
      );
      this.amount = (m.amountCents / 100).toFixed(2).replace('.', ',');
      this.description = m.description ?? '';
      this.source.set(m.cardId ? `c:${m.cardId}:${m.cardNumberId ?? ''}` : 'a:' + m.accountId);
      this.destination = m.destinationAccountId ?? '';
      this.date = m.occurredOn;
      this.status = m.status;
      this.tagIds.set([...m.tagIds]);
      return;
    }
    const p = this.preset() ?? {};
    this.repeat = !!p.repeat;
    this.category.set(p.category ?? this.presetCategory(p.kind, p.accountId, p.cardId));
    if (p.date) this.date = p.date;
    if (p.cardId) this.source.set(this.options().find((o) => o.value.startsWith(`c:${p.cardId}:`))?.value ?? '');
    else if (p.accountId) this.source.set('a:' + p.accountId);
    if (p.destinationAccountId) this.destination = p.destinationAccountId;
    this.normalize();
  }

  private presetCategory(kind?: MovementKind, accountId?: string, cardId?: string): Category {
    if (cardId) return 'cartao';
    if (kind === 'TRANSFER') return 'economia';
    if (kind === 'INCOME') return 'entrada';
    const account = accountId ? this.store.accountById().get(accountId) : undefined;
    return account?.type === 'WALLET' ? 'diario' : 'saida';
  }

  setCategory(c: Category) {
    if (c === this.category()) return;
    this.category.set(c);
    this.normalize();
  }

  setSource(value: string) {
    this.source.set(value);
    this.normalize();
  }

  /** Mantém origem e destino válidos para a categoria, escolhendo um padrão quando falta. */
  private normalize() {
    if (this.category() === 'cartao') {
      if (!this.options().some((o) => o.value === this.source())) this.source.set(this.options()[0]?.value ?? '');
    } else {
      const options = this.sourceAccounts();
      if (!options.some((a) => 'a:' + a.id === this.source())) {
        const preferred: Account | undefined = ['entrada', 'saida', 'economia'].includes(this.category())
          ? options.find((a) => a.type === 'CHECKING')
          : undefined;
        const pick = preferred ?? options[0];
        this.source.set(pick ? 'a:' + pick.id : '');
      }
    }
    if (this.kind() === 'TRANSFER') {
      const dests = this.destinationAccounts();
      if (!dests.some((a) => a.id === this.destination)) this.destination = dests[0]?.id ?? '';
    } else {
      this.destination = '';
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
    const [type, id, numberId] = this.source().split(':');
    // estorno do banco continua estorno ao ser editado
    const current = this.editing();
    const kind = current?.cardId && type === 'c' ? current.kind : this.kind();
    const base = {
      kind,
      amountCents: cents,
      description: this.description.trim() || null,
      accountId: type === 'a' && id ? id : null,
      cardId: type === 'c' && id ? id : null,
      cardNumberId: type === 'c' && numberId ? numberId : null,
      destinationAccountId: kind === 'TRANSFER' ? this.destination || null : null,
      tagIds: this.tagIds(),
    };
    if (!base.accountId && !base.cardId) {
      this.error.set(this.category() === 'cartao' ? 'Escolha um cartão' : this.category() === 'diario' ? 'Escolha uma carteira' : 'Escolha uma conta');
      return;
    }
    if (kind === 'TRANSFER' && (!base.destinationAccountId || base.destinationAccountId === base.accountId)) {
      this.error.set('Escolha para onde vai o dinheiro');
      return;
    }
    const m = this.editing();
    if (m && this.store.isDraft(m)) {
      this.error.set('Este lançamento ainda está sendo salvo. Tente de novo em um instante.');
      return;
    }
    // Lançamento novo ou edição do mesmo tipo: a tela muda na hora e a API grava em segundo plano (Store.mutate).
    if (m && m.kind === kind) {
      const body: MovementRequest = { ...base, occurredOn: this.date, status: (this.status || m.status) as MovementStatus };
      return this.optimistic({
        remove: [m], add: [this.store.draft(body, m)],
        write: () => this.api.updateMovement(m.id, body), confirmed: (updated) => [updated],
      });
    }
    if (!m && !this.repeat) {
      const body: MovementRequest = { ...base, occurredOn: this.date, status: this.status || null, installments: null };
      return this.optimistic({
        add: [this.store.draft(body)], write: () => this.api.createMovement(body), confirmed: (list) => list,
      });
    }
    this.busy.set(true);
    try {
      if (m) {
        // A API não troca o tipo de um lançamento: grava um novo com a categoria nova e apaga o antigo (como no iOS).
        await this.api.createMovement({ ...base, occurredOn: this.date, status: (this.status || m.status) as MovementStatus, installments: null });
        await this.api.deleteMovement(m.id);
      } else {
        if (!base.description) throw new Error('Dê um nome para o lançamento que se repete');
        await this.api.saveRecurrence({ ...base, description: base.description, frequency: 'MONTHLY', intervalCount: 1, startDate: this.date });
      }
      await this.store.reload();
      this.close.emit();
    } catch (e) {
      this.error.set(errorMessage(e).replace(/^Error: /, ''));
    } finally {
      this.busy.set(false);
    }
  }

  /** Fecha o diálogo na hora; se a gravação em segundo plano falhar, a mudança é desfeita e aparece um aviso. */
  private optimistic<T>(change: MovementChange<T>) {
    this.store.mutate(change).catch((e) => this.dialogs.notify('Não deu para salvar: ' + errorMessage(e).replace(/^Error: /, ''), true));
    this.close.emit();
  }

  async remove(m: Movement) {
    if (this.store.isDraft(m)) return this.error.set('Este lançamento ainda está sendo salvo. Tente de novo em um instante.');
    this.optimistic({ remove: [m], write: () => this.api.deleteMovement(m.id), confirmed: () => [] });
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

/** Tipo do lançamento na API para cada categoria. */
function kindOf(c: Category): MovementKind {
  switch (c) {
    case 'entrada': return 'INCOME';
    case 'economia': case 'neutro': return 'TRANSFER';
    default: return 'EXPENSE';
  }
}
