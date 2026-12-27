import { Injectable, computed, inject, signal } from '@angular/core';
import { ApiService } from './api.service';
import { invoiceName } from './bank';
import { Account, Card, Invoice, Movement, MovementRequest, Projection, Recurrence, Tag, Today } from './models';

/** Categorias da tela de Saldos (e cores do design). */
export type Category = 'entrada' | 'saida' | 'diario' | 'economia' | 'cartao' | 'neutro';

/** Item exibido nas listas: um lançamento ou uma fatura ainda não paga (que vira saída no vencimento). */
export interface Entry {
  key: string;
  date: string;
  movement: Movement | null;
  invoice: Invoice | null;
  category: Category;
  /** valor com sinal, do ponto de vista do saldo (entrada +, saída −) */
  signedCents: number;
  planned: boolean;
  title: string;
  subtitle: string;
  tagIds: string[];
}

/** Uma gravação de lançamentos com atualização otimista (ver Store.mutate). */
export interface MovementChange<T> {
  /** lançamentos que somem da tela (apagados, ou a versão antiga dos editados) */
  remove?: Movement[];
  /** como os lançamentos novos ou editados devem aparecer já (ver Store.draft) */
  add?: Movement[];
  /** a chamada à API */
  write: () => Promise<T>;
  /** o que a API devolveu, no lugar dos rascunhos de `add` */
  confirmed?: (result: T) => Movement[];
  /** recarga extra da tela, feita junto com a conferência (ex.: projeção do período em Saldos) */
  refresh?: () => Promise<unknown>;
}

/** Diferença no saldo projetado, a partir de `date`, que a API ainda não confirmou. */
export interface PendingShift { date: string; cents: number; }

/**
 * Carrega de uma vez os dados do usuário (são poucos) e deixa as telas calcularem o que precisam.
 * Gravações de lançamentos passam por mutate() (a tela muda na hora); as demais chamam reload().
 */
@Injectable({ providedIn: 'root' })
export class Store {
  private readonly api = inject(ApiService);

  readonly loaded = signal(false);
  readonly error = signal('');
  readonly accounts = signal<Account[]>([]);
  readonly cards = signal<Card[]>([]);
  readonly tags = signal<Tag[]>([]);
  readonly recurrences = signal<Recurrence[]>([]);
  readonly movements = signal<Movement[]>([]);
  readonly invoices = signal<Invoice[]>([]);
  readonly today = signal<Today | null>(null);
  readonly projection = signal<Projection | null>(null);
  readonly savingsGoal = signal(0);
  /** Ajustes de saldo das gravações em andamento; somam ao saldo projetado até a API confirmar. */
  readonly pendingShifts = signal<PendingShift[]>([]);

  readonly todayIso = computed(() => this.today()?.today ?? new Date().toISOString().slice(0, 10));
  readonly currentMonth = computed(() => this.todayIso().slice(0, 7));
  readonly accountById = computed(() => new Map(this.accounts().map((a) => [a.id, a])));
  readonly cardById = computed(() => new Map(this.cards().map((c) => [c.id, c])));
  readonly tagById = computed(() => new Map(this.tags().map((t) => [t.id, t])));
  readonly invoiceById = computed(() => new Map(this.invoices().map((i) => [i.id, i])));
  readonly recurrenceById = computed(() => new Map(this.recurrences().map((r) => [r.id, r])));
  readonly reserveIds = computed(() => new Set(this.accounts().filter((a) => a.type === 'RESERVE').map((a) => a.id)));

  private loading: Promise<void> | null = null;

  /** Carrega na primeira vez; as telas chamam ao abrir. */
  ensure(): Promise<void> {
    if (this.loaded()) return Promise.resolve();
    return this.reload();
  }

  reload(): Promise<void> {
    if (this.loading) return this.loading;
    this.loading = this.fetch().finally(() => (this.loading = null));
    return this.loading;
  }

