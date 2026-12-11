import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../api.service';
import {
  addMonths, compact, daysInMonth, firstDay, isWeekend, lastDay, longDate, money, monthShort, monthShortYear, monthTitle,
  dayMonth, monthName, parseCents, weekdayShort,
} from '../fmt';
import { MovementRequest, Projection } from '../models';
import { Category, Entry, MovementChange, Store } from '../store';
import { Dialogs } from '../ui';
import { Tom, tomDoSaldo, tonsPorDia } from '../tom';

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
  values: Record<string, number>; balance: number | null; any: boolean; tom: Tom | null;
  /** botão de descrição de cada coluna: só nas células com lançamentos (faturas não) */
  notas?: Record<string, { tem: boolean; dica: string }>;
}

/** Nomes que a planilha dá sozinha quando o lançamento é criado sem descrição. */
const NOMES_PADRAO = new Set(['Entrada', 'Saída', 'Gasto do dia', 'Resgate', 'Compra no cartão', 'Transferência']);


@Component({
  selector: 'app-saldos',
  imports: [NgTemplateOutlet, FormsModule],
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

      <ng-template #legenda>
        <span class="legenda" aria-label="Cores do saldo previsto">
          <span><i class="tom-ok"></i>bom</span><span><i class="tom-alerta"></i>caindo muito</span><span><i class="tom-neg"></i>negativo</span>
        </span>
      </ng-template>

      <div class="tabelas">
        <div class="painel principal">
          @if (mode() === 'mensal') {
            <div class="painel-titulo"><h2>Resumo mensal</h2><span class="pilula">{{ rangeLabel() }}</span><ng-container [ngTemplateOutlet]="legenda" /></div>
          } @else {
            <div class="painel-titulo">
              <h2>{{ monthTitle(selected()) }}</h2><span class="pilula">{{ pill() }}</span>
              <span class="setas">
                <button (click)="step(-1)" [disabled]="selected() <= store.currentMonth()" aria-label="Mês anterior">‹</button>
                <button (click)="step(1)" aria-label="Próximo mês">›</button>
              </span>
              <ng-container [ngTemplateOutlet]="legenda" />
            </div>
          }
          <div class="cab">
            <span class="dia">{{ mode() === 'mensal' ? 'mês' : 'dia' }}</span>
            @for (c of cols; track c.key) { <span class="col"><i [style.background]="c.color"></i>{{ c.label }}</span> }
            <span class="col saldo-h">saldo previsto</span>
          </div>
          @for (r of rows(); track r.key) {
            <div class="linha" [class.hoje]="r.today" [class.fds]="r.weekend && !r.today">
              <span class="dia"><b>{{ r.label }}</b><small>{{ r.sub }}</small></span>
              @for (c of cols; track c.key) {
                @if (c.key === 'cartao' && pergunta()?.day === r.key) {
                  <span class="col celula-box">
                    <span class="celula fixa">{{ money(-pergunta()!.cents) }}</span>
                    <span class="pop-fundo" (click)="cancel()"></span>
                    <span class="pop pergunta" role="dialog" aria-label="Jogar para o fechamento do cartão?" (keydown.escape)="cancel()">
                      <b>Jogar para o fechamento do cartão?</b>
                      <small>Sim: entra na fatura e só sai da conta quando ela vence. Não: sai da conta neste dia.</small>
                      <span class="pop-botoes">
                        <button class="nao" (click)="confirmCard(false)" (keydown.n)="confirmCard(false)">Não</button>
                        <button class="sim" (click)="confirmCard(true)" (keydown.s)="confirmCard(true)">Sim</button>
                      </span>
                    </span>
                  </span>
                } @else if (editing()?.day === r.key && editing()?.cat === c.key) {
                  <span class="col celula-box">
                    @if (editing()!.items.length <= 1) {
                      <input class="celula" [value]="editing()!.initial" [disabled]="saving()" [attr.aria-label]="c.label + ' em ' + r.key"
                        (keydown.enter)="commit($any($event.target).value)" (keydown.escape)="cancel()"
                        (blur)="commit($any($event.target).value)" />
                    } @else {
                      <span class="pop-fundo" (click)="cancel()"></span>
                      <span class="pop" (keydown.escape)="cancel()">
                        @for (it of editing()!.items; track it.key) {
                          <span class="pop-linha">
                            <small [title]="it.title">{{ it.title }}</small>
                            <input class="celula" [value]="amount(it)" [disabled]="saving()" [attr.aria-label]="it.title"
                              (keydown.enter)="saveItem(it, $any($event.target).value)" (change)="saveItem(it, $any($event.target).value)" />
                            <button class="x" (click)="remove(it)" [disabled]="saving()" [attr.aria-label]="'Apagar ' + it.title">✕</button>
                          </span>
                        }
                        <span class="pop-linha">
                          <small>novo</small>
                          <input class="celula" value="" [disabled]="saving()" aria-label="novo valor"
                            (keydown.enter)="addItem($any($event.target).value)" (change)="addItem($any($event.target).value)" />
                          <button class="x" (click)="cancel()" aria-label="Fechar">✓</button>
                        </span>
                      </span>
                    }
                  </span>
                } @else {
                  <span class="col" [class.vazio]="!r.values[c.key]" [class.verde]="c.key === 'entrada' && r.values[c.key] > 0">
                    @if (r.notas?.[c.key]; as n) {
                      <button class="nota" [class.tem]="n.tem" [title]="n.dica" [attr.aria-label]="'Descrição: ' + n.dica"
                        (click)="abrirNota(r.key, c.key)"><svg viewBox="0 0 16 16" width="14" height="14" aria-hidden="true"><path d="M3 2.5h10A1.5 1.5 0 0 1 14.5 4v6A1.5 1.5 0 0 1 13 11.5H7.2L4.3 13.8a.5.5 0 0 1-.8-.4v-1.9H3A1.5 1.5 0 0 1 1.5 10V4A1.5 1.5 0 0 1 3 2.5Z" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path class="linhas" d="M4.8 5.8h6.4M4.8 8.2h4.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/></svg></button>
                    }
                    @if (mode() !== 'mensal') {
                      <span class="editavel" role="button" tabindex="0" (click)="edit(r.key, c.key)" (keydown.enter)="edit(r.key, c.key)">
                        {{ r.values[c.key] ? money(r.values[c.key]) : '—' }}
                      </span>
                    } @else {
                      {{ r.values[c.key] ? money(r.values[c.key]) : '—' }}
                    }
                  </span>
                }
              }
              <span class="col saldo" [class]="r.tom ? 'tom-' + r.tom : ''" [attr.data-tom]="r.tom">{{ r.balance === null ? '—' : money(r.balance) }}</span>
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
              <span class="col saldo" [class]="t.tom ? 'tom-' + t.tom : ''" [attr.data-tom]="t.tom">{{ t.balance === null ? '—' : money(t.balance) }}</span>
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
                <div class="linha" [class.fds]="r.weekend">
                  <span class="dia"><b>{{ r.label }}</b><small>{{ r.sub }}</small></span>
                  <span class="col" [class.vazio]="!r.values['in']" [class.verde]="r.values['in'] > 0">{{ r.values['in'] ? money(r.values['in']) : '—' }}</span>
                  <span class="col" [class.vazio]="!r.values['out']">{{ r.values['out'] ? money(r.values['out']) : '—' }}</span>
                  <span class="col saldo" [class]="r.tom ? 'tom-' + r.tom : ''" [attr.data-tom]="r.tom">{{ r.balance === null ? '—' : money(r.balance) }}</span>
                </div>
              } @empty {
                <div class="vazio-lista">Nenhum movimento previsto</div>
              }
            </div>
          }
        </div>
      </div>
    </div>
    @if (nota(); as n) {
      <div class="fundo-dialogo" (click)="fecharNota()">
        <form class="dialogo" (click)="$event.stopPropagation()" (keydown.escape)="fecharNota()" (ngSubmit)="salvarNota()">
          <div class="topo">
            <h2>Descrição</h2><span class="spacer"></span>
            <button type="button" class="fechar" (click)="fecharNota()" aria-label="Fechar">✕</button>
          </div>
          <p class="nota-sub">{{ n.rotulo }}</p>
          @for (it of n.itens; track it.entry.key; let i = $index) {
            <label class="campo">
              <span>{{ n.itens.length > 1 ? money(it.entry.signedCents) + ' · ' + it.entry.subtitle : it.entry.subtitle }}</span>
              <textarea class="nota-texto" rows="3" maxlength="200" [value]="it.texto" placeholder="Ex.: aluguel de dezembro"
                [attr.aria-label]="'Descrição de ' + money(it.entry.signedCents)"
                (input)="it.texto = $any($event.target).value" (keydown.enter)="enterNota($event)"></textarea>
            </label>
          }
          <div class="acoes">
            <button type="button" class="btn secundario" (click)="fecharNota()">Cancelar</button>
            <button type="submit" class="btn primario">Salvar</button>
          </div>
        </form>
      </div>
    }
    @if (aviso(); as a) { <div class="aviso" [class.erro]="a.erro">{{ a.texto }}</div> }
  `,
  styles: `
    .meses { padding: 16px 20px 12px; display: flex; flex-direction: column; gap: 12px; }
    .meses-topo { display: flex; align-items: center; }
    .meses-topo .titulo { font-weight: 600; font-size: 14px; }
    .meses-topo .dica { font-size: 12px; color: var(--texto-suave); }
    .barras { display: flex; gap: 8px; align-items: flex-end; }
    .barra { flex: 1 0 0; min-width: 1px; display: flex; flex-direction: column; align-items: center; gap: 6px; padding: 6px 0; border: 0; border-radius: 8px; background: none; }
    .barra:hover { background: var(--superficie-sutil); }
    .barra .v { font-family: var(--num); font-weight: 500; font-size: 11px; color: var(--texto-suave); }
    .barra .area { height: 44px; width: 28px; display: flex; align-items: flex-end; }
    .barra .b { width: 28px; border-radius: 4px; background: var(--barra); }
    .barra .m { font-size: 12px; }
    .barra.neg .v { color: var(--negativo); } .barra.neg .b { background: var(--negativo); }
    .barra.sel, .barra.sel:hover { background: var(--marca-suave); }
    .barra.sel .v, .barra.sel .m { color: var(--marca); } .barra.sel .m { font-weight: 600; } .barra.sel .b { background: var(--marca); }
    .setas { display: flex; gap: 2px; margin-left: 2px; }
    .setas button { width: 26px; height: 24px; border: 0; border-radius: 7px; background: none; font-weight: 500; font-size: 15px; line-height: 1;
      color: var(--texto-suave); display: flex; align-items: center; justify-content: center; }
    .setas button:hover:not(:disabled) { background: var(--superficie-sutil); color: var(--texto); }
    .setas button:disabled { opacity: .35; cursor: default; }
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
    .linha .dia b { font-family: var(--num); font-weight: 600; font-size: 14px; }
    .linha .dia small { font-size: 11px; color: var(--texto-apagado); }
    .linha .col { font-family: var(--num); font-weight: 500; font-size: 14px; }
    .linha .col.vazio { color: var(--vazio); }
    .linha .col.saldo { font-weight: 600; }
    .lateral .linha .col { font-size: 12px; } .lateral .linha .col.vazio { font-size: 14px; font-weight: 400; }
    .linha.fds { background: var(--superficie-sutil); }
    .lateral .linha.fds { background: #fbfbf9; }
    .linha.hoje { background: var(--marca-suave); }
    .linha.hoje .dia b, .linha.hoje .dia small { color: var(--marca); font-weight: 600; }
    /* Cor do saldo previsto (issue #20): só uma faixa na coluna de saldo, junto do valor; a linha não muda de fundo. */
    .cab .saldo-h { font-weight: 600; color: var(--texto); }
    .col.saldo { align-self: stretch; margin-right: -20px; padding-right: 20px; --faixa: 150px; }
    .lateral .col.saldo { --faixa: 100%; }
    .col.saldo.tom-ok, .col.saldo.tom-alerta, .col.saldo.tom-neg { background: linear-gradient(to left, var(--tom) var(--faixa), transparent var(--faixa)); }
    .tom-ok { --tom: var(--saldo-ok); } .tom-alerta { --tom: var(--saldo-alerta); } .tom-neg { --tom: var(--saldo-neg); }
    .legenda { margin-left: auto; display: flex; gap: 14px; font-size: 12px; color: var(--texto-suave); white-space: nowrap; }
    .legenda i { display: inline-block; width: 14px; height: 10px; border-radius: 3px; margin-right: 6px; vertical-align: -1px; background: var(--tom); }
    .rodape { background: var(--superficie-sutil); height: 44px; }
    .rodape .dia { font-weight: 600; font-size: 12px; color: var(--texto-suave); }
    .rodape .col { font-family: var(--num); font-weight: 600; font-size: 13px; }
    .lateral .painel > .linha:last-child { border-bottom: 0; }
    .editavel { cursor: text; padding: 4px 6px; margin-right: -6px; border-radius: 6px; }
    .editavel:hover, .editavel:focus-visible { background: rgba(15, 107, 79, .08); color: var(--marca); outline: 0; }
    .celula-box { position: relative; }
    .celula { width: 112px; height: 28px; text-align: right; font-family: var(--num); font-size: 14px; font-weight: 500;
      border: 1px solid var(--marca); border-radius: 6px; padding: 0 6px; margin-right: -6px; outline: 0; background: var(--superficie); color: var(--texto); }
    .pop { position: absolute; right: -6px; top: -8px; z-index: 30; display: flex; flex-direction: column; gap: 6px; padding: 8px;
      background: var(--superficie); border: 1px solid var(--borda); border-radius: 10px; box-shadow: 0 12px 32px rgba(0,0,0,.12); }
    .pop-fundo { position: fixed; inset: 0; z-index: 29; }
    .pop-linha { display: flex; align-items: center; gap: 6px; }
    .pop-linha small { width: 110px; font-family: var(--sans); font-size: 12px; color: var(--texto-suave); text-align: left; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .pop-linha .celula { margin: 0; }
    .celula.fixa { display: inline-flex; align-items: center; justify-content: flex-end; }
    .pop.pergunta { width: 260px; top: 34px; gap: 8px; padding: 12px; text-align: left; white-space: normal; font-family: var(--sans); }
    .pop.pergunta b { font-size: 13px; font-weight: 600; color: var(--texto); }
    .pop.pergunta small { font-size: 12px; line-height: 1.4; color: var(--texto-suave); }
    .pop-botoes { display: flex; justify-content: flex-end; gap: 6px; }
    .pop-botoes button { height: 30px; padding: 0 14px; border-radius: 8px; font-size: 13px; font-weight: 600; border: 1px solid var(--borda); background: var(--superficie); color: var(--texto); }
    .pop-botoes .sim { background: var(--marca); border-color: var(--marca); color: #fff; }
    .pop-botoes button:focus-visible { outline: 2px solid var(--marca); outline-offset: 2px; }
    .x { border: 0; background: none; padding: 0 2px; font-size: 12px; color: var(--texto-apagado); }
    .x:hover { color: var(--negativo); }
    .linha .col:has(.nota) { gap: 6px; }
    .nota { flex: none; width: 24px; height: 24px; padding: 0; border: 0; border-radius: 7px; background: none; color: var(--texto-apagado);
      display: inline-flex; align-items: center; justify-content: center; opacity: .55; }
    .nota svg { display: block; }
    .nota :is(.linhas) { opacity: 0; }
    .linha:hover .nota { opacity: 1; }
    .nota:hover, .nota:focus-visible { opacity: 1; background: var(--superficie-sutil); color: var(--texto); outline: 0; }
    .nota.tem { opacity: 1; color: var(--marca); }
    .nota.tem :is(.linhas) { opacity: 1; }
    .nota-sub { margin-top: -10px; font-size: 13px; color: var(--texto-suave); }
    .nota-texto { width: 100%; resize: vertical; min-height: 64px; padding: 10px 12px; border-radius: 10px; border: 1px solid var(--borda);
      background: var(--superficie); font-family: var(--sans); font-size: 14px; outline: 0; }
    .nota-texto:focus { border: 1.5px solid var(--marca); padding: 9.5px 11.5px; }
    .aviso { position: fixed; left: 50%; bottom: 28px; transform: translateX(-50%); z-index: 40; padding: 10px 16px; border-radius: 10px;
      background: var(--texto); color: #fff; font-size: 13px; box-shadow: 0 12px 32px rgba(0,0,0,.18); }
    .aviso.erro { background: var(--negativo); }
  `,
})
export class SaldosPage {
  protected readonly store = inject(Store);
  private readonly api = inject(ApiService);
  private readonly dialogs = inject(Dialogs);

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
      // o mês atual aparece desde o dia 1, então a projeção começa no início do mês
      const from = start === this.store.currentMonth() ? firstDay(today.slice(0, 7)) : firstDay(start);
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

  /** Saldo de cada dia: o da API mais o que já foi lançado e a API ainda não confirmou. */
  private readonly balances = computed(() => {
    const shifts = this.store.pendingShifts();
    return new Map((this.proj()?.days ?? []).map((d) => [
      d.date, d.balanceCents + shifts.reduce((sum, x) => (x.date <= d.date ? sum + x.cents : sum), 0),
    ]));
  });
  /** Cor de cada dia da projeção (vermelho, amarelo, verde). */
  private readonly tons = computed(() => tonsPorDia(this.balances()));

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
      return 'mês atual';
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
          tom: this.tons().get(lastDay(pm.month)) ?? tomDoSaldo(pm.endBalanceCents, null),
        };
      });
    }
    const month = this.selected();
    if (!month) return [];
    const byDay = this.byDay(month);
    const out: Row[] = [];
    for (let d = 1; d <= daysInMonth(month); d++) {
      const iso = `${month}-${String(d).padStart(2, '0')}`;
      const entries = byDay.get(iso) ?? [];
      const values = this.sum(entries);
      const any = Object.values(values).some((v) => v !== 0);
      if (this.mode() === 'movimento' && !any && iso !== today) continue;
      out.push({
        key: iso, label: String(d), sub: iso === today ? 'hoje' : weekdayShort(iso), today: iso === today,
        weekend: isWeekend(iso), values, balance: balances.get(iso) ?? null, any, tom: this.tons().get(iso) ?? null,
        notas: this.notas(entries),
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
    const last = this.mode() === 'mensal' ? rows[rows.length - 1].tom : this.tons().get(lastDay(this.selected())) ?? rows[rows.length - 1].tom;
    return { values, balance, tom: last ?? (balance === null ? null : tomDoSaldo(balance, null)) };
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
          values: { in: inc, out: outc }, balance: balances.get(iso) ?? null, any: true, tom: this.tons().get(iso) ?? null,
        });
      }
      out.push({ month, rows, pill: month === addMonths(this.store.currentMonth(), 1) ? 'projeção · só dias com movimento' : 'projeção' });
    }
    return out;
  });

  // ---------- Descrição dos lançamentos (botão de comentário ao lado do valor) ----------
  protected readonly nota = signal<{ rotulo: string; itens: { entry: Entry; texto: string }[] } | null>(null);

  /** O texto que o usuário deu ao lançamento; os nomes automáticos ("Saída", "Entrada"...) contam como sem descrição. */
  private textoNota(e: Entry): string {
    const m = e.movement;
    const d = m?.description?.trim() ?? '';
    if (!m || !d || NOMES_PADRAO.has(d)) return '';
    // economias criadas pela planilha ganham o nome do destino
    if (m.kind === 'TRANSFER') {
      const nomes = [m.accountId, m.destinationAccountId].map((id) => this.store.accounts().find((a) => a.id === id)?.name);
      if (nomes.includes(d)) return '';
    }
    return d;
  }

  private editaveis(items: Entry[]): boolean {
    return items.length > 0 && items.every((e) => e.movement && !e.invoice && !e.movement.paidInvoiceId);
  }

  private notas(entries: Entry[]): Row['notas'] {
    const out: NonNullable<Row['notas']> = {};
    for (const c of COLS) {
      const items = entries.filter((e) => e.category === c.key);
      if (!this.editaveis(items)) continue;
      const textos = items.map((e) => this.textoNota(e)).filter(Boolean);
      out[c.key] = { tem: textos.length > 0, dica: textos.length ? textos.join(' · ') : 'Adicionar descrição' };
    }
    return out;
  }

  abrirNota(day: string, cat: Category) {
    const items = this.cellItems(day, cat);
    if (!this.editaveis(items)) return;
    const col = COLS.find((c) => c.key === cat)!;
    this.editing.set(null);
    this.nota.set({
      rotulo: `${col.label.charAt(0).toUpperCase() + col.label.slice(1)} · ${longDate(day).toLowerCase()}`,
      itens: items.map((entry) => ({ entry, texto: this.textoNota(entry) })),
    });
    setTimeout(() => document.querySelector<HTMLTextAreaElement>('textarea.nota-texto')?.focus());
  }

  fecharNota() { this.nota.set(null); }

  /** Enter salva; Shift+Enter pula linha. */
  enterNota(ev: Event) {
    if ((ev as KeyboardEvent).shiftKey) return;
    ev.preventDefault();
    this.salvarNota();
  }

  async salvarNota() {
    const n = this.nota();
    if (!n) return;
    const mudou = n.itens.filter((it) => it.texto.trim() !== this.textoNota(it.entry));
    if (mudou.some((it) => this.store.isDraft(it.entry.movement!))) return this.toast('Ainda salvando este valor, tente de novo em um instante', true);
    this.nota.set(null);
    for (const it of mudou) {
      const m = it.entry.movement!;
      // sem descrição volta ao nome automático (a API exige um nome)
      const description = it.texto.trim().slice(0, 200) || this.nomePadrao(it.entry);
      const body: MovementRequest = {
        kind: m.kind, status: m.status, amountCents: m.amountCents, occurredOn: m.occurredOn, description,
        accountId: m.accountId, cardId: m.cardId, destinationAccountId: m.destinationAccountId, tagIds: m.tagIds,
      };
      await this.run({
        remove: [m], add: [this.store.draft(body, m)],
        write: () => this.api.updateMovement(m.id, body),
        confirmed: (updated) => [updated],
      }, true);
    }
    if (mudou.length) this.toast(mudou.every((it) => it.texto.trim()) ? 'Descrição salva' : 'Descrição apagada', false);
  }

  private nomePadrao(e: Entry): string {
    const m = e.movement!;
    if (e.category === 'entrada') return 'Entrada';
    if (e.category === 'diario') return 'Gasto do dia';
    if (e.category === 'economia') {
      const resgate = e.signedCents > 0;
      if (resgate) return 'Resgate';
      return this.store.accounts().find((a) => a.id === m.destinationAccountId)?.name ?? 'Transferência';
    }
    return m.kind === 'TRANSFER' ? 'Transferência' : m.kind === 'INCOME' ? 'Entrada' : 'Saída';
  }

  // ---------- Edição direta das células (como numa planilha) ----------
  protected readonly editing = signal<{ day: string; cat: Category; items: Entry[]; initial: string } | null>(null);
  protected readonly saving = signal(false);
  /** Valor novo na coluna do cartão esperando a resposta: vai para a fatura (sim) ou sai da conta no dia (não)? */
  protected readonly pergunta = signal<{ day: string; cents: number; description: string | null } | null>(null);
  protected readonly aviso = signal<{ texto: string; erro: boolean } | null>(null);
  private avisoTimer: ReturnType<typeof setTimeout> | undefined;

  /** Lançamentos da célula que dá para editar (faturas não: abrem a fatura). */
  private cellItems(day: string, cat: Category): Entry[] {
    return (this.byDay(day.slice(0, 7)).get(day) ?? []).filter((e) => e.category === cat);
  }

  protected amount(e: Entry): string {
    const v = e.category === 'economia' && e.signedCents > 0 ? -e.movement!.amountCents : e.movement!.amountCents;
    return (v / 100).toFixed(2).replace('.', ',').replace('-', '−');
  }

  edit(day: string, cat: Category) {
    if (this.mode() === 'mensal' || this.saving()) return;
    const items = this.cellItems(day, cat);
    const fatura = items.find((e) => e.invoice || e.movement?.paidInvoiceId);
    if (fatura) {
      const cardId = fatura.invoice?.cardId ?? this.store.invoiceById().get(fatura.movement!.paidInvoiceId!)?.cardId;
      if (cardId) this.dialogs.invoice.set(cardId);
      return;
    }
    this.editing.set({ day, cat, items, initial: items.length === 1 ? this.amount(items[0]) : '' });
    setTimeout(() => document.querySelector<HTMLInputElement>('input.celula')?.select());
  }

  cancel() { this.editing.set(null); this.pergunta.set(null); }

  /** Campo único: célula vazia cria, célula com um lançamento edita; apagar o valor apaga o lançamento. */
  async commit(text: string) {
    const cell = this.editing();
    if (!cell || this.saving() || this.pergunta()) return;
    const raw = (text ?? '').trim();
    const item = cell.items[0];
    if (!item) {
      if (!raw) return this.cancel();
      return this.addItem(raw, true);
    }
    if (!raw) return this.remove(item, true);
    if (raw === cell.initial) return this.cancel();
    return this.saveItem(item, raw, true);
  }

  private parse(raw: string): { cents: number; description: string | null } | null {
    const match = raw.trim().match(/^([+\-−]?\s*(?:R\$\s*)?[\d.,]+)\s*(.*)$/);
    const cents = match ? parseCents(match[1].replace('−', '-').replace(/\s/g, '')) : NaN;
    if (!match || !cents || Number.isNaN(cents)) return null;
    return { cents, description: match[2].trim() || null };
  }

  async saveItem(e: Entry, raw: string, close = false) {
    const m = e.movement;
    if (!m || this.saving()) return;
    if (!raw.trim()) return this.remove(e, close);
    const v = this.parse(raw);
    if (!v) return this.toast('Valor inválido', true);
    let accountId = m.accountId;
    let destinationAccountId = m.destinationAccountId;
    // economias: valor negativo é resgate (da reserva para a conta)
    if (m.kind === 'TRANSFER' && (v.cents < 0) !== (e.signedCents > 0)) [accountId, destinationAccountId] = [destinationAccountId, accountId];
    if (Math.abs(v.cents) === m.amountCents && accountId === m.accountId && !v.description) return close ? this.cancel() : undefined;
    if (this.store.isDraft(m)) return this.toast('Ainda salvando este valor, tente de novo em um instante', true);
    const body: MovementRequest = {
      kind: m.kind, status: m.status, amountCents: Math.abs(v.cents), occurredOn: m.occurredOn,
      description: v.description ?? m.description, accountId, cardId: m.cardId, destinationAccountId, tagIds: m.tagIds,
    };
    await this.run({
      remove: [m], add: [this.store.draft(body, m)],
      write: () => this.api.updateMovement(m.id, body),
      confirmed: (updated) => [updated],
    }, close);
  }

  async remove(e: Entry, close = false) {
    const m = e.movement;
    if (!m || this.saving()) return;
    if (this.store.isDraft(m)) return this.toast('Ainda salvando este valor, tente de novo em um instante', true);
    await this.run({ remove: [m], write: () => this.api.deleteMovement(m.id), confirmed: () => [] }, close);
  }

  async addItem(raw: string, close = false) {
    const cell = this.editing();
    if (!cell || this.saving() || !raw.trim()) return;
    const v = this.parse(raw);
    if (!v) return this.toast('Valor inválido', true);
    if (cell.cat === 'cartao') {
      // antes de gravar, pergunta se a compra vai para a fatura ou sai da conta no próprio dia
      if (!this.store.cards().some((c) => !c.archived)) return this.toast('Cadastre um cartão antes', true);
      this.editing.set(null);
      this.pergunta.set({ day: cell.day, cents: v.cents, description: v.description });
      setTimeout(() => document.querySelector<HTMLButtonElement>('.pop.pergunta .sim')?.focus());
      return;
    }
    const body = await this.newBody(cell.day, cell.cat, v.cents, v.description);
    if (!body) return;
    await this.run({
      add: [this.store.draft(body)],
      write: () => this.api.createMovement(body),
      confirmed: (list) => list,
    }, close);
  }

  /** Resposta da pergunta do cartão: sim grava a compra no cartão (vai para a fatura); não cobra da conta do cartão no dia. */
  async confirmCard(fechamento: boolean) {
    const p = this.pergunta();
    if (!p || this.saving()) return;
    this.pergunta.set(null);
    const card = this.store.cards().find((c) => !c.archived);
    if (!card) return this.toast('Cadastre um cartão antes', true);
    const base = { amountCents: Math.abs(p.cents), occurredOn: p.day, tagIds: [] as string[] };
    const body: MovementRequest = fechamento
      ? { ...base, kind: 'EXPENSE', cardId: card.id, description: p.description ?? 'Compra no cartão' }
      : { ...base, kind: 'EXPENSE', accountId: card.paymentAccountId, description: p.description ?? (/^cart[aã]o/i.test(card.name) ? `Compra no ${card.name}` : `Compra no cartão ${card.name}`) };
    const created = await this.run({
      add: [this.store.draft(body)],
      write: () => this.api.createMovement(body),
      confirmed: (list) => list,
    }, true);
    if (!created) return;
    if (fechamento) {
      const inv = created[0]?.invoiceId ? this.store.invoiceById().get(created[0].invoiceId) : undefined;
      this.toast(`Compra no cartão: entra na fatura${inv ? ' que vence ' + dayMonth(inv.dueDate) : ''}`, false);
    } else {
      this.toast(`Cobrado no dia ${dayMonth(p.day)}, direto da conta`, false);
    }
  }

  /** Para onde vai um valor novo de cada coluna. */
  private async newBody(day: string, cat: Category, cents: number, description: string | null): Promise<MovementRequest | null> {
    const accounts = this.store.accounts().filter((a) => !a.archived);
    const main = accounts.find((a) => a.type === 'CHECKING') ?? accounts.find((a) => a.type !== 'RESERVE' && a.type !== 'WALLET');
    const base = { amountCents: Math.abs(cents), occurredOn: day, tagIds: [] as string[] };
    if (!main) { this.toast('Cadastre uma conta antes', true); return null; }
    if (cat === 'entrada') return { ...base, kind: 'INCOME', accountId: main.id, description: description ?? 'Entrada' };
    if (cat === 'saida') return { ...base, kind: 'EXPENSE', accountId: main.id, description: description ?? 'Saída' };
    if (cat === 'diario') {
      // diários saem da carteira; cria uma se ainda não existir
      let wallet = accounts.find((a) => a.type === 'WALLET');
      if (!wallet) {
        wallet = await this.api.saveAccount({ name: 'Carteira', type: 'WALLET', initialBalanceCents: 0, archived: false });
        await this.store.reload();
      }
      return { ...base, kind: 'EXPENSE', accountId: wallet.id, description: description ?? 'Gasto do dia' };
    }
    if (cat === 'economia') {
      const reserve = accounts.find((a) => a.type === 'RESERVE');
      if (!reserve) { this.toast('Crie um destino na tela Economias antes', true); return null; }
      const resgate = cents < 0;
      return {
        ...base, kind: 'TRANSFER', accountId: resgate ? reserve.id : main.id, destinationAccountId: resgate ? main.id : reserve.id,
        description: description ?? (resgate ? 'Resgate' : reserve.name),
      };
    }
    const card = this.store.cards().find((c) => !c.archived);
    if (!card) { this.toast('Cadastre um cartão antes', true); return null; }
    return { ...base, kind: 'EXPENSE', cardId: card.id, description: description ?? 'Compra no cartão' };
  }

  /**
   * Grava sem fazer a tela esperar: o valor e o saldo mudam na hora (Store.mutate), a célula fecha e a API
   * confirma em segundo plano. Se a gravação falhar, a mudança é desfeita e aparece o aviso.
   */
  private async run<T>(change: MovementChange<T>, close: boolean): Promise<T | undefined> {
    const done = this.store.mutate({ ...change, refresh: () => this.refreshProjection() });
    const cell = this.editing();
    if (close || !cell) this.editing.set(null);
    else {
      const items = this.cellItems(cell.day, cell.cat);
      this.editing.set(items.length > 1 ? { ...cell, items } : null);
    }
    try {
      return await done;
    } catch (e) {
      this.toast(errorMessage(e), true);
      return undefined;
    }
  }

  private async refreshProjection() {
    const p = this.proj();
    if (p) this.proj.set(await this.api.projection(p.from, p.to));
  }

  private toast(texto: string, erro: boolean) {
    this.aviso.set({ texto, erro });
    clearTimeout(this.avisoTimer);
    this.avisoTimer = setTimeout(() => this.aviso.set(null), erro ? 4000 : 3000);
  }

  /** Setas ao lado do título: vai para o mês anterior ou o próximo, puxando o período junto se precisar. */
  step(n: number) {
    const m = addMonths(this.selected(), n);
    if (m < this.store.currentMonth()) return;
    if (m < this.start() || m > addMonths(this.start(), 11)) this.start.set(m < this.start() ? m : addMonths(m, -11));
    this.selected.set(m);
  }

  shift(n: number) {
    const s = addMonths(this.start(), n);
    if (s < this.store.currentMonth()) return;
    this.start.set(s);
    this.selected.set(s);
  }
}
