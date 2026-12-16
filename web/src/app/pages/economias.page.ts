import { Component, computed, inject, signal } from '@angular/core';
import { ReserveDialog } from '../dialogs/simple-dialogs';
import { addMonths, lastDay, money, monthName, monthShort, weekdayShort } from '../fmt';
import { Account } from '../models';
import { Entry, Store } from '../store';
import { Dialogs, TagChip } from '../ui';
import { AvatarMenu, Viewport } from '../mobile';

type Range = '12' | 'ano' | 'tudo';
const NUM0 = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 0 });

@Component({
  selector: 'app-economias',
  imports: [TagChip, ReserveDialog, AvatarMenu],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Economias</h1>
          <p class="sub">Tudo que você guardou ou investiu, vindo da coluna economias da tela de Saldos</p>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
        <span class="spacer"></span>
        @if (vp.mobile()) {
          <button class="btn acao-mais" (click)="guardar()" aria-label="Guardar dinheiro">+</button>
        } @else {
          <button class="btn primario" (click)="guardar()">+ Guardar dinheiro</button>
        }
      </div>

      <div class="kpis">
        <div class="kpi destaque">
          <p class="rotulo">Total economizado</p>
          <p class="valor">{{ money(total()) }}</p>
          <p class="detalhe">em {{ reserves().length }} {{ reserves().length === 1 ? 'destino' : 'destinos' }} · atualizado hoje</p>
        </div>
        <div class="kpi">
          <p class="rotulo">Nos últimos 12 meses</p>
          <p class="valor">{{ money(ultimos12(), 'always') }}</p>
          <p class="detalhe">média de {{ money(round(ultimos12() / 12)) }} por mês</p>
        </div>
        <div class="kpi">
          <p class="rotulo">Em {{ monthName(store.currentMonth()) }}</p>
          <p class="valor">{{ money(esteMes().total) }}</p>
          <p class="detalhe">{{ esteMes().detalhe }}</p>
        </div>
        <div class="kpi">
          <p class="rotulo">Melhor mês do ano</p>
          <p class="valor">{{ melhor()?.nome ?? '—' }}</p>
          <p class="detalhe">{{ melhor() ? money(melhor()!.valor) + ' guardados' : 'nada guardado ainda' }}</p>
        </div>
      </div>

      <div class="painel grafico">
        <div class="g-topo">
          <p class="titulo">Quanto você guardou por mês</p>
          <span class="spacer"></span>
          <span class="leg"><i class="q"></i>guardado no mês</span>
          <span class="leg"><i class="l"></i>total acumulado</span>
          <div class="segmento sutil">
            <button [class.ativo]="range() === '12'" (click)="range.set('12')">12 meses</button>
            <button [class.ativo]="range() === 'ano'" (click)="range.set('ano')">{{ store.currentMonth().slice(0, 4) }}</button>
            <button [class.ativo]="range() === 'tudo'" (click)="range.set('tudo')">Tudo</button>
          </div>
        </div>
        <div class="plot">
          <svg class="linha" viewBox="0 0 100 70" preserveAspectRatio="none" aria-hidden="true">
            <polyline [attr.points]="chart().points" fill="none" stroke="var(--marca)" stroke-width="2" vector-effect="non-scaling-stroke" />
          </svg>
          @for (p of chart().cols; track p.month) {
            <span class="ponto" [style.left.%]="p.x" [style.top.px]="p.y"></span>
          }
          @if (chart().cols.length; as n) {
            <span class="rot-ini mono" [style.left.%]="chart().cols[0].x" [style.top.px]="chart().cols[0].y + 8">R$ {{ n0(chart().cols[0].acc) }}</span>
            <span class="rot-fim mono" [style.right.%]="100 - chart().cols[n - 1].x" [style.top.px]="chart().cols[n - 1].y + 10">R$ {{ n0(chart().cols[n - 1].acc) }}</span>
          }
          <div class="cols">
            @for (c of chart().cols; track c.month) {
              <div class="col">
                <span class="v">{{ n0(c.value) }}</span>
                <span class="b" [class.prev]="c.planned" [style.height.px]="c.h"></span>
                <span class="m" [class.atual]="c.planned">{{ c.label }}</span>
              </div>
            }
          </div>
        </div>
      </div>

      <div class="baixo">
        <div class="painel destinos">
          <div class="p-topo"><p class="titulo">Onde está o dinheiro</p></div>
          <div class="caixas">
            @for (a of reserves(); track a.id) {
              <div class="caixa" role="button" tabindex="0" [attr.aria-label]="'Editar ' + a.name"
                   (click)="reserve.set(a)" (keydown.enter)="reserve.set(a)" (keydown.space)="$event.preventDefault(); reserve.set(a)">
                <span class="c-topo">
                  <span class="icone economia">r</span>
                  <span class="spacer"></span>
                  <button class="c-add" (click)="guardar(a, $event)" (keydown.enter)="$event.stopPropagation()" (keydown.space)="$event.stopPropagation()"
                          [attr.aria-label]="'Guardar em ' + a.name" title="Guardar neste destino">+</button>
                </span>
                <span class="c-nome"><b>{{ a.name }}</b><small>{{ a.description || 'Reserva' }}</small></span>
                <span class="c-valor">{{ money(a.balanceTodayCents) }}</span>
                @if (a.goalCents) {
                  <span class="c-meta">
                    <span class="trilho azul fino"><div [style.width.%]="pct(a)"></div></span>
                    <span class="d3"><span class="azul">{{ round(pct(a)) }}%</span><span class="spacer"></span><span class="suave">{{ pct(a) >= 100 ? 'meta atingida' : 'de ' + money(a.goalCents) }}</span></span>
                  </span>
                } @else {
                  <span class="c-meta"><span class="suave sem-meta">sem meta</span></span>
                }
              </div>
            }
            <button class="caixa nova" (click)="reserve.set('new')">
              <span class="c-mais">+</span>
              <span>{{ reserves().length ? 'Novo destino' : 'Crie um destino para começar a guardar' }}</span>
            </button>
          </div>
          <div class="total"><span>Total</span><span class="spacer"></span><b>{{ money(total()) }}</b></div>
        </div>

        <div class="painel aportes">
          <div class="p-topo"><p class="titulo">Aportes</p><span class="spacer"></span><span class="suave" style="font-size:12px">o que você lançou em economias</span></div>
          @for (g of aportes(); track g.month) {
            <div class="mes-cab"><span>{{ g.title }}</span><span class="spacer"></span><b>{{ money(g.total) }}</b></div>
            @for (e of g.items; track e.key) {
              <button class="lanc" (click)="open(e)">
                <span class="data"><span class="d">{{ e.date.slice(8, 10) }}</span><span class="s">{{ weekday(e.date) }}</span></span>
                <span class="icone economia">r</span>
                <span class="texto"><span class="t">{{ e.title }}</span><span class="s">{{ e.subtitle.replace(' · todo mês', '') }}</span></span>
                <span class="tags">@for (id of e.tagIds; track id) { <app-tag [id]="id" /> }</span>
                @if (e.planned) { <span class="previsto">previsto</span> }
                <span class="valor" [class.suave]="e.planned">{{ money(-e.signedCents, 'always') }}</span>
              </button>
            }
          } @empty { <div class="vazio-lista">Nenhum aporte ainda</div> }
          @if (temMais()) {
            <div class="mais"><button class="link" (click)="todos.set(!todos())">{{ todos() ? 'Ver só os últimos meses ›' : 'Ver todos os aportes ›' }}</button></div>
          }
        </div>
      </div>
    </div>
    @if (reserve(); as r) {
      <app-reserve-dialog [account]="r === 'new' ? null : r" (close)="reserve.set(null)" />
    }
  `,
  styles: `
    .grafico { padding: 18px 24px 16px; display: flex; flex-direction: column; gap: 14px; }
    .g-topo { display: flex; align-items: center; gap: 16px; }
    .titulo { font-weight: 600; font-size: 15px; }
    .leg { display: flex; align-items: center; gap: 6px; font-size: 12px; color: var(--texto-suave); }
    .leg i.q { width: 10px; height: 10px; border-radius: 2px; background: var(--economias); }
    .leg i.l { width: 14px; height: 2px; border-radius: 2px; background: var(--marca); }
    .plot { position: relative; height: 240px; }
    .linha { position: absolute; left: 0; top: 0; width: 100%; height: 70px; overflow: visible; }
    .ponto { position: absolute; width: 6px; height: 6px; margin: -3px 0 0 -3px; border-radius: 50%; background: var(--marca); }
    .rot-ini, .rot-fim { position: absolute; font-size: 11px; font-weight: 500; color: var(--marca); white-space: nowrap; }
    .rot-ini { margin-left: 10px; } .rot-fim { font-size: 12px; font-weight: 600; margin-right: 10px; }
    .cols { position: absolute; inset: 0; display: flex; }
    .col { flex: 1 0 0; display: flex; flex-direction: column; align-items: center; justify-content: flex-end; gap: 4px; }
    .col .v { font-family: var(--num); font-weight: 500; font-size: 11px; color: var(--texto-suave); }
    .col .b { width: 36px; border-radius: 5px; background: var(--economias); }
    .col .b.prev { opacity: .45; }
    .col .m { height: 30px; padding-top: 6px; font-size: 12px; color: var(--texto-suave); white-space: nowrap; }
    .col .m.atual { color: var(--texto); font-weight: 600; }
    .baixo { display: flex; gap: 20px; align-items: flex-start; }
    .destinos { width: 460px; flex: none; }
    .aportes { flex: 1 0 0; min-width: 1px; }
    .p-topo { display: flex; align-items: center; padding: 16px 20px 12px; }
    .caixas { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; padding: 0 20px 16px; }
    .caixa { position: relative; display: flex; flex-direction: column; gap: 10px; aspect-ratio: 1 / 1; min-width: 0; padding: 14px;
      border: 1px solid var(--borda); border-radius: 16px; background: var(--superficie); text-align: left; cursor: pointer;
      transition: border-color .15s, box-shadow .15s; }
    .caixa:hover { border-color: var(--economias); box-shadow: 0 2px 10px rgb(47 111 222 / .10); }
    .caixa:focus-visible { outline: 2px solid var(--economias); outline-offset: 2px; }
    .c-topo { display: flex; align-items: center; }
    .c-add { width: 30px; height: 30px; flex: none; border: 0; border-radius: 10px; background: var(--economias); color: #fff;
      font-size: 18px; font-weight: 500; line-height: 1; cursor: pointer; }
    .c-add:hover { filter: brightness(1.08); }
    .c-add:focus-visible { outline: 2px solid var(--economias); outline-offset: 2px; }
    .c-nome { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
    .c-nome b, .c-nome small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .c-nome b { font-weight: 500; font-size: 14px; } .c-nome small { font-size: 12px; color: var(--texto-suave); }
    .c-valor { margin-top: auto; font-family: var(--num); font-weight: 600; font-size: 18px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .c-meta { display: flex; flex-direction: column; gap: 6px; min-height: 26px; justify-content: flex-end; }
    .sem-meta { font-size: 12px; }
    .caixa.nova { align-items: center; justify-content: center; gap: 8px; border-style: dashed; background: none; color: var(--texto-suave);
      font-size: 13px; font-weight: 500; text-align: center; }
    .caixa.nova:hover { color: var(--economias); box-shadow: none; }
    .c-mais { display: grid; place-items: center; width: 36px; height: 36px; border-radius: 12px; background: var(--economias-suave); color: var(--economias); font-size: 22px; }
    .d3 { display: flex; font-size: 12px; } .d3 .azul { font-weight: 600; }
    .total { display: flex; padding: 12px 20px 14px; background: var(--superficie-sutil); }
    .total span:first-child { font-weight: 600; font-size: 13px; color: var(--texto-suave); }
    .total b { font-family: var(--num); font-weight: 600; font-size: 14px; color: var(--marca); }
    .mes-cab { display: flex; padding: 8px 20px; background: var(--superficie-sutil); border-top: 1px solid var(--borda); font-size: 12px; }
    .mes-cab span:first-child { font-weight: 600; color: var(--texto-suave); text-transform: uppercase; }
    .mes-cab b { font-family: var(--num); font-weight: 600; }
    .lanc .valor.suave { color: var(--texto-suave); }
    .mais { padding: 12px 20px 14px; border-top: 1px solid var(--borda); }
    @media (max-width: 760px) {
      .grafico { padding: 14px; gap: 10px; }
      .g-topo { flex-wrap: wrap; gap: 8px 12px; }
      .g-topo .titulo { flex-basis: 100%; }
      .g-topo .spacer { display: none; }
      .g-topo .segmento { margin-left: auto; }
      /* O gráfico mantém as 12 colunas e rola de lado. */
      .plot { height: 220px; min-width: 560px; }
      .grafico { overflow-x: auto; }
      .col .b { width: 24px; }
      .baixo { flex-direction: column; gap: 14px; }
      .destinos { width: 100%; }
      .aportes { width: 100%; }
      .p-topo { padding: 14px 14px 10px; flex-wrap: wrap; gap: 4px; }
      .caixas { padding: 0 14px 14px; gap: 10px; }
      .caixa { padding: 12px; }
      .c-valor { font-size: 16px; }
      .total, .mais { padding: 12px 14px; }
      .mes-cab { padding: 8px 14px; }
    }
  `,
})
export class EconomiasPage {
  protected readonly vp = inject(Viewport);
  protected readonly store = inject(Store);
  private readonly dialogs = inject(Dialogs);
  protected readonly money = money;
  protected readonly monthName = monthName;
  protected readonly weekday = weekdayShort;
  protected readonly round = Math.round;
  protected readonly n0 = (cents: number) => NUM0.format(cents / 100);

  protected readonly range = signal<Range>('12');
  protected readonly todos = signal(false);
  protected readonly reserve = signal<Account | 'new' | null>(null);

  constructor() {
    this.store.reload();
  }

  protected readonly reserves = computed(() => this.store.accounts().filter((a) => a.type === 'RESERVE' && !a.archived).sort((a, b) => b.balanceTodayCents - a.balanceTodayCents));
  protected readonly total = computed(() => this.reserves().reduce((s, a) => s + a.balanceTodayCents, 0));

  /** Movimentos de economia (para ou de uma reserva) até o fim do mês atual. */
  private readonly saving = computed(() => {
    const end = lastDay(this.store.currentMonth());
    return this.store.entries().filter((e) => e.category === 'economia' && e.movement?.kind === 'TRANSFER' && e.date <= end);
  });

  private readonly byMonth = computed(() => {
    const map = new Map<string, number>();
    for (const e of this.saving()) map.set(e.date.slice(0, 7), (map.get(e.date.slice(0, 7)) ?? 0) - e.signedCents);
    return map;
  });

  protected readonly ultimos12 = computed(() => {
    const cur = this.store.currentMonth();
    const from = addMonths(cur, -11);
    let s = 0;
    for (const [m, v] of this.byMonth()) if (m >= from && m <= cur) s += v;
    return s;
  });

  protected readonly esteMes = computed(() => {
    const cur = this.store.currentMonth();
    const items = this.saving().filter((e) => e.date.startsWith(cur));
    const total = items.reduce((s, e) => s - e.signedCents, 0);
    const next = items.find((e) => e.planned);
    const meta = this.store.savingsGoal();
    const parts = [next ? `previsto para dia ${Number(next.date.slice(8, 10))}` : items.length ? 'já guardado' : 'nada guardado ainda'];
    if (meta) parts.push(`meta ${money(meta)}`);
    return { total, detalhe: parts.join(' · ') };
  });

  protected readonly melhor = computed(() => {
    const year = this.store.currentMonth().slice(0, 4);
    let best: { m: string; v: number } | null = null;
    for (const [m, v] of this.byMonth()) {
      if (!m.startsWith(year) || m > this.store.currentMonth()) continue;
      if (!best || v > best.v) best = { m, v };
    }
    return best && best.v > 0 ? { nome: monthName(best.m), valor: best.v } : null;
  });

  /** Saldo somado das reservas no fim de um mês (saldo inicial + transferências). */
  private accumulated(month: string): number {
    const end = lastDay(month);
    let total = 0;
    const ids = new Set(this.reserves().map((a) => a.id));
    for (const a of this.reserves()) if (a.initialBalanceDate <= end) total += a.initialBalanceCents;
    for (const m of this.store.movements()) {
      if (m.occurredOn > end) continue;
      const into = m.destinationAccountId && ids.has(m.destinationAccountId) ? this.store.accountById().get(m.destinationAccountId) : undefined;
      const from = m.accountId && ids.has(m.accountId) ? this.store.accountById().get(m.accountId) : undefined;
      if (m.kind === 'TRANSFER') {
        if (into && m.occurredOn >= into.initialBalanceDate) total += m.amountCents;
        if (from && m.occurredOn >= from.initialBalanceDate) total -= m.amountCents;
      } else if (from && m.occurredOn >= from.initialBalanceDate) {
        total += m.kind === 'INCOME' ? m.amountCents : -m.amountCents;
      }
    }
    return total;
  }

  protected readonly chart = computed(() => {
    const cur = this.store.currentMonth();
    let first: string;
    if (this.range() === '12') first = addMonths(cur, -11);
    else if (this.range() === 'ano') first = `${cur.slice(0, 4)}-01`;
    else first = [...this.byMonth().keys()].sort()[0] ?? cur;
    const months: string[] = [];
    for (let m = first; m <= cur; m = addMonths(m, 1)) months.push(m);
    const values = months.map((m) => this.byMonth().get(m) ?? 0);
    const max = Math.max(1, ...values);
    const accs = months.map((m) => this.accumulated(m));
    const lo = Math.min(...accs);
    const hi = Math.max(...accs);
    const n = months.length;
    const planned = new Set(this.saving().filter((e) => e.planned).map((e) => e.date.slice(0, 7)));
    const cols = months.map((m, i) => ({
      month: m, value: values[i], acc: accs[i],
      h: Math.max(values[i] > 0 ? 4 : 0, Math.round((Math.max(0, values[i]) / max) * 120)),
      x: ((i + 0.5) / n) * 100,
      y: hi === lo ? 30 : 50 - ((accs[i] - lo) / (hi - lo)) * 46,
      planned: m === cur && planned.has(m),
      label: m === cur && planned.has(m) ? `${monthShort(m)} · previsto` : monthShort(m) + (m.slice(0, 4) !== cur.slice(0, 4) && n > 12 ? ` ${m.slice(2, 4)}` : ''),
    }));
    return { cols, points: cols.map((c) => `${c.x},${c.y}`).join(' ') };
  });

  protected readonly aportesAll = computed(() => {
    const groups = new Map<string, Entry[]>();
    for (const e of [...this.saving()].sort((a, b) => b.date.localeCompare(a.date))) {
      const m = e.date.slice(0, 7);
      groups.set(m, [...(groups.get(m) ?? []), e]);
    }
    return [...groups.entries()].map(([month, items]) => ({
      month, items, title: `${monthName(month)} ${month.slice(0, 4)}`, total: items.reduce((s, e) => s - e.signedCents, 0),
    }));
  });
  protected readonly aportes = computed(() => (this.todos() ? this.aportesAll() : this.aportesAll().slice(0, 3)));
  protected readonly temMais = computed(() => this.aportesAll().length > 3);

  pct(a: Account) { return a.goalCents ? Math.min(100, (a.balanceTodayCents / a.goalCents) * 100) : 0; }

  /** Abre o novo lançamento de economia; vindo da caixinha de um destino, já com ele como destino. */
  guardar(destino?: Account, ev?: Event) {
    ev?.stopPropagation();
    const livres = this.store.accounts().filter((a) => a.type !== 'RESERVE' && !a.archived);
    const main = livres.find((a) => a.type === 'CHECKING') ?? livres[0];
    this.dialogs.newMovement({ kind: 'TRANSFER', accountId: main?.id, destinationAccountId: (destino ?? this.reserves()[0])?.id });
  }
  open(e: Entry) { if (e.movement) this.dialogs.editMovement(e.movement); }
}
