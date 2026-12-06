import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import { MonthSummary, Projection } from '../models';
import { brl, dateBr, todayIso } from '../money';

const W = 1000;
const H = 260;
const PAD = 8;

@Component({
  selector: 'app-projection',
  imports: [FormsModule],
  template: `
    <h1>Projeção do saldo</h1>
    @if (error()) { <div class="error">{{ error() }}</div> }
    @if (p(); as p) {
      <div class="card">
        <div class="row" style="justify-content:space-between">
          <h2>Saldo dia a dia, {{ dateBr(p.from) }} a {{ dateBr(p.to) }}</h2>
          <span [class.neg]="p.firstNegativeDate" [class.muted]="!p.firstNegativeDate">
            {{ p.firstNegativeDate ? 'Fica negativo em ' + dateBr(p.firstNegativeDate) : 'Não fica negativo no período' }}
          </span>
        </div>
        <svg [attr.viewBox]="'0 0 ' + W + ' ' + H" style="width:100%;height:auto;display:block"
             (mousemove)="hover($event)" (mouseleave)="hoverIdx.set(-1)">
          <line [attr.x1]="0" [attr.x2]="W" [attr.y1]="chart().zeroY" [attr.y2]="chart().zeroY" stroke="#d1d5db" stroke-dasharray="4 4" />
          <path [attr.d]="chart().area" fill="#ccfbf1" opacity="0.6" />
          <path [attr.d]="chart().line" fill="none" stroke="#0f766e" stroke-width="2" />
          @if (hoverIdx() >= 0) {
            <line [attr.x1]="chart().xs[hoverIdx()]" [attr.x2]="chart().xs[hoverIdx()]" y1="0" [attr.y2]="H" stroke="#9ca3af" />
            <circle [attr.cx]="chart().xs[hoverIdx()]" [attr.cy]="chart().ys[hoverIdx()]" r="4" fill="#0f766e" />
          }
        </svg>
        <p class="muted" style="margin:6px 0 0">
          @if (hoverIdx() >= 0) {
            {{ dateBr(p.days[hoverIdx()].date) }}: <strong>{{ brl(p.days[hoverIdx()].balanceCents) }}</strong>
          } @else { Passe o mouse no gráfico para ver o saldo de cada dia. }
        </p>
      </div>
      <div class="grid">
        <div class="card">
          <h2>Por mês</h2>
          <table>
            <thead><tr><th>Mês</th><th class="num">Fim do mês</th><th class="num">Menor saldo</th><th>Dia do menor</th></tr></thead>
            @for (m of p.months; track m.month) {
              <tr (click)="month = m.month; loadSummary()" style="cursor:pointer">
                <td>{{ m.month }}</td>
                <td class="num" [class.neg]="m.endBalanceCents < 0">{{ brl(m.endBalanceCents) }}</td>
                <td class="num" [class.neg]="m.minBalanceCents < 0">{{ brl(m.minBalanceCents) }}</td>
                <td>{{ dateBr(m.minBalanceDate) }}</td>
              </tr>
            }
          </table>
        </div>
        <div class="card">
          <div class="row" style="justify-content:space-between">
            <h2>Resumo do mês</h2>
            <input type="month" [(ngModel)]="month" (change)="loadSummary()" />
          </div>
          @if (s(); as s) {
            <table>
              <tr><td>Entrou</td><td class="num pos">{{ brl(s.incomeCents) }}</td></tr>
              <tr><td>Saiu (contas + compras no cartão)</td><td class="num neg">{{ brl(s.expenseCents) }}</td></tr>
              <tr><td><strong>Economizado</strong></td><td class="num" [class.neg]="s.savedCents < 0"><strong>{{ brl(s.savedCents) }}</strong></td></tr>
              <tr><td>Meta de sobra</td><td class="num">{{ brl(s.savingsGoalCents) }}</td></tr>
              <tr><td>Guardado em reservas</td><td class="num">{{ brl(s.reserveNetCents) }}</td></tr>
            </table>
            <h2 style="margin-top:16px">Gastos por tag</h2>
            <table>
              @for (t of s.expensesByTag; track t.tagId) {
                <tr><td><span class="tag" [style.background]="t.color">{{ t.name }}</span></td><td class="num">{{ brl(t.totalCents) }}</td></tr>
              }
              <tr><td class="muted">Sem tag</td><td class="num">{{ brl(s.untaggedExpenseCents) }}</td></tr>
            </table>
          }
        </div>
      </div>
    }
  `,
})
export class ProjectionPage implements OnInit {
  private readonly api = inject(ApiService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly W = W;
  protected readonly H = H;
  protected readonly p = signal<Projection | null>(null);
  protected readonly s = signal<MonthSummary | null>(null);
  protected readonly error = signal('');
  protected readonly hoverIdx = signal(-1);
  month = todayIso().slice(0, 7);

  protected readonly chart = computed(() => {
    const days = this.p()?.days ?? [];
    const values = days.map((d) => d.balanceCents);
    const min = Math.min(0, ...values);
    const max = Math.max(1, ...values);
    const x = (i: number) => (days.length <= 1 ? 0 : (i / (days.length - 1)) * W);
    const y = (v: number) => PAD + (1 - (v - min) / (max - min || 1)) * (H - 2 * PAD);
    const xs = days.map((_, i) => x(i));
    const ys = values.map(y);
    const line = xs.map((xi, i) => `${i ? 'L' : 'M'}${xi.toFixed(1)},${ys[i].toFixed(1)}`).join(' ');
    const zeroY = y(0);
    const area = days.length ? `${line} L${W},${zeroY} L0,${zeroY} Z` : '';
    return { xs, ys, line, area, zeroY };
  });

  async ngOnInit() {
    try {
      this.p.set(await this.api.projection());
      await this.loadSummary();
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  async loadSummary() {
    try { this.s.set(await this.api.summary(this.month)); } catch (e) { this.error.set(errorMessage(e)); }
  }

  hover(ev: MouseEvent) {
    const svg = ev.currentTarget as SVGSVGElement;
    const rect = svg.getBoundingClientRect();
    const n = this.p()?.days.length ?? 0;
    if (!n) return;
    const ratio = (ev.clientX - rect.left) / rect.width;
    this.hoverIdx.set(Math.max(0, Math.min(n - 1, Math.round(ratio * (n - 1)))));
  }
}
