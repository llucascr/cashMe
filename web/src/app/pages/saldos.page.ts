import { Component, computed, effect, inject, signal } from '@angular/core';
import { ApiService } from '../api.service';
import {
  addMonths, compact, daysInMonth, firstDay, isWeekend, lastDay, longDate, money, monthShort, monthShortYear, monthTitle,
  dayMonth, monthName, weekdayShort,
} from '../fmt';
import { Projection } from '../models';
import { Category, Entry, Store } from '../store';

type Mode = 'dia' | 'movimento' | 'mensal';
const COLS: { key: Category; label: string; color: string }[] = [
  { key: 'entrada', label: 'entradas', color: 'var(--entradas)' },
  { key: 'saida', label: 'saídas', color: 'var(--saidas)' },
  { key: 'diario', label: 'diários', color: 'var(--diarios)' },
  { key: 'economia', label: 'economias', color: 'var(--economias)' },
  { key: 'cartao', label: 'cartão', color: 'var(--cartao)' },
];

interface Row {
  key: string; label: string; sub: string; today: boolean; weekend: boolean;
  values: Record<string, number>; balance: number | null; any: boolean;
}

@Component({
  selector: 'app-saldos',
  template: `
    <div class="pagina saldos">
      <div class="cabecalho">
        <div>
          <h1>Saldos</h1>
          <p class="sub">{{ hoje() }}</p>
        </div>
        <span class="spacer"></span>
        <div class="segmento">
          <button (click)="shift(-1)" [disabled]="start() <= store.currentMonth()" aria-label="Meses anteriores">‹</button>
          <span class="rotulo">{{ rangeLabel() }}</span>
          <button (click)="shift(1)" aria-label="Próximos meses">›</button>
        </div>
        <div class="segmento">
          <button [class.ativo]="mode() === 'dia'" (click)="mode.set('dia')">Dia a dia</button>
          <button [class.ativo]="mode() === 'movimento'" (click)="mode.set('movimento')">Só dias com movimento</button>
          <button [class.ativo]="mode() === 'mensal'" (click)="mode.set('mensal')">Resumo mensal</button>
        </div>
      </div>

      @if (store.today(); as t) {
        <div class="kpis">
          <div class="kpi">
            <p class="rotulo">Saldo hoje</p>
            <p class="valor" [class.neg]="t.balanceTodayCents < 0">{{ money(t.balanceTodayCents) }}</p>
            <p class="detalhe">{{ contas() }} {{ contas() === 1 ? 'conta' : 'contas' }} · atualizado agora</p>
          </div>
          <div class="kpi">
            <p class="rotulo">Previsto para {{ fimDoMes() }}</p>
            <p class="valor" [class.neg]="t.endOfMonthBalanceCents < 0">{{ money(t.endOfMonthBalanceCents) }}</p>
            <p class="detalhe">já desconta fatura e contas fixas</p>
          </div>
          <div class="kpi destaque">
            <p class="rotulo">Diário disponível</p>
            <p class="valor">{{ money(t.dailyAvailableCents) }}/dia</p>
            <p class="detalhe">para sobrar {{ money(t.savingsGoalCents) }} no mês</p>
          </div>
          @if (alerta(); as a) {
            <div class="kpi alerta">
              <p class="rotulo">Atenção</p>
              <p class="valor">Fica negativo em {{ a.quando }}</p>
              <p class="detalhe">{{ a.motivo }}mínimo {{ money(a.minimo) }}</p>
            </div>
          } @else if (menor(); as m) {
            <div class="kpi">
              <p class="rotulo">Menor saldo previsto</p>
              <p class="valor">{{ money(m.valor) }}</p>
              <p class="detalhe">em {{ m.em }} · nos próximos 12 meses</p>
            </div>
          }
        </div>
      }

      <div class="painel meses">
        <div class="meses-topo">
          <p class="titulo">Saldo no fim de cada mês</p>
          <span class="spacer"></span>
          <p class="dica">clique num mês para ir até ele</p>
        </div>
        <div class="barras">
          @for (b of bars(); track b.month) {
            <button class="barra" [class.sel]="b.month === selected()" [class.neg]="b.value < 0" (click)="selected.set(b.month)">
              <span class="v">{{ compact(b.value) }}</span>
              <span class="area"><span class="b" [style.height.px]="b.height"></span></span>
              <span class="m">{{ b.label }}</span>
            </button>
          }
        </div>
      </div>

      <div class="tabelas">
        <div class="painel principal">
          @if (mode() === 'mensal') {
            <div class="painel-titulo"><h2>Resumo mensal</h2><span class="pilula">{{ rangeLabel() }}</span></div>
          } @else {
            <div class="painel-titulo"><h2>{{ monthTitle(selected()) }}</h2><span class="pilula">{{ pill() }}</span></div>
          }
          <div class="cab">
            <span class="dia">{{ mode() === 'mensal' ? 'mês' : 'dia' }}</span>
            @for (c of cols; track c.key) { <span class="col"><i [style.background]="c.color"></i>{{ c.label }}</span> }
            <span class="col">saldo previsto</span>
          </div>
          @for (r of rows(); track r.key) {
            <div class="linha" [class.hoje]="r.today" [class.fds]="r.weekend && !r.today" [class.negativa]="(r.balance ?? 0) < 0 && !r.today">
              <span class="dia"><b>{{ r.label }}</b><small>{{ r.sub }}</small></span>
              @for (c of cols; track c.key) {
                <span class="col" [class.vazio]="!r.values[c.key]" [class.verde]="c.key === 'entrada' && r.values[c.key] > 0">
                  {{ r.values[c.key] ? money(r.values[c.key]) : '—' }}
                </span>
              }
              <span class="col saldo" [class.neg]="(r.balance ?? 0) < 0">{{ r.balance === null ? '—' : money(r.balance) }}</span>
            </div>
          } @empty {
            <div class="vazio-lista">Nenhum dia com movimento neste mês</div>
          }
          @if (totals(); as t) {
            <div class="rodape">
              <span class="dia">{{ mode() === 'mensal' ? 'no período' : 'no mês' }}</span>
              @for (c of cols; track c.key) {
                <span class="col" [class.verde]="c.key === 'entrada' && t.values[c.key] > 0">{{ money(t.values[c.key]) }}</span>
              }
              <span class="col" [class.marca]="(t.balance ?? 0) >= 0" [class.neg]="(t.balance ?? 0) < 0">{{ t.balance === null ? '—' : money(t.balance) }}</span>
            </div>
          }
        </div>

        <div class="lateral">
          @for (p of proximos(); track p.month) {
            <div class="painel">
              <div class="painel-titulo"><h2>{{ monthTitle(p.month) }}</h2><span class="pilula">{{ p.pill }}</span></div>
              <div class="cab">
                <span class="dia">dia</span>
                <span class="col"><i style="background:var(--entradas)"></i>entradas</span>
                <span class="col"><i style="background:var(--saidas)"></i>saídas</span>
                <span class="col">saldo</span>
              </div>
              @for (r of p.rows; track r.key) {
                <div class="linha" [class.fds]="r.weekend" [class.negativa]="(r.balance ?? 0) < 0">
                  <span class="dia"><b>{{ r.label }}</b><small>{{ r.sub }}</small></span>
                  <span class="col" [class.vazio]="!r.values['in']" [class.verde]="r.values['in'] > 0">{{ r.values['in'] ? money(r.values['in']) : '—' }}</span>
                  <span class="col" [class.vazio]="!r.values['out']">{{ r.values['out'] ? money(r.values['out']) : '—' }}</span>
                  <span class="col saldo" [class.neg]="(r.balance ?? 0) < 0">{{ r.balance === null ? '—' : money(r.balance) }}</span>
                </div>
              } @empty {
                <div class="vazio-lista">Nenhum movimento previsto</div>
              }
            </div>
          }
        </div>
      </div>
    </div>
  `,
  styles: `
    .meses { padding: 16px 20px 12px; display: flex; flex-direction: column; gap: 12px; }
    .meses-topo { display: flex; align-items: center; }
    .meses-topo .titulo { font-weight: 600; font-size: 14px; }
    .meses-topo .dica { font-size: 12px; color: var(--texto-suave); }
    .barras { display: flex; gap: 8px; align-items: flex-end; }
    .barra { flex: 1 0 0; min-width: 1px; display: flex; flex-direction: column; align-items: center; gap: 6px; padding: 6px 0; border: 0; border-radius: 8px; background: none; }
    .barra:hover { background: var(--superficie-sutil); }
    .barra .v { font-family: var(--mono); font-weight: 500; font-size: 11px; color: var(--texto-suave); }
    .barra .area { height: 44px; width: 28px; display: flex; align-items: flex-end; }
    .barra .b { width: 28px; border-radius: 4px; background: var(--barra); }
    .barra .m { font-size: 12px; }
    .barra.neg .v { color: var(--negativo); } .barra.neg .b { background: var(--negativo); }
    .barra.sel, .barra.sel:hover { background: var(--marca-suave); }
    .barra.sel .v, .barra.sel .m { color: var(--marca); } .barra.sel .m { font-weight: 600; } .barra.sel .b { background: var(--marca); }
    .tabelas { display: flex; gap: 16px; align-items: flex-start; }
    .principal { flex: 1 0 0; min-width: 1px; }
    .lateral { width: 400px; flex: none; display: flex; flex-direction: column; gap: 16px; }
    .cab, .linha, .rodape { display: flex; align-items: center; padding: 0 20px; gap: 6px; }
    .cab { background: var(--superficie-sutil); border-top: 1px solid var(--borda); border-bottom: 1px solid var(--borda); padding-top: 8px; padding-bottom: 8px; }
    .cab span { font-weight: 500; font-size: 12px; color: var(--texto-suave); }
    .cab i { display: inline-block; width: 8px; height: 8px; border-radius: 4px; margin-right: 6px; }
    .dia { width: 76px; flex: none; display: flex; align-items: center; gap: 6px; }
    .lateral .dia { width: 64px; }
    .col { flex: 1 0 0; min-width: 1px; text-align: right; white-space: nowrap; display: flex; align-items: center; justify-content: flex-end; }
    .linha { height: 42px; border-bottom: 1px solid var(--borda); }
    .lateral .linha { height: 40px; }
    .linha .dia b { font-family: var(--mono); font-weight: 600; font-size: 14px; }
    .linha .dia small { font-size: 11px; color: var(--texto-apagado); }
    .linha .col { font-family: var(--mono); font-weight: 500; font-size: 14px; }
    .linha .col.vazio { color: var(--vazio); }
    .linha .col.saldo { font-weight: 600; }
    .lateral .linha .col { font-size: 12px; } .lateral .linha .col.vazio { font-size: 14px; font-weight: 400; }
    .linha.fds { background: var(--superficie-sutil); }
    .lateral .linha.fds { background: #fbfbf9; }
    .linha.hoje { background: var(--marca-suave); }
    .linha.hoje .dia b, .linha.hoje .dia small { color: var(--marca); font-weight: 600; }
    .linha.negativa { background: var(--negativo-suave); }
    .linha .col.neg { color: var(--negativo); }
    .rodape { background: var(--superficie-sutil); padding-top: 12px; padding-bottom: 12px; }
    .rodape .dia { font-weight: 600; font-size: 12px; color: var(--texto-suave); }
    .rodape .col { font-family: var(--mono); font-weight: 600; font-size: 13px; }
    .lateral .painel > .linha:last-child { border-bottom: 0; }
  `,
})
export class SaldosPage {
  protected readonly store = inject(Store);
  private readonly api = inject(ApiService);

