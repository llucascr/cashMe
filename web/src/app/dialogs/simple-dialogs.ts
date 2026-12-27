import { Component, OnInit, OutputEmitterRef, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { BANK_NAMES, bankKey, bankLabel, cardOptions, invoiceName, knownBank } from '../bank';
import { money, monthName, parseCents, dayMonthSpace } from '../fmt';
import { Account, Card, CardColor, Frequency, Invoice, Movement, Recurrence, Tag } from '../models';
import { Store, TAG_PALETTE, tagStyle } from '../store';

abstract class Base {
  protected readonly store = inject(Store);
  protected readonly api = inject(ApiService);
  abstract readonly close: OutputEmitterRef<void>;
  protected readonly error = signal('');
  protected readonly busy = signal(false);

  protected async run(fn: () => Promise<unknown>) {
    this.error.set('');
    this.busy.set(true);
    try {
      await fn();
      await this.store.reload();
      this.close.emit();
    } catch (e) {
      this.error.set(errorMessage(e).replace(/^Error: /, ''));
    } finally {
      this.busy.set(false);
    }
  }
}

/** "Nova tag · diálogo (web)" do Figma. */
@Component({
  selector: 'app-tag-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ tag() ? 'Editar tag' : 'Nova tag' }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <label class="campo"><span>Nome</span><input [(ngModel)]="name" name="name" maxlength="40" autofocus /></label>
        <div class="campo" style="gap:8px">
          <span>Cor</span>
          <div class="cores">
            @for (p of palette; track p.color) {
              <button type="button" [style.background]="p.color" [class.ativo]="color === p.color" [attr.aria-label]="p.name" (click)="color = p.color"></button>
            }
          </div>
        </div>
        <div style="display:flex;gap:8px;align-items:center">
          <span class="rotulo-campo">Prévia</span>
          <span class="tag" [style.color]="style(color).color" [style.background]="style(color).background">
            <span class="h">#</span><span class="n">{{ name.trim() || 'nome' }}</span>
          </span>
        </div>
        <div class="acoes">
          @if (tag(); as t) { <button type="button" class="btn perigo" (click)="remove(t)" [disabled]="busy()">Excluir</button><span class="spacer"></span> }
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          <button type="submit" class="btn primario" [disabled]="busy() || !name.trim()">{{ tag() ? 'Salvar' : 'Criar tag' }}</button>
        </div>
      </form>
    </div>
  `,
})
export class TagDialog extends Base implements OnInit {
  readonly close = output<void>();
  readonly tag = input<Tag | null>(null);
  protected readonly palette = TAG_PALETTE;
  protected style = tagStyle;
  name = '';
  color = TAG_PALETTE[3].color;

  ngOnInit() {
    const t = this.tag();
    if (t) { this.name = t.name; this.color = t.color.toUpperCase(); }
  }
  save() { return this.run(() => this.api.saveTag({ name: this.name.trim(), color: this.color }, this.tag()?.id)); }
  remove(t: Tag) {
    if (!confirm(`Excluir a tag #${t.name}? Ela sai de todos os lançamentos.`)) return;
    return this.run(() => this.api.deleteTag(t.id));
  }
}

/** Nova fatura / editar fatura: o banco, os cartões que caem nela, limite e datas. Um banco só tem uma fatura. */
@Component({
  selector: 'app-card-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo largo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ card() ? 'Editar fatura' : 'Nova fatura' }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <label class="campo"><span>Banco</span>
          <input [ngModel]="bank()" (ngModelChange)="bank.set($event)" name="bank" maxlength="40" list="bancos" placeholder="Nubank" autocomplete="off" autofocus />
          <datalist id="bancos">@for (b of banks; track b) { <option [value]="b"></option> }</datalist>
        </label>

        @if (same(); as other) {
          <div class="ja-existe">
            @if (card()) {
              <b>Já existe uma fatura {{ other.bank }}.</b>
              <span>Juntando as duas, os cartões, as compras ainda não pagas e as assinaturas daqui passam para ela, com fechamento
                no dia {{ other.closingDay }} e vencimento no dia {{ other.dueDay }}. As faturas já pagas ficam como estão. Não dá para desfazer.</span>
            } @else {
              <b>Já existe uma fatura {{ other.bank }}.</b><span>Abra essa fatura em “Editar fatura” e adicione o cartão nela.</span>
            }
          </div>
        } @else {
          <div class="campo">
            <span>Cartões desta fatura (4 últimos números)</span>
            @for (n of numbers; track n; let i = $index) {
              <div class="numero">
                <input [(ngModel)]="n.lastDigits" [name]="'n' + i" maxlength="4" inputmode="numeric" placeholder="1234" [attr.aria-label]="'Final do cartão ' + (i + 1)" />
                <label><input type="checkbox" [(ngModel)]="n.virtual" [name]="'v' + i" /> virtual</label>
                <span class="spacer"></span>
                <button type="button" class="link suave" (click)="removeNumber(i)" [attr.aria-label]="'Tirar o cartão ' + (n.lastDigits || i + 1)">Tirar</button>
              </div>
            }
            <button type="button" class="link adicionar" (click)="numbers.push({ id: null, lastDigits: '', virtual: false })">+ Adicionar cartão</button>
          </div>
          <div class="linha-campos">
            <label class="campo"><span>Limite (R$)</span><input [(ngModel)]="limit" name="limit" inputmode="decimal" /></label>
            <label class="campo"><span>Fecha dia</span><input type="number" min="1" max="31" [(ngModel)]="closingDay" name="closing" /></label>
            <label class="campo"><span>Vence dia</span><input type="number" min="1" max="31" [(ngModel)]="dueDay" name="due" /></label>
          </div>
          <label class="campo"><span>Paga pela conta</span>
            <select [(ngModel)]="paymentAccountId" name="acc">
              @for (a of accounts(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
            </select>
          </label>
          @if (bank().trim() && !known()) {
            <div class="campo" style="gap:8px">
              <span>Cor</span>
              <div class="cores">
                @for (c of colors; track c.v) {
                  <button type="button" [style.background]="c.css" [class.ativo]="color === c.v" [attr.aria-label]="c.l" (click)="color = c.v"></button>
                }
              </div>
            </div>
          }
        }
        <div class="acoes">
          @if (card(); as c) { <button type="button" class="btn perigo" (click)="archive(c)" [disabled]="busy()">Arquivar</button><span class="spacer"></span> }
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          @if (same(); as other) {
            @if (card(); as c) { <button type="button" class="btn primario" (click)="merge(c, other)" [disabled]="busy()">Juntar as duas</button> }
          } @else {
            <button type="submit" class="btn primario" [disabled]="busy()">{{ card() ? 'Salvar' : 'Criar fatura' }}</button>
          }
        </div>
      </form>
    </div>
  `,
  styles: `
    .numero { display: flex; align-items: center; gap: 14px; }
    .numero > input { width: 110px; }
    .numero label { display: flex; align-items: center; gap: 6px; font-size: 13px; }
    .numero label input { width: auto; }
    .adicionar { align-self: flex-start; padding: 4px 0; }
    .ja-existe { display: flex; flex-direction: column; gap: 4px; padding: 12px 14px; border-radius: 10px; background: var(--diarios-suave); font-size: 13px; line-height: 1.5; }
    .ja-existe b { font-weight: 600; }
  `,
})
export class CardDialog extends Base implements OnInit {
  readonly close = output<void>();
  readonly card = input<Card | null>(null);
  protected readonly accounts = computed(() => this.store.accounts().filter((a) => !a.archived && a.type !== 'RESERVE'));
  protected readonly colors: { v: CardColor; l: string; css: string }[] = [
    { v: 'VIOLET', l: 'Violeta', css: 'var(--cartao-violeta)' },
    { v: 'GREEN', l: 'Verde', css: 'var(--cartao-verde)' },
    { v: 'GRAPHITE', l: 'Grafite', css: 'var(--cartao-grafite)' },
  ];
  protected readonly banks = BANK_NAMES;
  protected readonly bank = signal('');
  protected readonly known = computed(() => knownBank(this.bank()));
  /** Outra fatura ativa do mesmo banco: em vez de salvar, oferece juntar as duas. */
  protected readonly same = computed(() => {
    const key = bankKey(this.bank());
    return key ? this.store.cards().find((c) => !c.archived && c.id !== this.card()?.id && bankKey(c.bank) === key) : undefined;
  });
  numbers: { id: string | null; lastDigits: string; virtual: boolean }[] = [];
  limit = '';
  closingDay = 1;
  dueDay = 10;
  paymentAccountId = '';
  color: CardColor = 'VIOLET';

  ngOnInit() {
    const c = this.card();
    this.paymentAccountId = c?.paymentAccountId ?? this.accounts()[0]?.id ?? '';
    if (!c) {
      this.numbers.push({ id: null, lastDigits: '', virtual: false });
      return;
    }
    // cadastro antigo com o nome do banco no apelido ("Nubank") já vem preenchido
    this.bank.set(c.bank ?? (knownBank(c.name) ? c.name : ''));
    this.numbers = c.numbers.map((n) => ({ ...n }));
    Object.assign(this, {
      limit: (c.limitCents / 100).toFixed(2).replace('.', ','), closingDay: c.closingDay, dueDay: c.dueDay, color: c.color,
    });
  }

  removeNumber(i: number) {
    const n = this.numbers[i];
    if (n.id && !confirm(`Tirar o cartão ${n.lastDigits} desta fatura?\n\nAs compras dele continuam na fatura, sem o número do cartão.`)) return;
    this.numbers.splice(i, 1);
  }

  save() {
    if (this.same()) return;
    return this.run(async () => {
      const bank = bankLabel(this.bank());
      if (!bank) throw new Error('Informe o banco da fatura');
      const numbers = this.numbers.filter((n) => n.id || n.lastDigits.trim());
      if (numbers.some((n) => !/^\d{4}$/.test(n.lastDigits))) throw new Error('O final do cartão tem 4 números');
      const first = numbers[0];
      await this.api.saveCard({
        name: bank, bank, numbers, limitCents: parseCents(this.limit) || 0, closingDay: this.closingDay, dueDay: this.dueDay,
        paymentAccountId: this.paymentAccountId, archived: false, lastDigits: first?.lastDigits ?? null, color: this.color, virtual: !!first?.virtual,
      }, this.card()?.id);
    });
  }

  merge(source: Card, target: Card) {
    if (!confirm(`Juntar esta fatura à fatura ${target.bank}?\n\nNão dá para desfazer.`)) return;
    return this.run(() => this.api.mergeCard(source.id, target.id));
  }

  archive(c: Card) { return this.run(() => this.api.archiveCard(c.id)); }
}

/** Destino de economia (conta do tipo reserva) com meta opcional. */
@Component({
  selector: 'app-reserve-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ account() ? 'Editar destino' : 'Novo destino' }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <label class="campo"><span>Nome</span><input [(ngModel)]="name" name="name" placeholder="Reserva de emergência" /></label>
        <label class="campo"><span>Descrição</span><input [(ngModel)]="description" name="desc" placeholder="Poupança · rende 100% do CDI" /></label>
        <div class="linha-campos">
          <label class="campo"><span>Já tem (R$)</span><input [(ngModel)]="initial" name="initial" inputmode="decimal" /></label>
          <label class="campo"><span>Meta (R$, opcional)</span><input [(ngModel)]="goal" name="goal" inputmode="decimal" /></label>
        </div>
        <div class="acoes">
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          <button type="submit" class="btn primario" [disabled]="busy() || !name.trim()">Salvar</button>
        </div>
      </form>
    </div>
  `,
})
export class ReserveDialog extends Base implements OnInit {
  readonly close = output<void>();
  readonly account = input<Account | null>(null);
  name = '';
  description = '';
  initial = '';
  goal = '';

  ngOnInit() {
    const a = this.account();
    if (!a) return;
    this.name = a.name;
    this.description = a.description ?? '';
    this.initial = (a.initialBalanceCents / 100).toFixed(2).replace('.', ',');
    this.goal = a.goalCents ? (a.goalCents / 100).toFixed(2).replace('.', ',') : '';
  }
  save() {
    const a = this.account();
    return this.run(() => this.api.saveAccount({
      name: this.name.trim(), type: 'RESERVE', initialBalanceCents: parseCents(this.initial) || 0,
      initialBalanceDate: a?.initialBalanceDate, archived: false, goalCents: this.goal ? parseCents(this.goal) : null,
      description: this.description.trim() || null,
    }, a?.id));
  }
}

/** Fatura completa de um cartão, com pagar / desfazer pagamento. */
@Component({
  selector: 'app-invoice-dialog',
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <div class="dialogo largo" (click)="$event.stopPropagation()">
        <div class="topo">
          <h2>Fatura {{ name() }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <div class="segmento" style="overflow-x:auto">
          @for (i of invoices(); track i.id) {
            <button type="button" [class.ativo]="i.id === selected()?.id" (click)="select(i)">{{ label(i) }}</button>
          }
        </div>
        @if (selected(); as inv) {
          <div style="display:flex;align-items:flex-end">
            <div>
              <p class="suave" style="font-size:12px;font-weight:500">Fatura de {{ monthName(inv.referenceMonth) }}</p>
              <p class="mono" style="font-size:20px;font-weight:600">{{ money(inv.totalCents) }}</p>
            </div>
            <span class="spacer"></span>
            <p class="suave" style="font-size:12px;text-align:right">fecha {{ day(inv.closingDate) }}<br /><b style="color:var(--texto);font-weight:500">vence {{ day(inv.dueDate) }}</b></p>
          </div>
          <div class="painel" style="max-height:320px;overflow:auto">
            @for (m of items(); track m.id) {
              <div class="lanc" style="cursor:default;height:48px">
                <div class="data"><span class="d">{{ m.occurredOn.slice(8, 10) }}</span></div>
                <div class="texto"><span class="t">{{ m.description || 'Compra' }}{{ m.installmentNumber ? ' · parcela ' + m.installmentNumber + ' de ' + m.installmentsCount : '' }}</span></div>
                <div class="valor">{{ money(-m.amountCents) }}</div>
                <button type="button" class="btn perigo" style="padding:4px 8px" (click)="removeItem(m)" [disabled]="busy()"
                  [attr.aria-label]="'Excluir ' + (m.description || 'compra')" [title]="m.installmentGroupId ? 'Excluir a compra parcelada inteira' : 'Excluir esta compra'">Excluir</button>
              </div>
            } @empty { <div class="vazio-lista">Nenhuma compra nesta fatura</div> }
          </div>
          <div class="acoes">
            <span class="suave" style="font-size:13px">{{ inv.status === 'PAID' ? 'Paga' : inv.status === 'CLOSED' ? 'Fechada' : 'Aberta' }}</span>
            <span class="spacer"></span>
            @if (inv.status === 'PAID') {
              <button class="btn secundario" (click)="unpay(inv)" [disabled]="busy()">Desfazer pagamento</button>
            } @else if (inv.totalCents > 0) {
              <button class="btn primario" (click)="pay(inv)" [disabled]="busy()">Pagar fatura</button>
            }
          </div>
        }
      </div>
    </div>
  `,
})
export class InvoiceDialog extends Base implements OnInit {
  readonly close = output<void>();
  readonly cardId = input.required<string>();
  /** Fatura que abre selecionada; sem ela, a do mês atual. */
  readonly invoiceId = input<string | undefined>(undefined);
  protected readonly card = computed(() => this.store.cardById().get(this.cardId()));
  protected readonly name = computed(() => invoiceName(this.card()));
  protected readonly invoices = computed(() => this.store.invoices().filter((i) => i.cardId === this.cardId()));
  protected readonly selected = signal<Invoice | null>(null);
  protected readonly items = signal<Movement[]>([]);
  protected money = money;
  protected monthName = monthName;
  protected day = dayMonthSpace;

  ngOnInit() {
    const current = this.store.currentMonth();
    const list = this.invoices();
    const inv = list.find((i) => i.id === this.invoiceId()) ?? list.find((i) => i.referenceMonth === current) ?? list.find((i) => i.status !== 'PAID') ?? list[list.length - 1];
    if (inv) this.select(inv);
  }
  label(i: Invoice) {
    const m = monthName(i.referenceMonth).slice(0, 3);
    return i.referenceMonth.slice(0, 4) === this.store.currentMonth().slice(0, 4) ? m : `${m}/${i.referenceMonth.slice(2, 4)}`;
  }
  async select(i: Invoice) {
    this.selected.set(i);
    this.items.set(await this.api.invoiceMovements(i.id));
  }
  pay(i: Invoice) { return this.run(() => this.api.payInvoice(i.id, {})); }
  unpay(i: Invoice) { return this.run(() => this.api.unpayInvoice(i.id)); }

  /** Exclui a compra da fatura; se for parcelada, apaga todas as parcelas. A fatura continua aberta. */
  async removeItem(m: Movement) {
    const name = (m.description || 'Compra').replace(/\s*\(\d+\/\d+\)$/, '');
    const msg = m.installmentGroupId
      ? `Excluir a compra parcelada "${name}"?\n\nTodas as ${m.installmentsCount ?? ''} parcelas dela serão apagadas das faturas. Não dá para desfazer.`
      : `Excluir "${name}" desta fatura? Não dá para desfazer.`;
    if (!confirm(msg)) return;
    this.error.set('');
    this.busy.set(true);
    try {
      await (m.installmentGroupId ? this.api.deleteInstallmentGroup(m.installmentGroupId) : this.api.deleteMovement(m.id));
      await this.store.reload();
      const cur = this.selected();
      const fresh = cur && this.invoices().find((i) => i.id === cur.id);
      if (fresh) await this.select(fresh);
      else this.items.set(this.items().filter((x) => x.id !== m.id));
    } catch (e) {
      this.error.set(errorMessage(e).replace(/^Error: /, ''));
    } finally {
      this.busy.set(false);
    }
  }
}

/**
 * Nova assinatura / editar assinatura, aberto na tela de Faturas: a assinatura já nasce vinculada à fatura
 * (uma recorrência de saída no cartão). A API gera os lançamentos previstos dela nas próximas faturas.
 */
@Component({
  selector: 'app-subscription-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo largo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ subscription() ? 'Editar assinatura' : 'Nova assinatura' }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <p class="cartao-alvo">na fatura <b>{{ cardName() }}</b></p>

        <input class="valor-grande" [(ngModel)]="amount" name="amount" placeholder="R$ 0,00" inputmode="decimal" autofocus />

        <label class="campo"><span>Nome</span><input [(ngModel)]="name" name="name" maxlength="120" placeholder="Netflix" /></label>

        @if (options().length > 1) {
          <label class="campo"><span>Cartão</span>
            <select [(ngModel)]="number" name="number">
              @for (o of options(); track o.value) { <option [value]="o.value">{{ o.label }}</option> }
            </select>
          </label>
        }

        <div class="campo">
          <span>Cobrança</span>
          <div class="segmento frequencias" role="radiogroup" aria-label="Frequência">
            @for (f of frequencies; track f.v) {
              <button type="button" role="radio" [attr.aria-checked]="frequency === f.v" [class.ativo]="frequency === f.v" (click)="frequency = f.v">{{ f.l }}</button>
            }
          </div>
        </div>

        <div class="linha-campos">
          <label class="campo"><span>Primeira cobrança</span>
            <input type="date" [(ngModel)]="startDate" name="startDate" required />
          </label>
          <label class="campo"><span>Termina em (opcional)</span><input type="date" [(ngModel)]="endDate" name="endDate" /></label>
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

        <p class="nota">
          {{ subscription()
            ? 'A mudança vale de hoje em diante: as cobranças previstas a partir de hoje são refeitas. O que já passou fica como está.'
            : 'As cobranças entram como previstas nesta fatura pelos próximos 12 meses.' }}
        </p>

        <div class="acoes">
          @if (subscription(); as s) {
            <button type="button" class="btn perigo" (click)="end(s)" [disabled]="busy()">Encerrar</button><span class="spacer"></span>
          }
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          <button type="submit" class="btn primario" [disabled]="busy()">{{ subscription() ? 'Salvar' : 'Adicionar' }}</button>
        </div>
      </form>
    </div>
  `,
  styles: `
    .cartao-alvo { margin: -6px 0 0; font-size: 13px; color: var(--texto-suave); }
    .cartao-alvo b { color: var(--texto); font-weight: 600; }
    .frequencias { justify-content: stretch; padding: 4px; background: var(--superficie-sutil); border: 0; }
    .frequencias button { flex: 1; padding: 8px 6px; border-radius: 8px; font-size: 14px; }
    .frequencias button.ativo { background: var(--marca); color: #fff; font-weight: 600; }
    .nota { margin: 0; font-size: 12px; color: var(--texto-suave); }
  `,
})
export class SubscriptionDialog extends Base implements OnInit {
  readonly close = output<void>();
  readonly cardId = input.required<string>();
  readonly subscription = input<Recurrence | null>(null);
  protected readonly cardName = computed(() => invoiceName(this.card()));
  protected readonly card = computed(() => this.store.cardById().get(this.cardId()));
  protected readonly options = computed(() => { const c = this.card(); return c?.numbers.length ? cardOptions([c]) : []; });
  protected readonly frequencies: { v: Frequency; l: string }[] = [
    { v: 'MONTHLY', l: 'Mensal' }, { v: 'YEARLY', l: 'Anual' }, { v: 'WEEKLY', l: 'Semanal' },
  ];
  protected readonly tagIds = signal<string[]>([]);
  protected style = tagStyle;
  amount = '';
  name = '';
  frequency: Frequency = 'MONTHLY';
  startDate = '';
  endDate = '';
  number = '';
  private interval = 1;

  ngOnInit() {
    const n = this.subscription()?.cardNumberId;
    this.number = (this.options().find((o) => o.value.endsWith(':' + n)) ?? this.options()[0])?.value ?? '';
    this.startDate = this.store.todayIso();
    const s = this.subscription();
    if (!s) return;
    this.amount = (s.amountCents / 100).toFixed(2).replace('.', ',');
    this.name = s.description;
    this.frequency = s.frequency;
    this.interval = s.intervalCount;
    this.startDate = s.startDate;
    this.endDate = s.endDate ?? '';
    this.tagIds.set([...s.tagIds]);
  }

  toggleTag(id: string) {
    this.tagIds.update((ids) => (ids.includes(id) ? ids.filter((x) => x !== id) : [...ids, id]));
  }

  save() {
    return this.run(async () => {
      const cents = parseCents(this.amount);
      if (!cents || cents <= 0 || Number.isNaN(cents)) throw new Error('Informe um valor maior que zero');
      if (!this.name.trim()) throw new Error('Dê um nome para a assinatura');
      if (!this.startDate) throw new Error('Escolha a data da primeira cobrança');
      if (this.endDate && this.endDate < this.startDate) throw new Error('A data final é anterior à inicial');
      await this.api.saveRecurrence({
        kind: 'EXPENSE', amountCents: cents, description: this.name.trim(), accountId: null, cardId: this.cardId(),
        cardNumberId: this.number.split(':')[2] || null,
        destinationAccountId: null, frequency: this.frequency, intervalCount: this.interval,
        startDate: this.startDate, endDate: this.endDate || null, tagIds: this.tagIds(),
      }, this.subscription()?.id);
    });
  }

  end(s: Recurrence) {
    if (!confirm(`Encerrar a assinatura "${s.description}"?\n\nOs lançamentos previstos dela daqui para frente serão apagados.`)) return;
    return this.run(() => this.api.deleteRecurrence(s.id));
  }
}
