import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { ApiService, errorMessage } from '../api.service';
import { bankColor, invoiceName } from '../bank';
import { CardDialog, SubscriptionDialog } from '../dialogs/simple-dialogs';
import { addMonths, dayMonthSpace, money, monthName } from '../fmt';
import { AvatarMenu, Viewport } from '../mobile';
import { Card, Invoice, InvoiceMonth, Movement, NumberTotal, Recurrence } from '../models';
import { Store } from '../store';
import { Dialogs } from '../ui';

interface BankInvoice {
  key: string;
  card: Card;
  name: string;
  initials: string;
  color: string;
  soft: string;
  /** null: nenhuma conta deste banco vence no mês */
  invoice: Invoice | null;
  numbers: NumberTotal[];
  movements: Movement[];
}

const ALL = 'todos';
const NO_NUMBER = 'sem';

/**
 * Faturas: uma por banco, com as contas de cada uma (spec 005). No computador, bancos à esquerda e a fatura escolhida
 * à direita; no celular, cada banco é uma faixa na cor dele que abre ali mesmo. Os totais vêm prontos da API.
 */
@Component({
  selector: 'app-faturas',
  imports: [CardDialog, SubscriptionDialog, AvatarMenu, NgTemplateOutlet],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Faturas</h1>
          @if (!vp.mobile()) { <p class="sub">Escolha o banco e veja tudo o que está na fatura dele</p> }
        </div>
        <span class="spacer"></span>
        <div class="mes" role="group" aria-label="Mês do vencimento">
          <button (click)="go(-1)" [disabled]="!data()" aria-label="Mês anterior">‹</button>
          <span aria-live="polite">{{ monthLabel() }}</span>
          <button (click)="go(1)" [disabled]="!data()" aria-label="Próximo mês">›</button>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
        @else { <button class="btn" (click)="editing.set('new')">+ Nova fatura</button> }
      </div>

      @if (error()) { <div class="erro">{{ error() }} <button class="link" (click)="load(month())">Tentar de novo</button></div> }

      @if (data(); as d) {
        @if (vp.mobile()) {
          <div class="a-pagar"><p>A pagar em {{ monthOnly() }}</p><b>{{ money(d.toPayCents) }}</b></div>
          @for (b of banks(); track b.key) {
            <section class="faixa" [style.--banco]="b.color">
              <button class="barra" (click)="toggle(b)" [attr.aria-expanded]="b === current()">
                <span class="txt"><b>{{ b.name }}</b><small>{{ summary(b) }}</small></span>
                <span class="total">{{ money(b.invoice?.totalCents) }}</span>
                <span class="seta" aria-hidden="true">{{ b === current() ? '▴' : '▾' }}</span>
              </button>
              @if (b === current()) {
                @if (b.invoice; as inv) {
                  <div class="situacao">
                    <p><b>{{ status(inv) }}</b>{{ dueIn(inv) }}<br />{{ closing(inv) }}</p>
                    @if (inv.status === 'PAID') {
                      <button class="desfazer" (click)="unpay(inv)" [disabled]="busy()">Desfazer pagamento</button>
                    } @else if (inv.totalCents > 0) {
                      <button (click)="pay(inv)" [disabled]="busy()">Pagar fatura</button>
                    }
                  </div>
                }
                <ng-container [ngTemplateOutlet]="noBank" [ngTemplateOutletContext]="{ $implicit: b }" />
                <ng-container [ngTemplateOutlet]="filter" [ngTemplateOutletContext]="{ $implicit: b }" />
                @for (m of rows(); track m.id) {
                  <button class="conta" [class.fora]="m.outsideBank" (click)="open(m)">
                    <span class="icone sans {{ icon(m).css }}">{{ icon(m).sign }}</span>
                    <span class="txt"><b>{{ title(m) }}</b><small>{{ day(m.occurredOn) }} · {{ kind(m, true) }}{{ digits(b, m, '••', ' · ') }}{{ m.outsideBank ? ' · ' + outside : '' }}</small></span>
                    <span class="v">{{ money(signed(m)) }}</span>
                  </button>
                } @empty { <div class="vazio-lista">{{ number() === all ? 'Nenhuma conta nesta fatura' : 'Nenhuma compra deste cartão nesta fatura' }}</div> }
                @if (adjustment(); as cents) {
                  <div class="conta"><span class="txt"><b>Ajuste do banco</b><small>encargos ou saldo anterior</small></span><span class="v">{{ money(cents) }}</span></div>
                }
                @if (rows().length) {
                  <div class="soma"><span>Total · {{ count(total().count) }}</span><span>{{ money(total().cents) }}</span></div>
                }
                <ng-container [ngTemplateOutlet]="actions" [ngTemplateOutletContext]="{ $implicit: b }" />
              }
            </section>
          } @empty { <div class="painel vazio-lista">Nenhuma fatura ainda. Crie a primeira em “+ Nova fatura”.</div> }
          <button class="btn nova" (click)="editing.set('new')">+ Nova fatura</button>
        } @else {
          <div class="colunas">
            <div class="bancos">
              <div class="a-pagar"><p>A pagar em {{ monthOnly() }}</p><b>{{ money(d.toPayCents) }}</b></div>
              @for (b of banks(); track b.key) {
                <button class="banco" [class.ativo]="b === current()" [attr.aria-pressed]="b === current()"
                  [style.--banco]="b.color" [style.--suave]="b.soft" (click)="select(b)">
                  <span class="sigla" aria-hidden="true">{{ b.initials }}</span>
                  <span class="txt"><b>{{ b.name }}</b><small>{{ due(b) }}</small></span>
                  <span class="total">{{ money(b.invoice?.totalCents) }}</span>
                </button>
              }
            </div>
            @if (current(); as b) {
              <section class="painel extrato" [style.--banco]="b.color">
                <div class="topo">
                  <div>
                    <p class="nome">Fatura {{ b.name }} @if (b.invoice; as inv) { <span class="pilula" [class.marca]="inv.status === 'PAID'">{{ status(inv) }}</span> }</p>
                    <p class="valor">{{ money(b.invoice?.totalCents) }}</p>
                  </div>
                  <span class="spacer"></span>
                  @if (b.invoice; as inv) { <p class="datas">{{ closing(inv) }}<br /><b>vence {{ day(inv.dueDate) }}</b></p> }
                  <div class="limite">
                    <div class="trilho"><div [style.width.%]="usedPercent(b.card)"></div></div>
                    <p>limite livre <b>{{ money(b.card.availableLimitCents) }}</b></p>
                  </div>
                  @if (b.invoice; as inv) {
                    @if (inv.status === 'PAID') {
                      <button class="btn secundario" (click)="unpay(inv)" [disabled]="busy()">Desfazer pagamento</button>
                    } @else if (inv.totalCents > 0) {
                      <button class="btn primario" (click)="pay(inv)" [disabled]="busy()">Pagar fatura</button>
                    }
                  }
                </div>
                <ng-container [ngTemplateOutlet]="noBank" [ngTemplateOutletContext]="{ $implicit: b }" />
                <ng-container [ngTemplateOutlet]="filter" [ngTemplateOutletContext]="{ $implicit: b }" />
                <div class="linha titulos"><span>Data</span><span>Conta</span><span>Cartão</span><span class="v">Valor</span></div>
                @for (m of rows(); track m.id) {
                  <button class="linha" [class.fora]="m.outsideBank" (click)="open(m)" [attr.aria-label]="'Abrir ' + title(m)">
                    <span class="suave">{{ day(m.occurredOn) }}</span>
                    <span class="nome-conta">
                      <span class="icone sans {{ icon(m).css }}">{{ icon(m).sign }}</span>
                      <span class="txt"><b>{{ title(m) }}</b><small>{{ kind(m) }}{{ m.outsideBank ? ' · ' + outside : '' }}</small></span>
                    </span>
                    <span class="suave">{{ digits(b, m, '••••') || '—' }}</span>
                    <span class="v">{{ money(signed(m)) }}</span>
                  </button>
                } @empty { <div class="vazio-lista">{{ number() === all ? 'Nenhuma conta deste banco vence em ' + monthOnly() : 'Nenhuma compra deste cartão nesta fatura' }}</div> }
                @if (adjustment(); as cents) {
                  <div class="linha"><span></span><span class="txt"><b>Ajuste do banco</b><small>encargos ou saldo anterior</small></span><span></span><span class="v">{{ money(cents) }}</span></div>
                }
                @if (rows().length) {
                  <div class="linha soma"><span>Total</span><span>{{ count(total().count) }}</span><span></span><span class="v">{{ money(total().cents) }}</span></div>
                }
                <ng-container [ngTemplateOutlet]="actions" [ngTemplateOutletContext]="{ $implicit: b }" />
              </section>
            } @else {
              <div class="painel vazio-lista extrato">Nenhuma fatura ainda. Crie a primeira em “+ Nova fatura”.</div>
            }
          </div>
        }
      } @else if (!error()) { <div class="carregando">Carregando…</div> }
    </div>

    <ng-template #noBank let-b>
      @if (!b.card.bank && !b.card.archived) {
        <button class="sem-banco" (click)="editing.set(b.card)">De qual banco é esta fatura? <b>Informar o banco</b></button>
      }
    </ng-template>
    <ng-template #filter let-b>
      @if (b.numbers.length > 1) {
        <div class="filtro"><div class="segmento sutil" role="group" aria-label="Filtrar por cartão">
          <button [class.ativo]="number() === all" [attr.aria-pressed]="number() === all" (click)="number.set(all)">Todos os cartões</button>
          @for (n of b.numbers; track n.cardNumberId) {
            <button [class.ativo]="number() === numberKey(n.cardNumberId)" [attr.aria-pressed]="number() === numberKey(n.cardNumberId)"
              (click)="number.set(numberKey(n.cardNumberId))">{{ n.lastDigits ? '•••• ' + n.lastDigits : 'sem número' }}</button>
          }
        </div></div>
      }
    </ng-template>
    <ng-template #actions let-b>
      @if (!b.card.archived) {
        <div class="acoes-fatura">
          <button class="link suave" (click)="editing.set(b.card)">Editar fatura</button>
          <span class="spacer"></span>
          <button class="link suave" (click)="subEditing.set({ cardId: b.card.id, sub: null })">+ assinatura</button>
          <button class="link suave" (click)="dialogs.newMovement({ kind: 'EXPENSE', cardId: b.card.id })">+ compra</button>
        </div>
      }
    </ng-template>

    @if (editing(); as e) { <app-card-dialog [card]="e === 'new' ? null : e" (close)="editing.set(null)" /> }
    @if (subEditing(); as se) {
      <app-subscription-dialog [cardId]="se.cardId" [subscription]="se.sub" (close)="subEditing.set(null)" />
    }
  `,
  styles: `
    button { text-align: left; }
    .btn { text-align: center; }
    .txt { flex: 1 1 0; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
    .txt b { font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .txt small { font-size: 12px; color: var(--texto-suave); }
    .mes { display: flex; align-items: center; background: var(--superficie); border: 1px solid var(--borda); border-radius: 10px; }
    .mes span { min-width: 108px; text-align: center; font-weight: 500; }
    .mes button { border: 0; background: none; padding: 8px 12px; font-size: 16px; line-height: 20px; }
    .colunas { display: grid; grid-template-columns: 300px minmax(0, 1fr); gap: 20px; align-items: start; }
    .bancos { display: flex; flex-direction: column; gap: 12px; }
    .bancos .a-pagar { padding: 18px 20px; border-radius: 14px; background: var(--marca); color: #fff; }
    .a-pagar b { font-weight: 600; font-size: 28px; }
    .banco { display: flex; align-items: center; gap: 12px; padding: 16px; border: 2px solid var(--borda); border-radius: 14px; background: var(--superficie); }
    .banco:hover { border-color: var(--banco); }
    .banco.ativo { border-color: var(--banco); background: var(--suave); }
    .banco .txt b, .banco .total { font-weight: 600; font-size: 15px; white-space: nowrap; }
    .sigla { flex: none; width: 36px; height: 36px; border-radius: 9px; background: var(--banco); color: #fff; font-weight: 600;
      display: flex; align-items: center; justify-content: center; }
    .topo { display: flex; align-items: center; gap: 28px; padding: 22px 24px 18px; }
    .topo .nome { display: flex; align-items: center; gap: 10px; font-weight: 600; font-size: 16px; }
    .topo .valor { font-weight: 600; font-size: 40px; line-height: 1.2; white-space: nowrap; }
    .datas { line-height: 1.6; color: var(--texto-suave); white-space: nowrap; }
    .datas b { font-weight: 600; color: var(--texto); }
    .limite { width: 170px; font-size: 12px; color: var(--texto-suave); }
    .limite b { font-weight: 600; color: var(--texto); white-space: nowrap; }
    .limite .trilho { margin-bottom: 6px; background: var(--neutro-suave); }
    .limite .trilho > div { background: var(--banco); }
    .filtro { display: flex; padding: 0 24px 16px; }
    .filtro .segmento { overflow-x: auto; }
    .filtro .segmento button { font-size: 13px; padding: 7px 12px; white-space: nowrap; }
    .linha { display: grid; grid-template-columns: 124px minmax(0, 1fr) 190px 130px; align-items: center; width: 100%; padding: 9px 24px;
      border: 0; border-top: 1px solid var(--borda); background: none; }
    button.linha:hover, .conta:hover { background: var(--superficie-sutil); }
    .nome-conta { display: flex; align-items: center; gap: 12px; min-width: 0; padding-right: 16px; }
    .v { text-align: right; font-weight: 600; white-space: nowrap; }
    .fora .v, .fora b { color: var(--texto-suave); font-weight: 400; }
    .titulos { font-size: 12px; font-weight: 500; color: var(--texto-suave); background: var(--superficie-sutil); }
    .titulos .v { font-weight: 500; }
    .soma { font-weight: 600; background: var(--superficie-sutil); padding-top: 14px; padding-bottom: 14px; }
    .acoes-fatura { display: flex; gap: 20px; padding: 14px 24px; border-top: 1px solid var(--borda); }
    .sem-banco { display: block; margin: 0 24px 16px; padding: 10px 14px; border: 0; border-radius: 10px; background: var(--marca-suave); color: var(--marca); }
    .sem-banco b { font-weight: 600; text-decoration: underline; text-underline-offset: 2px; }

    @media (max-width: 760px) {
      .cabecalho > .mes { order: 1; }
      .mes span { min-width: 100px; }
      .mes button { padding: 8px 9px; }
      .a-pagar p { font-size: 13px; color: var(--texto-suave); }
      .faixa { border: 1px solid var(--borda); border-radius: 16px; background: var(--superficie); overflow: hidden; }
      .barra { display: flex; align-items: center; gap: 10px; width: 100%; padding: 16px; border: 0; background: var(--banco); color: #fff; }
      .barra .txt b { font-weight: 600; font-size: 16px; }
      .barra .txt small { color: inherit; }
      .barra .total { font-weight: 600; font-size: 20px; white-space: nowrap; }
      .seta { width: 12px; font-size: 12px; }
      .situacao { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 0 16px 16px; background: var(--banco); color: #fff; font-size: 13px; line-height: 1.5; }
      .situacao b { font-weight: 600; }
      .situacao button { flex: none; min-height: 44px; padding: 0 18px; border: 1px solid #fff; border-radius: 10px; background: #fff; color: var(--banco); font-weight: 600; }
      .situacao .desfazer { background: transparent; color: #fff; }
      .situacao button:disabled { opacity: .6; }
      .sem-banco { margin: 12px 16px 0; }
      .filtro { padding: 12px 16px; }
      .filtro .segmento { max-width: 100%; }
      .conta { display: flex; align-items: center; gap: 12px; width: 100%; padding: 10px 16px; border: 0; border-top: 1px solid var(--borda); background: none; }
      .conta .txt b { font-size: 15px; }
      .soma { display: flex; justify-content: space-between; padding: 14px 16px; border-top: 1px solid var(--borda); }
      .acoes-fatura { padding: 14px 16px; }
      .nova { align-self: center; }
    }
  `,
})
export class FaturasPage {
  protected readonly vp = inject(Viewport);
  protected readonly dialogs = inject(Dialogs);
  private readonly store = inject(Store);
  private readonly api = inject(ApiService);

  protected readonly data = signal<InvoiceMonth | null>(null);
  protected readonly month = signal<string | undefined>(undefined);
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  protected readonly editing = signal<Card | 'new' | null>(null);
  protected readonly subEditing = signal<{ cardId: string; sub: Recurrence | null } | null>(null);
  protected readonly number = signal(ALL);
  /** Banco escolhido; undefined enquanto ninguém escolheu (vale o próximo a vencer) e null com todas as faixas fechadas. */
  private readonly chosen = signal<{ key: string; cardId: string } | null | undefined>(undefined);
  private requests = 0;

  protected readonly all = ALL;
  protected readonly outside = 'fora do banco, não soma';
  protected readonly money = money;
  protected readonly day = dayMonthSpace;

  constructor() {
    this.store.reload().catch((e) => this.error.set(errorMessage(e)));
    // qualquer gravação atualiza as faturas do Store: busca de novo o mês aberto
    effect(() => {
      this.store.invoices();
      if (this.store.loaded()) untracked(() => this.load(this.month()));
    });
  }

  protected readonly monthLabel = computed(() => {
    const m = this.month();
    return m ? `${monthName(m)} ${m.slice(0, 4)}` : '…';
  });
  protected readonly monthOnly = computed(() => monthName(this.month() ?? this.store.currentMonth()));

  /** As faturas do mês, na ordem do vencimento, e depois os bancos que não têm conta vencendo nele. */
  protected readonly banks = computed<BankInvoice[]>(() => {
    const byId = this.store.cardById();
    const view = (card: Card, rest: Pick<BankInvoice, 'key' | 'invoice' | 'numbers' | 'movements'>): BankInvoice => {
      const name = invoiceName(card);
      return { ...rest, numbers: allNumbers(card, rest), card, name, initials: name.slice(0, 2), ...pickColor(card) };
    };
    const details = (this.data()?.invoices ?? []).filter((d) => byId.has(d.invoice.cardId));
    const withInvoice = new Set(details.map((d) => d.invoice.cardId));
    return [
      ...details.map((d) => view(byId.get(d.invoice.cardId)!, { key: d.invoice.id, ...d })),
      ...this.store.cards().filter((c) => !c.archived && !withInvoice.has(c.id))
        .map((c) => view(c, { key: 'c:' + c.id, invoice: null, numbers: [], movements: [] })),
    ];
  });

  protected readonly current = computed<BankInvoice | undefined>(() => {
    const list = this.banks();
    const c = this.chosen();
    if (c === null && this.vp.mobile()) return undefined;
    return (c && (list.find((b) => b.key === c.key) ?? list.find((b) => b.card.id === c.cardId)))
      || list.find((b) => b.invoice && b.invoice.status !== 'PAID') || list[0];
  });

  protected readonly rows = computed(() => {
    const n = this.number();
    const list = (this.current()?.movements ?? []).filter((m) => n === ALL || this.numberKey(m.cardNumberId) === n);
    // o que não soma fica no fim
    return [...list.filter((m) => !m.outsideBank), ...list.filter((m) => m.outsideBank)];
  });

  /** Total e quantidade do que está na lista, como vieram da API (a fatura toda ou só um cartão). */
  protected readonly total = computed(() => {
    const b = this.current();
    const n = b?.numbers.find((x) => this.numberKey(x.cardNumberId) === this.number());
    return n ? { cents: n.totalCents, count: n.count } : { cents: b?.invoice?.totalCents ?? 0, count: counted(b) };
  });

  /** O que o total do banco tem a mais que as contas; só aparece com a fatura inteira na lista. */
  protected readonly adjustment = computed(() => this.number() === ALL ? this.current()?.invoice?.bankAdjustmentCents ?? 0 : 0);

  protected numberKey(id: string | null | undefined): string { return id ?? NO_NUMBER; }

  protected async load(month: string | undefined) {
    const request = ++this.requests;
    try {
      const data = await this.api.invoiceMonth(month);
      if (request !== this.requests) return;
      this.data.set(data);
      this.month.set(data.month);
      this.error.set('');
      // o cartão filtrado pode não ter compra na fatura que chegou
      if (!this.current()?.numbers.some((n) => this.numberKey(n.cardNumberId) === this.number())) this.number.set(ALL);
    } catch (e) {
      if (request === this.requests) this.error.set(errorMessage(e));
    }
  }

  protected go(step: number) { return this.load(addMonths(this.month()!, step)); }

  protected select(b: BankInvoice) {
    this.chosen.set({ key: b.key, cardId: b.card.id });
    this.number.set(ALL);
  }
  protected toggle(b: BankInvoice) {
    if (b === this.current()) this.chosen.set(null);
    else this.select(b);
  }

  protected pay(i: Invoice) { return this.run(() => this.api.payInvoice(i.id, {}), 'Fatura paga'); }
  protected unpay(i: Invoice) { return this.run(() => this.api.unpayInvoice(i.id), 'Pagamento desfeito'); }

  private async run(call: () => Promise<unknown>, done: string) {
    // a fatura continua aberta na tela depois de paga
    const b = this.current();
    if (b) this.chosen.set({ key: b.key, cardId: b.card.id });
    this.busy.set(true);
    try {
      await call();
      await this.store.reload();
      this.dialogs.notify(done);
    } catch (e) {
      this.dialogs.notify(errorMessage(e), true);
    } finally {
      this.busy.set(false);
    }
  }

  /** Assinatura abre a assinatura (editar ou encerrar); o resto abre o lançamento (editar ou excluir). */
  protected open(m: Movement) {
    const sub = m.recurrenceId ? this.store.recurrenceById().get(m.recurrenceId) : undefined;
    if (sub?.active && m.cardId) this.subEditing.set({ cardId: m.cardId, sub });
    else this.dialogs.editMovement(m);
  }

  protected title(m: Movement): string {
    const text = m.description || 'Compra';
    // sem o número da parcela no lançamento, o "(3/10)" da descrição é o único lugar que o mostra
    return m.installmentNumber ? text.replace(/\s*\(\d+\/\d+\)$/, '') : text;
  }
  protected signed(m: Movement): number { return m.kind === 'INCOME' ? -m.amountCents : m.amountCents; }
  protected kind(m: Movement, short = false): string {
    if (m.installmentNumber) return `parcela ${m.installmentNumber}${short ? '/' : ' de '}${m.installmentsCount}`;
    if (m.kind === 'INCOME') return 'estorno';
    return m.recurrenceId ? 'assinatura' : 'compra';
  }
  protected icon(m: Movement): { css: string; sign: string } {
    if (m.installmentNumber) return { css: 'diario', sign: '÷' };
    if (m.kind === 'INCOME') return { css: 'entrada', sign: '+' };
    return m.recurrenceId ? { css: 'cartao', sign: '↻' } : { css: 'saida', sign: '−' };
  }
  protected digits(b: BankInvoice, m: Movement, dots: string, before = ''): string {
    const n = b.numbers.find((x) => x.cardNumberId && x.cardNumberId === m.cardNumberId);
    return n ? `${before}${dots} ${n.lastDigits}` : '';
  }
  protected count(n: number): string { return `${n} ${n === 1 ? 'conta' : 'contas'}`; }
  protected due(b: BankInvoice): string { return b.invoice ? 'vence ' + dayMonthSpace(b.invoice.dueDate) : 'nenhuma conta no mês'; }
  protected summary(b: BankInvoice): string { return this.due(b) + (b.invoice ? ' · ' + this.count(counted(b)) : ''); }
  protected status(i: Invoice): string { return i.status === 'PAID' ? 'Paga' : i.status === 'CLOSED' ? 'Fechada' : 'Aberta'; }
  protected closing(i: Invoice): string {
    return `${i.closingDate < this.store.todayIso() ? 'fechou' : 'fecha'} ${dayMonthSpace(i.closingDate)}`;
  }
  protected dueIn(i: Invoice): string {
    if (i.status === 'PAID') return '';
    const days = Math.round((Date.parse(i.dueDate) - Date.parse(this.store.todayIso())) / 86_400_000);
    if (days === 0) return ' · vence hoje';
    const n = Math.abs(days);
    return ` · ${days < 0 ? 'venceu há' : 'vence em'} ${n} ${n === 1 ? 'dia' : 'dias'}`;
  }
  protected usedPercent(c: Card): number {
    return c.limitCents ? Math.max(0, Math.min(100, 100 - (c.availableLimitCents / c.limitCents) * 100)) : 0;
  }
}

/** Quantas contas somam no total. */
function counted(b: BankInvoice | undefined): number { return b?.movements.filter((m) => !m.outsideBank).length ?? 0; }

/** Todos os cartões da fatura, mesmo sem compra no mês, e por último as compras sem cartão informado. */
function allNumbers(card: Card, { numbers, movements }: Pick<BankInvoice, 'numbers' | 'movements'>): NumberTotal[] {
  if (!movements.length) return [];
  const own = card.numbers.map((n) => numbers.find((x) => x.cardNumberId === n.id)
    ?? { cardNumberId: n.id, lastDigits: n.lastDigits, totalCents: 0, count: 0 });
  return [...own, ...numbers.filter((x) => !own.includes(x))];
}

function pickColor(card: Card): { color: string; soft: string } {
  const { color, soft } = bankColor(card);
  return { color, soft };
}