  protected readonly cols = COLS;
  protected readonly money = money;
  protected readonly compact = compact;
  protected readonly monthTitle = monthTitle;

  protected readonly mode = signal<Mode>('dia');
  protected readonly start = signal('');
  protected readonly selected = signal('');
  private readonly proj = signal<Projection | null>(null);

  constructor() {
    this.store.reload();
    effect(() => {
      const current = this.store.currentMonth();
      if (!this.store.loaded() || this.start()) return;
      this.start.set(current);
      this.selected.set(current);
    });
    // projeção do período mostrado (12 meses a partir do mês inicial)
    effect(() => {
      const start = this.start();
      const base = this.store.projection();
      if (!start || !base) return;
      const today = this.store.todayIso();
      const from = start === this.store.currentMonth() ? today : firstDay(start);
      const to = lastDay(addMonths(start, 11));
      if (from === base.from && to <= base.to) { this.proj.set(base); return; }
      this.api.projection(from, to).then((p) => this.proj.set(p));
    });
  }

  protected readonly hoje = computed(() => longDate(this.store.todayIso()));
  protected readonly fimDoMes = computed(() => dayMonth(lastDay(this.store.currentMonth())));
  protected readonly contas = computed(() => this.store.accounts().filter((a) => !a.archived && a.type !== 'RESERVE').length);
  protected readonly rangeLabel = computed(() => {
    const s = this.start() || this.store.currentMonth();
    return `${monthShortYear(s)} → ${monthShortYear(addMonths(s, 11))}`;
  });

