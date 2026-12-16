import { Component, computed, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../api.service';
import { addMonths, money, monthName, monthTitle, num, weekdayShort } from '../fmt';
import { Category, Entry, Store } from '../store';
import { Dialogs, TagChip } from '../ui';
import { AvatarMenu, Viewport } from '../mobile';

type Kind = 'todos' | 'entradas' | 'saidas' | 'cartao' | 'economias';
const ICON: Record<Category, string> = { entrada: '+', saida: '−', diario: 'd', economia: 'r', cartao: 'c', neutro: '⇄' };

interface MonthBlock {
  month: string; title: string; pill: string; pillMarca: boolean; open: boolean; count: number;
  income: number; account: number; card: number; future: boolean;
  before: Entry[]; after: Entry[];
}

@Component({
  selector: 'app-lancamentos',
  imports: [FormsModule, NgTemplateOutlet, TagChip, AvatarMenu],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Lançamentos</h1>
          <p class="sub">Tudo que entrou, saiu e ainda vai entrar ou sair, mês a mês</p>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
        <span class="spacer"></span>
        <div class="segmento">
          <button (click)="shift(-1)" aria-label="Mês anterior">‹</button>
          <span class="rotulo">{{ monthName(month()) }} {{ month().slice(0, 4) }}</span>
          <button (click)="shift(1)" aria-label="Próximo mês">›</button>
        </div>
      </div>

      <div class="filtros">
        <label class="campo-busca" style="width:320px">
          <span class="lupa">⌕</span>
          <input [ngModel]="search()" (ngModelChange)="search.set($event)" placeholder="Buscar por descrição ou valor" />
        </label>
        <div class="segmento">
          @for (k of kinds; track k.v) {
            <button [class.ativo]="kind() === k.v" (click)="kind.set(k.v)">{{ k.l }}</button>
          }
        </div>
        <label class="seletor">
          <span>{{ tagLabel() }}</span><span class="seta">⌄</span>
          <select [ngModel]="tag()" (ngModelChange)="tag.set($event)" aria-label="Filtrar por tag">
            <option value="">Tags: todas</option>
            <option value="none">Sem tag</option>
            @for (t of store.tags(); track t.id) { <option [value]="t.id">#{{ t.name }}</option> }
          </select>
        </label>
        <label class="seletor">
          <span>{{ statusLabel() }}</span><span class="seta">⌄</span>
          <select [ngModel]="status()" (ngModelChange)="status.set($event)" aria-label="Filtrar por situação">
            <option value="">Previstos e realizados</option>
            <option value="PLANNED">Só previstos</option>
            <option value="DONE">Só realizados</option>
          </select>
        </label>
        <span class="spacer"></span>
        <span class="suave" style="font-size:12px">Mostrando 3 meses</span>
      </div>

      <div class="conteudo">
        <div class="lista">
          @for (b of blocks(); track b.month) {
            <div class="painel mes">
              <button class="mes-topo" (click)="toggle(b.month)">
                <span class="chev">{{ b.open ? '⌄' : '›' }}</span>
                <span class="nome">{{ b.title }}</span>
                <span class="pilula" [class.marca]="b.pillMarca">{{ b.pill }}</span>
                <span class="suave" style="font-size:12px">{{ b.count }} {{ b.count === 1 ? 'lançamento' : 'lançamentos' }}</span>
                <span class="spacer"></span>
                <span class="tot"><small>{{ b.future ? 'entra' : 'entrou' }}</small><b class="verde">{{ money(b.income, 'always') }}</b></span>
                <span class="tot"><small>{{ b.future ? 'sai da conta' : 'saiu da conta' }}</small><b>{{ money(b.account) }}</b></span>
                @if (b.card) { <span class="tot"><small>no cartão</small><b class="roxo">{{ money(b.card) }}</b></span> }
              </button>
              @if (b.open) {
                <div class="sep-topo"></div>
                @for (e of b.before; track e.key) {
                  <ng-container *ngTemplateOutlet="linha; context: { $implicit: e }" />
                }
                @if (b.after.length && b.month === store.currentMonth()) {
                  <div class="divisor"><span>A PARTIR DE AMANHÃ · PREVISTOS</span><i></i><small>confirme cada um quando acontecer</small></div>
                }
                @for (e of b.after; track e.key) {
                  <ng-container *ngTemplateOutlet="linha; context: { $implicit: e }" />
                }
                @if (!b.before.length && !b.after.length) { <div class="vazio-lista">Nada por aqui com esses filtros</div> }
              }
            </div>
          }
        </div>

        <div class="lateral">
          <div class="painel bloco">
            <p class="titulo">Tags em {{ monthName(month()) }}</p>
            @for (t of tagTotals(); track t.id) {
              <div class="tag-linha">
                <div class="l"><app-tag [id]="t.id" /><span class="spacer"></span><span class="mono" [class.verde]="t.total > 0">{{ num(t.total, 'always') }}</span></div>
                @if (t.total < 0) { <div class="trilho fino"><div [style.width.%]="t.pct"></div></div> }
              </div>
            } @empty { <p class="suave" style="font-size:13px">Nenhum lançamento com tag neste mês</p> }
          </div>
          @if (untagged(); as u) {
            <div class="painel bloco">
              <p class="titulo">Sem tag</p>
              <p class="suave" style="font-size:13px;line-height:1.4">{{ u }}</p>
              <button class="link" style="text-align:left" (click)="tag.set('none')">Adicionar tags ›</button>
            </div>
          }
        </div>
      </div>
    </div>

    <ng-template #linha let-e>
      <button class="lanc" [class.hoje]="e.date === store.todayIso()" (click)="open(e)">
        <span class="data"><span class="d">{{ e.date.slice(8, 10) }}</span><span class="s">{{ e.date === store.todayIso() ? 'hoje' : weekday(e.date) }}</span></span>
        <span [class]="'icone ' + iconClass(e.category)">{{ iconOf(e) }}</span>
        <span class="texto"><span class="t">{{ e.title }}</span><span class="s">{{ e.subtitle }}</span></span>
        <span class="tags">@for (id of e.tagIds; track id) { <app-tag [id]="id" /> }</span>
        @if (e.planned) {
          @if (e.movement && e.date <= store.todayIso()) {
            <span class="previsto confirmar" (click)="confirm(e, $event)">confirmar</span>
          } @else { <span class="previsto">previsto</span> }
        }
        <span class="valor" [class.verde]="e.signedCents > 0" [class.suave]="e.planned && e.signedCents <= 0">
          {{ e.category === 'neutro' ? money(e.movement?.amountCents) : money(e.signedCents, 'always') }}
        </span>
      </button>
    </ng-template>
  `,
  styles: `
    .filtros { display: flex; gap: 12px; align-items: center; }
    .conteudo { display: flex; gap: 20px; align-items: flex-start; }
    .lista { flex: 1 0 0; min-width: 1px; display: flex; flex-direction: column; gap: 16px; }
    .lateral { width: 320px; flex: none; display: flex; flex-direction: column; gap: 16px; }
    .mes-topo { display: flex; align-items: center; gap: 10px; padding: 14px 20px; width: 100%; border: 0; background: none; text-align: left; }
    .mes-topo .chev { font-weight: 500; font-size: 14px; color: var(--texto-suave); width: 8px; }
    .mes-topo .nome { font-weight: 600; font-size: 16px; }
    .tot { display: flex; gap: 6px; align-items: center; white-space: nowrap; }
    .tot small { font-size: 12px; color: var(--texto-suave); }
    .tot b { font-family: var(--num); font-weight: 600; font-size: 13px; }
    .sep-topo { height: 1px; background: var(--borda); }
    .mes > .lanc:last-child { border-bottom: 0; }
    .divisor { display: flex; align-items: center; gap: 10px; padding: 8px 20px; background: var(--superficie-sutil); }
    .divisor span { font-weight: 600; font-size: 11px; color: var(--marca); }
    .divisor i { flex: 1 0 0; height: 1px; background: var(--marca); }
    .divisor small { font-size: 11px; color: var(--texto-suave); }
    .lanc .valor.suave { color: var(--texto-suave); }
    .confirmar { border-color: var(--marca); color: var(--marca); cursor: pointer; }
    .bloco { padding: 16px 20px; display: flex; flex-direction: column; gap: 12px; }
    .bloco .titulo { font-weight: 600; font-size: 14px; }
    .tag-linha { display: flex; flex-direction: column; gap: 6px; }
    .tag-linha .l { display: flex; align-items: center; }
    .tag-linha .mono { font-weight: 500; font-size: 13px; }
    @media (max-width: 760px) {
      /* Busca em largura toda e filtros em pílulas que rolam de lado, como no iOS. */
      .filtros { flex-wrap: wrap; gap: 8px; }
      .filtros > .campo-busca { width: 100% !important; padding: 10px 12px; border-radius: 12px; }
      .filtros > .segmento { width: 100%; padding: 0; gap: 8px; border: 0; background: none; border-radius: 0; }
      .filtros > .segmento button { padding: 6px 12px; border-radius: 16px; border: 1px solid var(--borda); background: var(--superficie);
        font-size: 13px; font-weight: 600; color: var(--texto); }
      .filtros > .segmento button.ativo { background: var(--texto); border-color: var(--texto); color: var(--superficie); }
      .filtros > .seletor { flex: 1 1 0; min-width: 0; padding: 7px 12px; border-radius: 16px; font-weight: 600; }
      .filtros > .seletor > span:first-child { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
      .filtros > .spacer, .filtros > .suave { display: none; }
      .conteudo { flex-direction: column; gap: 14px; }
      .lista { width: 100%; gap: 14px; }
      .lateral { width: 100%; }
      .mes-topo { flex-wrap: wrap; padding: 12px 14px; gap: 6px 8px; }
      .mes-topo .spacer { flex-basis: 100%; height: 0; }
      .mes-topo .chev { width: 10px; }
      .tot { gap: 4px; }
      .divisor { padding: 8px 14px; }
      .divisor small { display: none; }
      .bloco { padding: 14px; }
    }
  `,
})
export class LancamentosPage {
  protected readonly vp = inject(Viewport);
  protected readonly store = inject(Store);
  private readonly dialogs = inject(Dialogs);
  private readonly api = inject(ApiService);

  protected readonly money = money;
  protected readonly num = num;
  protected readonly monthName = monthName;
  protected readonly weekday = weekdayShort;
  protected readonly icon = ICON;
  protected readonly kinds: { v: Kind; l: string }[] = [
    { v: 'todos', l: 'Todos' }, { v: 'entradas', l: 'Entradas' }, { v: 'saidas', l: 'Saídas' }, { v: 'cartao', l: 'Cartão' },
    { v: 'economias', l: 'Economias' },
  ];

  protected readonly offset = signal(0);
  protected readonly month = computed(() => addMonths(this.store.currentMonth(), this.offset()));
  protected readonly search = signal('');
  protected readonly kind = signal<Kind>('todos');
  protected readonly tag = signal('');
  protected readonly status = signal('');
  private readonly toggled = signal<Record<string, boolean>>({});

  constructor() {
    this.store.reload();
  }

  protected readonly tagLabel = computed(() => {
    const t = this.tag();
    if (!t) return 'Tags: todas';
    if (t === 'none') return 'Tags: sem tag';
    return `Tags: #${this.store.tagById().get(t)?.name ?? ''}`;
  });
  protected readonly statusLabel = computed(() =>
    ({ '': 'Previstos e realizados', PLANNED: 'Só previstos', DONE: 'Só realizados' })[this.status()] ?? '');

  private matches(e: Entry): boolean {
    const k = this.kind();
    if (k === 'entradas' && e.category !== 'entrada') return false;
    if (k === 'saidas' && e.category !== 'saida' && e.category !== 'diario') return false;
    if (k === 'cartao' && e.category !== 'cartao') return false;
    if (k === 'economias' && e.category !== 'economia') return false;
    const t = this.tag();
    if (t === 'none' && (e.tagIds.length || e.signedCents >= 0)) return false;
    if (t && t !== 'none' && !e.tagIds.includes(t)) return false;
    const s = this.status();
    if (s === 'PLANNED' && !e.planned) return false;
    if (s === 'DONE' && e.planned) return false;
    const q = this.search().trim().toLowerCase();
    if (q) {
      const value = money(e.signedCents).toLowerCase();
      if (!e.title.toLowerCase().includes(q) && !e.subtitle.toLowerCase().includes(q) && !value.includes(q)) return false;
    }
    return true;
  }

  private monthEntries(month: string): Entry[] {
    return this.store.entries().filter((e) => e.date.startsWith(month));
  }

  protected readonly blocks = computed<MonthBlock[]>(() => {
    const sel = this.month();
    const cur = this.store.currentMonth();
    const today = this.store.todayIso();
    const toggled = this.toggled();
    return [sel, addMonths(sel, 1), addMonths(sel, -1)].map((month, i) => {
      const all = this.monthEntries(month);
      const list = all.filter((e) => this.matches(e));
      let income = 0, account = 0, card = 0;
      for (const e of all) {
        if (e.category === 'neutro') continue;
        if (e.signedCents > 0) income += e.signedCents;
        else if (e.movement?.cardId) card += e.signedCents;
        else account += e.signedCents;
      }
      const future = month > cur;
      const pill = month === cur ? 'mês atual' : future ? 'previsto' : 'fechado';
      const split = month === cur;
      return {
        month, title: monthTitle(month), pill, pillMarca: month === cur, open: toggled[month] ?? i < 2,
        count: all.length, income, account, card, future,
        before: split ? list.filter((e) => e.date <= today) : list,
        after: split ? list.filter((e) => e.date > today) : [],
      };
    });
  });

  protected readonly tagTotals = computed(() => {
    const totals = new Map<string, number>();
    for (const e of this.monthEntries(this.month())) {
      if (e.invoice || e.category === 'neutro') continue;
      for (const id of e.tagIds) totals.set(id, (totals.get(id) ?? 0) + e.signedCents);
    }
    const list = [...totals.entries()].map(([id, total]) => ({ id, total, pct: 0 }));
    const max = Math.max(1, ...list.filter((t) => t.total < 0).map((t) => -t.total));
    for (const t of list) t.pct = t.total < 0 ? Math.max(1.5, (-t.total / max) * 100) : 0;
    return list.sort((a, b) => (b.total > 0 ? 1 : 0) - (a.total > 0 ? 1 : 0) || Math.abs(b.total) - Math.abs(a.total));
  });

  protected readonly untagged = computed(() => {
    const list = this.monthEntries(this.month()).filter((e) => !e.tagIds.length && e.signedCents < 0);
    if (!list.length) return '';
    const names = [...new Set(list.map((e) => (e.invoice || e.movement?.paidInvoiceId ? 'Fatura do cartão' : e.title)))];
    const shown = names.slice(0, 3);
    const rest = names.length - shown.length;
    const joined = rest > 0 ? `${shown.join(', ')} e mais ${rest}` : shown.length > 1 ? `${shown.slice(0, -1).join(', ')} e ${shown[shown.length - 1]}` : shown[0];
    const n = list.length;
    return `${n} ${n === 1 ? 'lançamento' : 'lançamentos'} de ${monthName(this.month())} ${n === 1 ? 'está' : 'estão'} sem tag: ${joined}.`;
  });

  shift(n: number) { this.offset.update((o) => o + n); this.toggled.set({}); }

  toggle(month: string) {
    const b = this.blocks().find((x) => x.month === month);
    this.toggled.update((t) => ({ ...t, [month]: !b?.open }));
  }

  iconOf(e: Entry) { return ICON[e.category]; }

  iconClass(c: Category) {
    return ({ entrada: 'entrada', saida: 'saida', diario: 'diario', economia: 'economia', cartao: 'cartao', neutro: 'cartao' } as const)[c];
  }

  open(e: Entry) {
    if (e.movement) this.dialogs.editMovement(e.movement);
    else if (e.invoice) this.dialogs.openInvoice(e.invoice.cardId, e.invoice.id);
  }

  async confirm(e: Entry, ev: Event) {
    ev.stopPropagation();
    if (!e.movement) return;
    await this.api.confirmMovement(e.movement.id);
    await this.store.reload();
  }
}