  private async fetch() {
    try {
      // tudo em paralelo: com a API longe (Brasil → EUA), cada rodada de chamadas custa ~150 ms
      const [accounts, cards, tags, recurrences, movements, today, projection, invoices] = await Promise.all([
        this.api.accounts(), this.api.cards(), this.api.tags(), this.api.recurrences(), this.api.movements({}),
        this.api.today(), this.api.projection(), this.api.allInvoices(),
      ]);
      this.accounts.set(accounts);
      this.cards.set(cards);
      this.tags.set(tags);
      this.recurrences.set(recurrences);
      this.movements.set(movements);
      this.invoices.set(invoices);
      this.today.set(today);
      this.projection.set(projection);
      this.savingsGoal.set(today.savingsGoalCents);
      this.error.set('');
      this.loaded.set(true);
    } catch (e) {
      this.error.set('Não consegui carregar os dados da API.');
      throw e;
    }
  }

  /**
   * Grava lançamentos sem fazer a tela esperar a rede: a mudança aparece na hora (lista e saldo projetado),
   * a API grava em segundo plano e depois uma conferência leve (sync) traz os números oficiais.
   * Se a gravação falhar, a mudança é desfeita e o erro é repassado.
   * A parte otimista acontece antes do primeiro await: quem chama já vê a tela nova logo após chamar.
   */
  async mutate<T>(change: MovementChange<T>): Promise<T> {
    const removed = change.remove ?? [];
    const drafts = change.add ?? [];
    const shifts: PendingShift[] = [
      ...removed.map((m) => ({ date: m.occurredOn, cents: -this.balanceEffect(this.toEntry(m)) })),
      ...drafts.map((m) => ({ date: m.occurredOn, cents: this.balanceEffect(this.toEntry(m)) })),
    ].filter((x) => x.cents !== 0);
    const removedIds = new Set(removed.map((m) => m.id));
    const draftIds = new Set(drafts.map((m) => m.id));
    this.movements.update((ms) => [...ms.filter((m) => !removedIds.has(m.id) && !draftIds.has(m.id)), ...drafts]);
    this.pendingShifts.update((p) => [...p, ...shifts]);
    const dropShifts = () => this.pendingShifts.update((p) => p.filter((x) => !shifts.includes(x)));

    let result: T;
    try {
      result = await change.write();
    } catch (e) {
      this.movements.update((ms) => [...ms.filter((m) => !draftIds.has(m.id) && !removedIds.has(m.id)), ...removed]);
      dropShifts();
      throw e;
    }
    const real = change.confirmed ? change.confirmed(result) : drafts;
    const realIds = new Set(real.map((m) => m.id));
    this.movements.update((ms) => [...ms.filter((m) => !draftIds.has(m.id) && !realIds.has(m.id)), ...real]);
    try {
      await Promise.all([this.sync(), change.refresh?.()]);
    } catch {
      // a gravação deu certo; se a conferência falhar, o próximo carregamento acerta os números
    } finally {
      dropShifts();
    }
    return result;
  }

  /** Conferência leve depois de gravar lançamentos: só o que eles mudam (saldos, faturas e limites). */
  async sync(): Promise<void> {
    const [accounts, cards, invoices, today, projection] = await Promise.all([
      this.api.accounts(), this.api.cards(), this.api.allInvoices(), this.api.today(), this.api.projection(),
    ]);
    this.accounts.set(accounts);
    this.cards.set(cards);
    this.invoices.set(invoices);
    this.today.set(today);
    this.projection.set(projection);
    this.savingsGoal.set(today.savingsGoalCents);
  }