  private readonly balances = computed(() => new Map((this.proj()?.days ?? []).map((d) => [d.date, d.balanceCents])));

  protected readonly alerta = computed(() => {
    const base = this.store.projection();
    if (!base?.firstNegativeDate) return null;
    const min = base.days.reduce((a, d) => (d.balanceCents < a.balanceCents ? d : a), base.days[0]);
    // as maiores saídas do mês até o dia em que o saldo fica negativo explicam o alerta
    const neg = base.firstNegativeDate;
    const causes = this.saldoEntries()
      .filter((e) => e.date.startsWith(neg.slice(0, 7)) && e.date <= neg && e.signedCents < 0)
      .sort((a, b) => a.signedCents - b.signedCents)
      .slice(0, 2)
      .map((e) => (e.invoice ? 'fatura de ' + monthName(neg.slice(0, 7)) : e.title));
    const joined = causes.join(' + ');
    const motivo = joined ? joined.charAt(0).toUpperCase() + joined.slice(1) + ' · ' : '';
    return { quando: dayMonth(neg), minimo: min.balanceCents, motivo };
  });
  protected readonly menor = computed(() => {
    const base = this.store.projection();
    if (!base?.days.length) return null;
    const min = base.days.reduce((a, d) => (d.balanceCents < a.balanceCents ? d : a), base.days[0]);
    return { valor: min.balanceCents, em: dayMonth(min.date) };
  });

  protected readonly bars = computed(() => {
    const months = (this.proj()?.months ?? []).slice(0, 12);
    const max = Math.max(1, ...months.map((m) => Math.abs(m.endBalanceCents)));
    const firstYear = months[0]?.month.slice(0, 4);
    return months.map((m, i) => ({
      month: m.month,
      value: m.endBalanceCents,
      height: Math.max(4, Math.round((Math.abs(m.endBalanceCents) / max) * 44)),
      label: m.month.slice(0, 4) !== firstYear && (i === 0 || months[i - 1].month.slice(0, 4) !== m.month.slice(0, 4))
        ? `${monthShort(m.month)} ${m.month.slice(2, 4)}` : monthShort(m.month),
    }));
  });

  /** Itens que mexem no saldo: compras no cartão ficam de fora (entram pela fatura). */
  private readonly saldoEntries = computed(() =>
    this.store.entries().filter((e) => !e.movement?.cardId && e.category !== 'neutro'));

  private byDay(month: string): Map<string, Entry[]> {
    const map = new Map<string, Entry[]>();
    for (const e of this.saldoEntries()) {
      if (!e.date.startsWith(month)) continue;
      const list = map.get(e.date) ?? [];
      list.push(e);
      map.set(e.date, list);
    }
    return map;
  }