  /** Rascunho de um lançamento novo (ou da versão editada de `base`) para mostrar antes da API responder. */
  draft(req: MovementRequest, base?: Movement): Movement {
    return {
      id: base?.id ?? 'tmp-' + Math.random().toString(36).slice(2),
      kind: req.kind,
      status: req.status ?? base?.status ?? (req.occurredOn > this.todayIso() ? 'PLANNED' : 'DONE'),
      amountCents: req.amountCents,
      occurredOn: req.occurredOn,
      description: req.description ?? null,
      accountId: req.accountId ?? null,
      cardId: req.cardId ?? null,
      invoiceId: base && base.cardId === (req.cardId ?? null) && base.occurredOn === req.occurredOn ? base.invoiceId : null,
      destinationAccountId: req.destinationAccountId ?? null,
      paidInvoiceId: base?.paidInvoiceId ?? null,
      recurrenceId: base?.recurrenceId ?? null,
      installmentGroupId: base?.installmentGroupId ?? null,
      installmentNumber: base?.installmentNumber ?? null,
      installmentsCount: base?.installmentsCount ?? null,
      tagIds: req.tagIds ?? base?.tagIds ?? [],
      chargedCardId: req.cardId || !req.accountId || req.kind !== 'EXPENSE' ? null : req.chargedCardId ?? base?.chargedCardId ?? null,
      cardNumberId: req.cardId ? req.cardNumberId ?? (base?.cardId === req.cardId ? base.cardNumberId : null) ?? null : null,
    };
  }

  /** Rascunho ainda não confirmado pela API (não dá para editar nem apagar até chegar o id de verdade). */
  isDraft(m: Movement): boolean {
    return m.id.startsWith('tmp-');
  }

  /** Todos os itens (lançamentos + faturas em aberto), em ordem de data. */
  readonly entries = computed<Entry[]>(() => {
    const out: Entry[] = this.movements().map((m) => this.toEntry(m));
    for (const inv of this.invoices()) {
      if (inv.status === 'PAID' || inv.totalCents <= 0) continue;
      out.push(this.invoiceEntry(inv));
    }
    return out.sort((a, b) => a.date.localeCompare(b.date) || a.title.localeCompare(b.title));
  });

  invoiceEntry(inv: Invoice): Entry {
    const card = this.cardById().get(inv.cardId);
    const account = card ? this.accountById().get(card.paymentAccountId) : undefined;
    return {
      key: 'i:' + inv.id, date: inv.dueDate, movement: null, invoice: inv, category: 'cartao',
      signedCents: -inv.totalCents, planned: true,
      title: `Fatura ${invoiceName(card)}`,
      subtitle: `${account?.name ?? 'Conta'} · fecha dia ${Number(inv.closingDate.slice(8, 10))}`,
      tagIds: [],
    };
  }