  private sum(entries: Entry[]): Record<string, number> {
    const v: Record<string, number> = { entrada: 0, saida: 0, diario: 0, economia: 0, cartao: 0 };
    for (const e of entries) v[e.category] = (v[e.category] ?? 0) + e.signedCents;
    return v;
  }

  protected readonly pill = computed(() => {
    const m = this.selected();
    const cur = this.store.currentMonth();
    if (m === cur) {
      const d = Number(this.store.todayIso().slice(8, 10));
      return `mês atual · ${d} a ${daysInMonth(m)} de ${daysInMonth(m)} dias`;
    }
    return m < cur ? 'fechado' : 'projeção';
  });

  protected readonly rows = computed<Row[]>(() => {
    const balances = this.balances();
    const today = this.store.todayIso();
    if (this.mode() === 'mensal') {
      return (this.proj()?.months ?? []).slice(0, 12).map((pm) => {
        const values = this.sum([...this.byDay(pm.month).values()].flat().filter((e) => e.date >= (this.proj()?.from ?? '')));
        return {
          key: pm.month, label: monthShort(pm.month), sub: pm.month.slice(0, 4), today: pm.month === this.store.currentMonth(),
          weekend: false, values, balance: pm.endBalanceCents, any: true,
        };
      });
    }
    const month = this.selected();
    if (!month) return [];
    const byDay = this.byDay(month);
    const startDay = month === this.store.currentMonth() ? Number(today.slice(8, 10)) : 1;
    const out: Row[] = [];
    for (let d = startDay; d <= daysInMonth(month); d++) {
      const iso = `${month}-${String(d).padStart(2, '0')}`;
      const entries = byDay.get(iso) ?? [];
      const values = this.sum(entries);
      const any = Object.values(values).some((v) => v !== 0);
      if (this.mode() === 'movimento' && !any && iso !== today) continue;
      out.push({
        key: iso, label: String(d), sub: iso === today ? 'hoje' : weekdayShort(iso), today: iso === today,
        weekend: isWeekend(iso), values, balance: balances.get(iso) ?? null, any,
      });
    }
    return out;
  });

  protected readonly totals = computed(() => {
    const rows = this.rows();
    if (!rows.length) return null;
    const values: Record<string, number> = { entrada: 0, saida: 0, diario: 0, economia: 0, cartao: 0 };
    for (const r of rows) for (const k of Object.keys(values)) values[k] += r.values[k] ?? 0;
    let balance: number | null;
    if (this.mode() === 'mensal') balance = rows[rows.length - 1].balance;
    else balance = this.balances().get(lastDay(this.selected())) ?? rows[rows.length - 1].balance;
    return { values, balance };
  });

  /** Os dois meses seguintes ao selecionado, só com dias que têm movimento. */
  protected readonly proximos = computed(() => {
    const sel = this.selected();
    if (!sel) return [];
    const balances = this.balances();
    const last = this.proj()?.to.slice(0, 7) ?? sel;
    const out = [];
    for (const month of [addMonths(sel, 1), addMonths(sel, 2)]) {
      if (month > last) break;
      const rows: Row[] = [];
      for (const [iso, entries] of [...this.byDay(month).entries()].sort((a, b) => a[0].localeCompare(b[0]))) {
        const inc = entries.filter((e) => e.signedCents > 0).reduce((s, e) => s + e.signedCents, 0);
        const outc = entries.filter((e) => e.signedCents < 0).reduce((s, e) => s + e.signedCents, 0);
        if (!inc && !outc) continue;
        rows.push({
          key: iso, label: String(Number(iso.slice(8, 10))), sub: weekdayShort(iso), today: false, weekend: isWeekend(iso),
          values: { in: inc, out: outc }, balance: balances.get(iso) ?? null, any: true,
        });
      }
      out.push({ month, rows, pill: month === addMonths(this.store.currentMonth(), 1) ? 'projeção · só dias com movimento' : 'projeção' });
    }
    return out;
  });

  shift(n: number) {
    const s = addMonths(this.start(), n);
    if (s < this.store.currentMonth()) return;
    this.start.set(s);
    this.selected.set(s);
  }
}