  toEntry(m: Movement): Entry {
    const accounts = this.accountById();
    const reserves = this.reserveIds();
    const account = m.accountId ? accounts.get(m.accountId) : undefined;
    const planned = m.status === 'PLANNED';
    let category: Category;
    let signed = m.amountCents;
    let subtitle = account?.name ?? '';
    let title = m.description || (m.kind === 'INCOME' ? 'Entrada' : m.kind === 'EXPENSE' ? 'Saída' : 'Transferência');
    if (m.installmentNumber && m.installmentsCount) {
      title = title.replace(/\s*\(\d+\/\d+\)$/, '') + ` · parcela ${m.installmentNumber} de ${m.installmentsCount}`;
    }

    if (m.cardId) {
      const card = this.cardById().get(m.cardId);
      const inv = m.invoiceId ? this.invoiceById().get(m.invoiceId) : undefined;
      category = 'cartao';
      // estorno abate na fatura
      signed = m.kind === 'INCOME' ? m.amountCents : -m.amountCents;
      subtitle = `${invoiceName(card)}${inv ? ' · fatura de ' + monthAbbr(inv.referenceMonth) : ''}`;
    } else if (m.chargedCardId && m.kind === 'EXPENSE') {
      // compra no cartão cobrada no dia: sai da conta nesta data, mas aparece na coluna do cartão
      const card = this.cardById().get(m.chargedCardId);
      category = 'cartao';
      signed = -m.amountCents;
      subtitle = `${invoiceName(card)} · cobrada no dia`;
    } else if (m.paidInvoiceId) {
      const inv = this.invoiceById().get(m.paidInvoiceId);
      const card = inv ? this.cardById().get(inv.cardId) : undefined;
      category = 'cartao';
      signed = -m.amountCents;
      title = card ? `Fatura ${invoiceName(card)}` : title;
      subtitle = `${account?.name ?? ''} · paga`;
    } else if (m.kind === 'TRANSFER') {
      const dest = m.destinationAccountId ? accounts.get(m.destinationAccountId) : undefined;
      subtitle = `${account?.name ?? ''} → ${dest?.name ?? ''}`;
      const toReserve = !!dest && reserves.has(dest.id);
      const fromReserve = !!account && reserves.has(account.id);
      if (toReserve && !fromReserve) { category = 'economia'; signed = -m.amountCents; }
      else if (fromReserve && !toReserve) { category = 'economia'; signed = m.amountCents; }
      else { category = 'neutro'; signed = 0; }
    } else if (m.kind === 'INCOME') {
      category = 'entrada';
    } else {
      signed = -m.amountCents;
      // diários são os gastos do dia a dia, que saem da carteira; o resto é saída
      category = account?.type === 'WALLET' ? 'diario' : 'saida';
    }
    if (m.recurrenceId && !m.cardId) subtitle += ' · todo mês';
    else if (m.recurrenceId) subtitle = `${invoiceName(this.cardById().get(m.cardId!))} · todo mês`;
    if (account && reserves.has(account.id) && m.kind !== 'TRANSFER') category = 'economia';
    return {
      key: 'm:' + m.id, date: m.occurredOn, movement: m, invoice: null, category, signedCents: signed, planned, title, subtitle,
      tagIds: m.tagIds,
    };
  }

  /** Efeito no saldo projetado (contas fora da reserva) de um item. Compras no cartão não contam; a fatura sim. */
  balanceEffect(e: Entry): number {
    const m = e.movement;
    if (!m) return e.signedCents;
    if (m.cardId) return 0;
    const reserves = this.reserveIds();
    if (m.kind === 'TRANSFER') {
      const from = m.accountId && !reserves.has(m.accountId);
      const to = m.destinationAccountId && !reserves.has(m.destinationAccountId);
      return (to ? m.amountCents : 0) - (from ? m.amountCents : 0);
    }
    if (m.accountId && reserves.has(m.accountId)) return 0;
    return m.kind === 'INCOME' ? m.amountCents : -m.amountCents;
  }
}

function monthAbbr(month: string): string {
  return ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez'][Number(month.slice(5, 7)) - 1];
}

/** Cores de tag: a paleta do design e, para cores livres, um fundo claro calculado. */
export const TAG_PALETTE: { name: string; color: string; soft: string }[] = [
  { name: 'Verde', color: '#1F9D6B', soft: '#E2F2EC' },
  { name: 'Azul', color: '#2F6FDE', soft: '#E4ECFB' },
  { name: 'Roxo', color: '#7A4FD6', soft: '#EEE8FA' },
  { name: 'Laranja', color: '#E0A100', soft: '#FBF3DE' },
  { name: 'Vermelho', color: '#D9533B', soft: '#FAE9E6' },
  { name: 'Cinza', color: '#7A847F', soft: '#EEEFEE' },
];

export function tagStyle(color: string | undefined): { color: string; background: string } {
  const c = (color ?? '#7A847F').toUpperCase();
  const p = TAG_PALETTE.find((x) => x.color === c);
  if (p) return { color: p.color, background: p.soft };
  const n = parseInt(c.slice(1), 16);
  const [r, g, b] = [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  return { color: c, background: `rgba(${r}, ${g}, ${b}, 0.12)` };
}
