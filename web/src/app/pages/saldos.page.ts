import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Component, computed, effect, inject, signal } from '@angular/core';
import { invoiceName } from '../bank';
import { ApiService, errorMessage } from '../api.service';
import {
  addMonths, compact, daysInMonth, firstDay, isWeekend, lastDay, longDate, money, monthShort, monthShortYear, monthTitle,
  dayMonth, monthName, monthShortYY, MONTHS, parseCents, weekdayShort,
} from '../fmt';
import { Card, Movement, MovementRequest, Projection } from '../models';
import { Category, Entry, MovementChange, Store } from '../store';
import { Dialogs } from '../ui';
import { AvatarMenu, Viewport } from '../mobile';
import { Tom, tomDoSaldo, tonsPorDia } from '../tom';

type Mode = 'dia' | 'movimento' | 'mensal';
const COLS: { key: Category; label: string; nome: string; color: string }[] = [
  { key: 'entrada', label: 'entradas', nome: 'Entradas', color: 'var(--entradas)' },
  { key: 'saida', label: 'saídas', nome: 'Saídas', color: 'var(--saidas)' },
  { key: 'diario', label: 'diários', nome: 'Diários', color: 'var(--diarios)' },
  { key: 'economia', label: 'economias', nome: 'Economias', color: 'var(--economias)' },
  { key: 'cartao', label: 'cartão', nome: 'Cartão', color: 'var(--cartao)' },
];

interface Row {
  key: string; label: string; sub: string; today: boolean; weekend: boolean;
  values: Record<string, number>; balance: number | null; any: boolean; tom: Tom | null;
  /** botão de descrição de cada coluna: só nas células com lançamentos (faturas não) */
  notas?: Record<string, { tem: boolean; dica: string }>;
  /** compras no crédito feitas no dia: só informação, o saldo cai no vencimento da fatura */
  credito?: Credito;
}

interface Credito { cents: number; dica: string }

/** Um lançamento no popup da célula; sem `entry` é um novo, a criar ao salvar. */
/** `fatura` vale para compras no cartão novas; `retirada` para economias novas (da reserva para a conta). */
interface ItemCelula {
  id: string; entry: Entry | null; valor: string; texto: string; apagado: boolean; fatura: boolean; retirada: boolean;
  /** compra no crédito: quando ela sai do saldo (ex.: "sai na fatura de 15/jan") */
  credito?: string;
}
interface Celula {
  day: string; cat: Category; titulo: string; data: string; saldo: number | null; legenda: string; adicionar: string;
  cor: string; corSuave: string; simbolo: string; itens: ItemCelula[];
}
const PLURAL: Record<Category, string> = { entrada: 'Entradas', saida: 'Saídas', diario: 'Diários', economia: 'Economias', cartao: 'Cartão', neutro: 'Transferências' };
const SINGULAR: Record<Category, string> = { entrada: 'entrada', saida: 'saída', diario: 'diário', economia: 'economia', cartao: 'compra no cartão', neutro: 'transferência' };
const SIMBOLO: Record<Category, string> = { entrada: '+', saida: '−', diario: 'd', economia: 'r', cartao: 'c', neutro: '⇄' };

/** Nomes que a planilha dá sozinha quando o lançamento é criado sem descrição. */
const NOMES_PADRAO = new Set(['Entrada', 'Saída', 'Gasto do dia', 'Resgate', 'Compra no cartão', 'Transferência']);


@Component({
  selector: 'app-saldos',
  styleUrl: './saldos.mobile.css',
  imports: [NgTemplateOutlet, FormsModule, AvatarMenu],
  template: `
    @if (vp.mobile()) {
      <!-- Celular: a tela de Saldos do app iOS (issue #20). Topo fixo com o mês, cartão verde e a tabela de dias. -->
      <div class="m-saldos">
        <div class="m-topo">
          <button class="m-seta" (click)="mStep(-1)" [disabled]="selected() <= mPrimeiro()" aria-label="Mês anterior">
            <svg viewBox="0 0 12 20" aria-hidden="true"><path d="M9 3 2.5 10 9 17" /></svg>
          </button>
          <label class="m-mes">
            <span>{{ monthShortYY(selected() || store.currentMonth()) }}</span>
            <select [ngModel]="selected()" (ngModelChange)="mIr($event)" aria-label="Escolher mês">
              @for (m of mMeses(); track m) { <option [value]="m">{{ monthTitle(m) }}</option> }
            </select>
          </label>
          <button class="m-seta" (click)="mStep(1)" [disabled]="selected() >= mUltimo()" aria-label="Próximo mês">
            <svg viewBox="0 0 12 20" aria-hidden="true"><path d="M3 3 9.5 10 3 17" /></svg>
          </button>
          <span class="spacer"></span>
          <button class="m-hoje" (click)="mIrParaHoje(true)" aria-label="Voltar para hoje"><i></i><b>{{ mDiaHoje() }}</b></button>
          <app-avatar-menu />
        </div>

        @if (store.today(); as t) {
          <div class="m-diario">
            <p class="r">Diário disponível</p>
            <p class="v"><b>{{ money(t.dailyAvailableCents) }}</b><span>/dia</span></p>
            <div class="m-stats">
              <div><small>Saldo hoje</small><b>{{ money(t.balanceTodayCents) }}</b></div>
              <div><small>Fim do mês</small><b>{{ money(t.endOfMonthBalanceCents) }}</b></div>
              <div><small>Meta de sobra</small><b>{{ money(t.savingsGoalCents) }}</b></div>
            </div>
          </div>
        } @else if (store.loaded()) {
          <div class="erro">Não consegui carregar o saldo de hoje.</div>
        } @else {
          <div class="carregando">Carregando…</div>
        }

        <div class="m-tabela">
          <div class="m-cab">
            <span class="m-cab-dia">dia</span>
            <label class="m-filtro">
              @if (mFiltroCol(); as c) {
                <span class="glifo ativo pequeno" [style.--cor]="c.color">
                  <ng-container [ngTemplateOutlet]="glifo" [ngTemplateOutletContext]="{ $implicit: c.key }" />
                </span>
                <span>{{ c.label }}</span>
              } @else {
                <svg class="todas" viewBox="0 0 10 10" aria-hidden="true"><circle cx="5" cy="1.8" r="1.8"/><circle cx="1.8" cy="5" r="1.8"/><circle cx="8.2" cy="5" r="1.8"/><circle cx="5" cy="8.2" r="1.8"/></svg>
                <span>todas</span>
              }
              <svg class="chev" viewBox="0 0 10 6" aria-hidden="true"><path d="M1 1l4 4 4-4" /></svg>
              <select [ngModel]="mFiltro()" (ngModelChange)="mFiltro.set($event)" aria-label="Filtrar categoria">
                <option value="">Todas</option>
                @for (c of cols; track c.key) { <option [value]="c.key">{{ c.nome }}</option> }
              </select>
            </label>
            <span class="spacer"></span>
            <b class="m-cab-saldo">saldo previsto</b>
          </div>
          @for (r of rows(); track r.key) {
            <div class="m-dia" [attr.data-dia]="r.key">
              <div class="m-num" [class.hoje]="r.today">
                <b>{{ r.label }}</b><small>{{ weekdayShort(r.key) }}</small>
              </div>
              <div class="m-cats">
                @for (c of mCols(); track c.key) {
                  <button class="m-cat" (click)="mTocar(r.key, c.key, r.values[c.key])"
                    [attr.aria-label]="c.nome + ', ' + money(r.values[c.key] || 0)">
                    <span class="glifo" [class.ativo]="!!r.values[c.key]" [style.--cor]="c.color">
                      <ng-container [ngTemplateOutlet]="glifo" [ngTemplateOutletContext]="{ $implicit: c.key }" />
                    </span>
                    <span class="spacer"></span>
                    @if (r.notas?.[c.key]?.tem) {
                      <svg class="m-nota" viewBox="0 0 16 16" aria-label="tem descrição"><path d="M3 2.5h10A1.5 1.5 0 0 1 14.5 4v6A1.5 1.5 0 0 1 13 11.5H7.2L4.3 13.8a.5.5 0 0 1-.8-.4v-1.9H3A1.5 1.5 0 0 1 1.5 10V4A1.5 1.5 0 0 1 3 2.5Z"/><path d="M4.8 5.8h6.4M4.8 8.2h4.2"/></svg>
                    }
                    @if (c.key === 'cartao' && r.credito; as cr) {
                      <span class="m-credito" [attr.aria-label]="cr.dica"><svg class="ic-cartao" viewBox="0 0 16 16" width="12" height="12" aria-hidden="true"><rect x="1.5" y="3.5" width="13" height="9" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.3"/><path d="M1.5 6.5h13" stroke="currentColor" stroke-width="1.6"/></svg> {{ money(-cr.cents) }}</span>
                    }
                    <span class="v" [class.zero]="!r.values[c.key]" [class.verde]="c.key === 'entrada' && r.values[c.key] > 0">{{ money(r.values[c.key] || 0) }}</span>
                  </button>
                }
              </div>
              <div class="m-saldo" [class]="r.tom ? 'tom-' + r.tom : ''" [attr.data-tom]="r.tom">{{ r.balance === null ? '' : money(r.balance) }}</div>
            </div>
          }
        </div>
      </div>

      <ng-template #glifo let-k>
        @switch (k) {
          @case ('entrada') { <svg viewBox="0 0 10 10" aria-hidden="true"><path d="M7.5 2.5 2.5 7.5M2.5 3.5v4h4" /></svg> }
          @case ('saida') { <svg viewBox="0 0 10 10" aria-hidden="true"><path d="M2.5 7.5l5-5M3.5 2.5h4v4" /></svg> }
          @case ('diario') { D }
          @case ('economia') { E }
          @default { C }
        }
      </ng-template>
    } @else {
    <div class="pagina saldos">
      <div class="cabecalho">
        <div>
          <h1>Saldos</h1>
          <p class="sub">{{ hoje() }}</p>
        </div>
        <span class="spacer"></span>
        <div class="segmento">
          <button (click)="shift(-1)" aria-label="Meses anteriores">‹</button>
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
                <button (click)="step(-1)" aria-label="Mês anterior">‹</button>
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
                @if (c.key === 'economia' && pergunta()?.cat === 'economia' && pergunta()?.day === r.key) {
                  <span class="col celula-box">
                    <span class="celula fixa">{{ money(pergunta()!.cents, 'none') }}</span>
                    <span class="pop-fundo" (click)="cancel()"></span>
                    <span class="pop pergunta" role="dialog" aria-label="É uma retirada ou uma entrada?" (keydown.escape)="cancel()"
                      (keydown.r)="confirmEconomia(true)" (keydown.e)="confirmEconomia(false)">
                      <b>É uma retirada ou uma entrada?</b>
                      @if (reservas().length > 1) {
                        <select class="pop-destino" [ngModel]="pergunta()!.reserveId" (ngModelChange)="escolherDestino($event)" aria-label="Destino da economia"
                          (keydown.r)="$event.stopPropagation()" (keydown.e)="$event.stopPropagation()">
                          @for (a of reservas(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
                        </select>
                      }
                      <small>Entrada: sai da conta e vai para {{ nomeReserva(pergunta()!.reserveId) }}. Retirada: volta de {{ nomeReserva(pergunta()!.reserveId) }} para a conta.</small>
                      <span class="pop-botoes">
                        <button class="nao retirada" (click)="confirmEconomia(true)">Retirada</button>
                        <button class="sim entrada" (click)="confirmEconomia(false)">Entrada</button>
                      </span>
                    </span>
                  </span>
                } @else if (c.key === 'cartao' && pergunta()?.cat === 'cartao' && pergunta()?.day === r.key) {
                  <span class="col celula-box">
                    <span class="celula fixa">{{ money(-pergunta()!.cents) }}</span>
                    <span class="pop-fundo" (click)="cancel()"></span>
                    <span class="pop pergunta" role="dialog" aria-label="Jogar para o fechamento do cartão?" (keydown.escape)="cancel()">
                      <b>Jogar para o fechamento do cartão?</b>
                      <small>Sim: entra na fatura e só sai da conta quando ela vence. Não: fica na coluna do cartão e sai da conta neste dia.</small>
                      <span class="pop-botoes">
                        <button class="nao" (click)="confirmCard(false)" (keydown.n)="confirmCard(false)">Não</button>
                        <button class="sim" (click)="confirmCard(true)" (keydown.s)="confirmCard(true)">Sim</button>
                      </span>
                    </span>
                  </span>
                } @else if (editing()?.day === r.key && editing()?.cat === c.key) {
                  <span class="col celula-box">
                    <input class="celula" value="" [disabled]="saving()" [attr.aria-label]="c.label + ' em ' + r.key"
                      (keydown.enter)="commit($any($event.target).value)" (keydown.escape)="cancel()"
                      (blur)="commit($any($event.target).value)" />
                  </span>
                } @else {
                  <span class="col" [class.vazio]="!r.values[c.key]" [class.verde]="c.key === 'entrada' && r.values[c.key] > 0">
                    @if (r.notas?.[c.key]; as n) {
                      <button class="nota" [class.tem]="n.tem" [title]="n.dica" [attr.aria-label]="'Descrição: ' + n.dica"
                        (click)="abrirCelula(r.key, c.key, true)"><svg viewBox="0 0 16 16" width="14" height="14" aria-hidden="true"><path d="M3 2.5h10A1.5 1.5 0 0 1 14.5 4v6A1.5 1.5 0 0 1 13 11.5H7.2L4.3 13.8a.5.5 0 0 1-.8-.4v-1.9H3A1.5 1.5 0 0 1 1.5 10V4A1.5 1.5 0 0 1 3 2.5Z" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linejoin="round"/><path class="linhas" d="M4.8 5.8h6.4M4.8 8.2h4.2" stroke="currentColor" stroke-width="1.3" stroke-linecap="round"/></svg></button>
                    }
                    @if (c.key === 'cartao' && r.credito; as cr) {
                      <button class="credito" [title]="cr.dica" [attr.aria-label]="cr.dica" (click)="abrirCelula(r.key, 'cartao', false, creditoDoDia(r.key))">
                        <svg class="ic-cartao" viewBox="0 0 16 16" width="12" height="12" aria-hidden="true"><rect x="1.5" y="3.5" width="13" height="9" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.3"/><path d="M1.5 6.5h13" stroke="currentColor" stroke-width="1.6"/></svg>{{ money(-cr.cents) }}
                      </button>
                    }
                    @if (c.key === 'cartao' && r.credito && !r.values[c.key]) {
                      <!-- só o aviso: clicar nele abre a célula para lançar -->
                    } @else if (mode() !== 'mensal') {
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
    }
    @if (celula(); as d) {
      <div class="fundo-dialogo" (click)="fecharCelula()">
        <form class="dialogo largo celula-pop" (click)="$event.stopPropagation()" (keydown.escape)="fecharCelula()" (ngSubmit)="salvarCelula()"
          role="dialog" [attr.aria-label]="d.titulo">
          <div class="topo">
            <h2>{{ d.titulo }}</h2><span class="spacer"></span>
            <button type="button" class="fechar" (click)="fecharCelula()" aria-label="Fechar">✕</button>
          </div>
          <div class="dia-cab">
            <b>{{ d.data }}</b>
            @if (d.saldo !== null) { <small [class.neg]="d.saldo < 0">Saldo no fim do dia: {{ money(d.saldo) }}</small> }
          </div>
          <div class="dia-legenda"><span>{{ d.legenda }}</span><span>{{ contaItens(d) }}</span></div>
          <div class="dia-lista">
            @for (it of d.itens; track it.id) {
              <div class="dia-item" [class.apagado]="it.apagado" [class.novo]="!it.entry" [class.credito]="!!it.credito">
                @if (it.credito) {
                  <span class="dia-icone credito-icone" aria-hidden="true"><svg viewBox="0 0 16 16" width="16" height="16"><rect x="1.5" y="3.5" width="13" height="9" rx="1.8" fill="none" stroke="currentColor" stroke-width="1.3"/><path d="M1.5 6.5h13" stroke="currentColor" stroke-width="1.6"/></svg></span>
                } @else {
                  <span class="dia-icone" [style.color]="d.cor" [style.background]="d.corSuave">{{ d.simbolo }}</span>
                }
                <div class="dia-textos">
                  <textarea class="dia-desc" rows="1" maxlength="200" [value]="it.texto" [disabled]="it.apagado"
                    [placeholder]="it.entry ? 'Adicionar descrição' : 'Descrição (opcional)'" [attr.aria-label]="'Descrição'"
                    (input)="it.texto = $any($event.target).value; ajustarAltura($any($event.target))" (keydown.enter)="enterCelula($event)"></textarea>
                  @if (it.credito) {
                    <span class="credito-info"><b>crédito</b><small>{{ it.credito }} · {{ it.entry!.subtitle }}</small></span>
                  } @else if (it.entry) {
                    <small>{{ it.entry.subtitle }}</small>
                  } @else if (d.cat === 'cartao') {
                    <span class="dia-fatura" role="group" aria-label="Jogar para o fechamento do cartão?">
                      <button type="button" [class.ativo]="it.fatura" (click)="escolherFatura(it, true)">Na fatura</button>
                      <button type="button" [class.ativo]="!it.fatura" (click)="escolherFatura(it, false)">Sai da conta no dia</button>
                    </span>
                  } @else if (d.cat === 'economia') {
                    <span class="dia-fatura" role="group" aria-label="É uma retirada ou uma entrada?">
                      <button type="button" [class.ativo]="!it.retirada" (click)="escolherRetirada(it, false)">Entrada</button>
                      <button type="button" [class.ativo]="it.retirada" (click)="escolherRetirada(it, true)">Retirada</button>
                    </span>
                  } @else {
                    <small>novo lançamento</small>
                  }
                </div>
                <input class="dia-valor" inputmode="decimal" autocomplete="off" placeholder="0,00" [value]="it.valor" [disabled]="it.apagado"
                  [attr.aria-label]="'Valor'" (input)="it.valor = $any($event.target).value" (keydown.enter)="enterCelula($event)" />
                @if (it.apagado) {
                  <button type="button" class="dia-desfazer" (click)="apagarItem(it, false)">Desfazer</button>
                } @else {
                  <button type="button" class="dia-apagar" (click)="apagarItem(it, true)" [attr.aria-label]="'Apagar ' + (it.texto || 'lançamento')">
                    <svg viewBox="0 0 16 16" width="15" height="15" aria-hidden="true"><path d="M2.5 4h11M6.5 4V2.8h3V4M4 4l.7 9.2h6.6L12 4M6.8 6.5v4.5M9.2 6.5v4.5" fill="none" stroke="currentColor" stroke-width="1.3" stroke-linecap="round" stroke-linejoin="round"/></svg>
                  </button>
                }
              </div>
            }
          </div>
          <button type="button" class="dia-adicionar" (click)="novoItem()"><span aria-hidden="true">+</span> {{ d.adicionar }}</button>
          <div class="acoes">
            <button type="button" class="btn secundario" (click)="fecharCelula()">Cancelar</button>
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
    .celula.fixa { display: inline-flex; align-items: center; justify-content: flex-end; }
    .pop.pergunta { width: 260px; top: 34px; gap: 8px; padding: 12px; text-align: left; white-space: normal; font-family: var(--sans); }
    .pop.pergunta b { font-size: 13px; font-weight: 600; color: var(--texto); }
    .pop.pergunta small { font-size: 12px; line-height: 1.4; color: var(--texto-suave); }
    .pop-destino { height: 30px; border: 1px solid var(--borda); border-radius: 8px; padding: 0 8px; font-size: 13px; background: var(--superficie); color: var(--texto); }
    .pop-botoes { display: flex; justify-content: flex-end; gap: 6px; }
    .pop-botoes button { height: 30px; padding: 0 14px; border-radius: 8px; font-size: 13px; font-weight: 600; border: 1px solid var(--borda); background: var(--superficie); color: var(--texto); }
    .pop-botoes .sim { background: var(--marca); border-color: var(--marca); color: #fff; }
    .pop-botoes button:focus-visible { outline: 2px solid var(--marca); outline-offset: 2px; }
    .linha .col:has(.nota), .linha .col:has(.credito) { gap: 6px; }
    /* Compra no crédito no dia em que foi feita: só aviso, tracejado e apagado, porque o saldo só cai na fatura. */
    /* Estilo do crédito: roxo do cartão, fundo suave e borda tracejada, para não confundir com um valor que já saiu do saldo. */
    button.credito { flex: none; display: inline-flex; align-items: center; gap: 5px; height: 24px; padding: 0 8px;
      border: 1px dashed color-mix(in srgb, var(--cartao) 55%, transparent); border-radius: 999px; background: var(--cartao-suave);
      font-family: var(--num); font-size: 12px; font-weight: 600; color: var(--cartao); cursor: pointer; }
    button.credito small { font-family: var(--sans); font-size: 11px; font-weight: 500; color: color-mix(in srgb, var(--cartao) 75%, transparent); }
    button.credito .ic-cartao { flex: none; }
    button.credito:hover, button.credito:focus-visible { border-style: solid; border-color: var(--cartao); outline: 0; }
    .m-credito { display: inline-flex; align-items: center; gap: 4px; font-family: var(--num); font-size: 11px; font-weight: 600; color: var(--cartao);
      background: var(--cartao-suave); border: 1px dashed color-mix(in srgb, var(--cartao) 55%, transparent); border-radius: 999px; padding: 1px 7px; margin-right: 6px; white-space: nowrap; }
    .dia-item.credito { background: color-mix(in srgb, var(--cartao-suave) 60%, var(--superficie)); box-shadow: inset 3px 0 0 var(--cartao); }
    .credito-icone { color: var(--cartao); background: var(--cartao-suave); border: 1px dashed color-mix(in srgb, var(--cartao) 55%, transparent); }
    .credito-info { display: flex; align-items: center; gap: 6px; min-width: 0; }
    .credito-info b { flex: none; font-size: 10px; font-weight: 700; letter-spacing: .05em; text-transform: uppercase; color: var(--cartao);
      background: var(--cartao-suave); border-radius: 5px; padding: 2px 6px; }
    .dia-item.credito .dia-valor { color: var(--cartao); }
    .nota { flex: none; width: 24px; height: 24px; padding: 0; border: 0; border-radius: 7px; background: none; color: var(--texto-apagado);
      display: inline-flex; align-items: center; justify-content: center; opacity: .55; }
    .nota svg { display: block; }
    .nota :is(.linhas) { opacity: 0; }
    .linha:hover .nota { opacity: 1; }
    .nota:hover, .nota:focus-visible { opacity: 1; background: var(--superficie-sutil); color: var(--texto); outline: 0; }
    .nota.tem { opacity: 1; color: var(--marca); }
    .nota.tem :is(.linhas) { opacity: 1; }
    /* Popup de uma célula com lançamentos: a lista do dia, como no iOS, com descrição e valor editáveis. */
    .celula-pop { gap: 14px; }
    .dia-cab { display: flex; flex-direction: column; gap: 2px; margin-top: -6px; }
    .dia-cab b { font-weight: 600; font-size: 16px; }
    .dia-cab small { font-size: 13px; color: var(--texto-suave); }
    .dia-cab small.neg { color: var(--negativo); }
    .dia-legenda { display: flex; justify-content: space-between; font-weight: 600; font-size: 11px; letter-spacing: .04em; text-transform: uppercase; color: var(--texto-suave); }
    .dia-lista { display: flex; flex-direction: column; border: 1px solid var(--borda); border-radius: 14px; overflow: hidden; max-height: 52vh; overflow-y: auto; }
    .dia-item { display: flex; align-items: flex-start; gap: 10px; padding: 10px 10px 10px 12px; }
    .dia-item + .dia-item { border-top: 1px solid var(--borda); }
    .dia-item.novo { background: var(--superficie-sutil); }
    .dia-icone { flex: none; width: 32px; height: 32px; border-radius: 9px; display: flex; align-items: center; justify-content: center;
      font-family: var(--num); font-weight: 600; font-size: 15px; margin-top: 1px; }
    .dia-textos { flex: 1 0 0; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
    .dia-desc { width: 100%; resize: none; overflow: hidden; border: 1px solid transparent; border-radius: 8px; padding: 5px 7px; margin: -1px 0 0 -8px;
      background: none; font-family: var(--sans); font-size: 15px; font-weight: 500; line-height: 1.35; color: var(--texto); outline: 0; }
    .dia-desc::placeholder { color: var(--texto-apagado); font-weight: 400; }
    .dia-desc:hover { border-color: var(--borda); }
    .dia-desc:focus { border-color: var(--marca); background: var(--superficie); }
    .dia-textos small { font-size: 12px; color: var(--texto-suave); padding-left: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .dia-valor { flex: none; width: 112px; height: 32px; text-align: right; font-family: var(--num); font-size: 14px; font-weight: 600;
      border: 1px solid var(--borda); border-radius: 8px; padding: 0 8px; outline: 0; background: var(--superficie); color: var(--texto); }
    .dia-valor:focus { border-color: var(--marca); box-shadow: 0 0 0 1px var(--marca); }
    .dia-apagar { flex: none; width: 30px; height: 32px; border: 0; border-radius: 8px; background: none; padding: 0; color: var(--texto-apagado);
      display: flex; align-items: center; justify-content: center; }
    .dia-apagar:hover, .dia-apagar:focus-visible { color: var(--negativo); background: var(--negativo-suave); outline: 0; }
    .dia-desfazer { flex: none; height: 32px; border: 0; background: none; padding: 0 4px; font-size: 12px; font-weight: 600; color: var(--marca); }
    .dia-item.apagado .dia-desc, .dia-item.apagado .dia-valor { text-decoration: line-through; color: var(--texto-apagado); background: none; }
    .dia-item.apagado .dia-icone, .dia-item.apagado small { opacity: .5; }
    .dia-fatura { display: flex; gap: 4px; margin-top: 2px; }
    .dia-fatura button { height: 24px; padding: 0 9px; border-radius: 7px; border: 1px solid var(--borda); background: var(--superficie);
      font-size: 12px; font-weight: 500; color: var(--texto-suave); }
    .dia-fatura button.ativo { border-color: var(--marca); background: var(--marca-suave); color: var(--marca); font-weight: 600; }
    .dia-adicionar { height: 44px; border: 1px dashed var(--marca); border-radius: 12px; background: var(--marca-suave); color: var(--marca);
      font-size: 14px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 6px; }
    .dia-adicionar span { font-size: 18px; font-weight: 500; line-height: 1; }
    .dia-adicionar:hover { background: #d6ebe2; }
    .aviso { position: fixed; left: 50%; bottom: 28px; transform: translateX(-50%); z-index: 40; padding: 10px 16px; border-radius: 10px;
      background: var(--texto); color: #fff; font-size: 13px; box-shadow: 0 12px 32px rgba(0,0,0,.18); }
    .aviso.erro { background: var(--negativo); }
    @media (max-width: 760px) {
      .aviso { bottom: calc(96px + env(safe-area-inset-bottom)); max-width: calc(100% - 32px); }
      .celula-pop .dia-item { flex-wrap: wrap; }
      .dia-valor { width: 104px; }
      .dia-lista { max-height: none; }
    }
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
    // No celular só existe a visão dia a dia (como no iOS), e a tabela abre já no dia de hoje.
    effect(() => {
      if (!this.vp.mobile()) { this.mRolou = false; return; }
      if (this.mode() !== 'dia') this.mode.set('dia');
      if (!this.mRolou && this.selected() && this.rows().some((r) => r.today) && this.proj()) {
        this.mRolou = true;
        this.mIrParaHoje(false);
      }
    });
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

  // ---------- Celular (layout do app iOS) ----------
  protected readonly vp = inject(Viewport);
  protected readonly monthShortYY = monthShortYY;
  protected readonly weekdayShort = weekdayShort;
  /** Filtro de categoria do cabeçalho da tabela: vazio mostra as cinco. */
  protected readonly mFiltro = signal<Category | ''>('');
  protected readonly mFiltroCol = computed(() => COLS.find((c) => c.key === this.mFiltro()) ?? null);
  protected readonly mCols = computed(() => (this.mFiltro() ? COLS.filter((c) => c.key === this.mFiltro()) : COLS));
  /** Como no iOS: os 12 meses anteriores ao atual e os 12 da projeção. */
  protected readonly mPrimeiro = computed(() => addMonths(this.store.currentMonth(), -12));
  protected readonly mUltimo = computed(() => addMonths(this.store.currentMonth(), 11));
  protected readonly mMeses = computed(() => {
    const out: string[] = [];
    for (let m = this.mPrimeiro(); m <= this.mUltimo(); m = addMonths(m, 1)) out.push(m);
    return out;
  });
  protected readonly mDiaHoje = computed(() => Number(this.store.todayIso().slice(8, 10)) || '');
  private mRolou = false;

  mStep(n: number) {
    const m = addMonths(this.selected(), n);
    if (m < this.mPrimeiro() || m > this.mUltimo()) return;
    this.step(n);
  }

  mIr(month: string) {
    this.step(this.diffMonths(this.selected(), month));
  }

  private diffMonths(a: string, b: string): number {
    return (Number(b.slice(0, 4)) - Number(a.slice(0, 4))) * 12 + Number(b.slice(5, 7)) - Number(a.slice(5, 7));
  }

  /** O calendário do topo: volta para o mês atual e para o dia de hoje logo abaixo do cabeçalho preso. */
  mIrParaHoje(animado: boolean) {
    const cur = this.store.currentMonth();
    if (this.selected() !== cur) this.mIr(cur);
    setTimeout(() => {
      const el = document.querySelector<HTMLElement>(`.m-dia[data-dia="${this.store.todayIso()}"]`);
      el?.scrollIntoView({ block: 'start', behavior: animado ? 'smooth' : 'auto' });
    });
  }

  /** Categoria com lançamentos abre a lista dela (ou a fatura); vazia abre o novo lançamento já nela e no dia. */
  mTocar(day: string, cat: Category, valor: number | undefined) {
    if (valor || this.cellItems(day, cat).length) return this.edit(day, cat);
    this.dialogs.newMovement({ category: cat, date: day });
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

  /**
   * Compras no cartão de cada dia do mês: aparecem na coluna do cartão só como aviso, no dia da compra.
   * Não entram no saldo nem nos totais (o saldo cai pela fatura). Parcelas depois da primeira ficam de fora.
   */
  private ehCredito(e: Entry): boolean {
    const m = e.movement;
    return !!m?.cardId && m.kind === 'EXPENSE' && (m.installmentNumber ?? 1) <= 1;
  }

  /** Clique no aviso de crédito: abre o popup só com as compras no crédito do dia, para editar nome e valor. */
  protected creditoDoDia(day: string): Entry[] { return this.creditoItems(day); }

  /** Quando uma compra no crédito sai do saldo: no vencimento da fatura dela. */
  private quandoSai(e: Entry): string {
    const inv = e.movement?.invoiceId ? this.store.invoiceById().get(e.movement.invoiceId) : undefined;
    return inv ? `sai do saldo em ${dayMonth(inv.dueDate)}` : 'sai do saldo na fatura';
  }

  /** Compras no crédito de um dia, para editar no popup da célula. */
  private creditoItems(day: string): Entry[] {
    return this.store.entries().filter((e) => e.date === day && this.ehCredito(e));
  }

  private creditoPorDia(month: string): Map<string, Credito> {
    const grupos = new Map<string, Entry[]>();
    for (const e of this.store.entries()) {
      if (!e.date.startsWith(month) || !this.ehCredito(e)) continue;
      const list = grupos.get(e.date) ?? [];
      list.push(e);
      grupos.set(e.date, list);
    }
    const out = new Map<string, Credito>();
    for (const [day, items] of grupos) {
      const first = items[0].movement!;
      const inv = first.invoiceId ? this.store.invoiceById().get(first.invoiceId) : undefined;
      const itens = items.map((e) => `${e.title} ${money(-e.movement!.amountCents)}`).join(' · ');
      out.set(day, {
        cents: items.reduce((s, e) => s + e.movement!.amountCents, 0),
        dica: `Compra no crédito em ${dayMonth(day)}: ${itens}. Não mexe no saldo deste dia, sai na fatura${inv ? ' que vence ' + dayMonth(inv.dueDate) : ''}.`,
      });
    }
    return out;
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
    const creditos = this.creditoPorDia(month);
    const out: Row[] = [];
    for (let d = 1; d <= daysInMonth(month); d++) {
      const iso = `${month}-${String(d).padStart(2, '0')}`;
      const entries = byDay.get(iso) ?? [];
      const values = this.sum(entries);
      const credito = creditos.get(iso);
      const any = Object.values(values).some((v) => v !== 0) || !!credito;
      if (this.mode() === 'movimento' && !any && iso !== today) continue;
      out.push({
        key: iso, label: String(d), sub: iso === today ? 'hoje' : weekdayShort(iso), today: iso === today,
        weekend: isWeekend(iso), values, balance: balances.get(iso) ?? null, any, tom: this.tons().get(iso) ?? null,
        notas: this.notas(entries), credito,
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
  /** Popup de uma célula com lançamentos: cada um com descrição e valor editáveis, mais os novos a lançar. */
  protected readonly celula = signal<Celula | null>(null);
  private novos = 0;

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

  /** Abre o popup da célula (como a tela do dia no iOS): todos os lançamentos dela, com descrição inteira e valor editáveis. */
  abrirCelula(day: string, cat: Category, descricao = false, items = this.cellItems(day, cat)) {
    if (!this.editaveis(items)) return;
    const col = COLS.find((c) => c.key === cat)!;
    const { m, d } = { m: Number(day.slice(5, 7)), d: Number(day.slice(8, 10)) };
    const semana = longDate(day).split(',')[0].replace('-feira', '');
    this.editing.set(null);
    this.celula.set({
      day, cat,
      titulo: `${PLURAL[cat]} · dia ${d}`,
      data: `${day === this.store.todayIso() ? 'Hoje' : semana}, ${d} de ${MONTHS[m - 1]}`,
      saldo: this.balances().get(day) ?? null,
      legenda: `${PLURAL[cat]} deste dia`,
      adicionar: `Adicionar ${SINGULAR[cat]} neste dia`,
      cor: col.color, corSuave: col.color.replace(')', '-suave)'), simbolo: SIMBOLO[cat],
      itens: items.map((entry) => ({
        id: entry.key, entry, valor: this.amount(entry), texto: this.textoNota(entry), apagado: false, fatura: true, retirada: false,
        credito: this.ehCredito(entry) ? this.quandoSai(entry) : undefined,
      })),
    });
    setTimeout(() => {
      document.querySelectorAll<HTMLTextAreaElement>('textarea.dia-desc').forEach((t) => this.ajustarAltura(t));
      if (descricao) {
        const t = document.querySelector<HTMLTextAreaElement>('textarea.dia-desc');
        t?.focus();
        t?.setSelectionRange(t.value.length, t.value.length);
      } else {
        document.querySelector<HTMLInputElement>('input.dia-valor')?.select();
      }
    });
  }

  fecharCelula() { this.celula.set(null); }

  protected contaItens(d: Celula) { return d.itens.filter((it) => !it.apagado).length; }

  /** A descrição cresce com o texto, para aparecer inteira. */
  protected ajustarAltura(t: HTMLTextAreaElement) {
    t.style.height = 'auto';
    t.style.height = t.scrollHeight + 2 + 'px';
  }

  novoItem() {
    const d = this.celula();
    if (!d) return;
    this.celula.set({ ...d, itens: [...d.itens, { id: `novo-${++this.novos}`, entry: null, valor: '', texto: '', apagado: false, fatura: true, retirada: false }] });
    setTimeout(() => {
      const campo = document.querySelector<HTMLInputElement>('.dia-lista .dia-item:last-child input.dia-valor');
      campo?.scrollIntoView({ block: 'nearest' });
      campo?.focus();
    });
  }

  /** Apagar marca o lançamento (some ao salvar, dá para desfazer); um novo ainda não salvo só sai da lista. */
  apagarItem(it: ItemCelula, apagar: boolean) {
    const d = this.celula();
    if (!d) return;
    if (!it.entry && apagar) return this.celula.set({ ...d, itens: d.itens.filter((x) => x !== it) });
    it.apagado = apagar;
    this.celula.set({ ...d });
  }

  escolherFatura(it: ItemCelula, fatura: boolean) {
    const d = this.celula();
    if (!d) return;
    it.fatura = fatura;
    this.celula.set({ ...d });
  }

  escolherRetirada(it: ItemCelula, retirada: boolean) {
    const d = this.celula();
    if (!d) return;
    it.retirada = retirada;
    this.celula.set({ ...d });
  }

  /** Enter salva; Shift+Enter pula linha na descrição. */
  enterCelula(ev: Event) {
    if ((ev as KeyboardEvent).shiftKey) return;
    ev.preventDefault();
    this.salvarCelula();
  }

  private centavos(raw: string): number | null {
    const cents = parseCents(raw.trim().replace('−', '-'));
    return !cents || Number.isNaN(cents) ? null : cents;
  }

  /** Grava tudo o que mudou no popup: valores, descrições, apagados e novos. */
  async salvarCelula() {
    const d = this.celula();
    if (!d || this.saving()) return;
    const changes: MovementChange<Movement[] | Movement>[] = [];
    for (const it of d.itens) {
      const e = it.entry;
      const raw = it.valor.trim();
      if (!e) {
        if (!raw && !it.texto.trim()) continue;
        const cents = this.centavos(raw);
        if (cents === null) return this.toast(raw ? 'Valor inválido' : 'Informe o valor do lançamento novo', true);
        const description = it.texto.trim().slice(0, 200) || null;
        let body: MovementRequest | null;
        if (d.cat === 'cartao') {
          const card = this.store.cards().find((c) => !c.archived);
          if (!card) return this.toast('Cadastre um cartão antes', true);
          body = this.corpoCartao(card, d.day, cents, description, it.fatura);
        } else {
          // em economias, o botão Retirada (ou um valor negativo) tira da reserva e devolve para a conta
          body = await this.newBody(d.day, d.cat, cents, description, d.cat === 'economia' ? { retirada: it.retirada || cents < 0 } : {});
        }
        if (!body) return;
        const b = body;
        changes.push({ add: [this.store.draft(b)], write: () => this.api.createMovement(b), confirmed: (list) => list as Movement[] });
        continue;
      }
      const m = e.movement!;
      if (it.apagado || !raw) {
        if (this.store.isDraft(m)) return this.toast('Ainda salvando este valor, tente de novo em um instante', true);
        changes.push({ remove: [m], write: () => this.api.deleteMovement(m.id).then(() => []), confirmed: () => [] });
        continue;
      }
      const cents = this.centavos(raw);
      if (cents === null) return this.toast('Valor inválido', true);
      const original = this.centavos(this.amount(e))!;
      const texto = it.texto.trim().slice(0, 200);
      const textoMudou = texto !== this.textoNota(e);
      if (cents === original && !textoMudou) continue;
      if (this.store.isDraft(m)) return this.toast('Ainda salvando este valor, tente de novo em um instante', true);
      // sem descrição volta ao nome automático (a API exige um nome)
      const body = this.corpoEditado(e, cents, textoMudou ? texto || this.nomePadrao(e) : m.description ?? this.nomePadrao(e));
      changes.push({
        remove: [m], add: [this.store.draft(body, m)],
        write: () => this.api.updateMovement(m.id, body),
        confirmed: (updated) => [updated as Movement],
      });
    }
    this.celula.set(null);
    if (!changes.length) return;
    let ok = 0;
    for (const change of changes) if ((await this.run(change, true)) !== undefined) ok++;
    if (ok === changes.length) this.toast(ok === 1 ? 'Alteração salva' : `${ok} alterações salvas`, false);
  }

  /** O lançamento com o valor e a descrição novos; em economias, valor negativo vira resgate (da reserva para a conta). */
  private corpoEditado(e: Entry, cents: number, description: string): MovementRequest {
    const m = e.movement!;
    let accountId = m.accountId;
    let destinationAccountId = m.destinationAccountId;
    if (m.kind === 'TRANSFER' && (cents < 0) !== (e.signedCents > 0)) [accountId, destinationAccountId] = [destinationAccountId, accountId];
    return {
      kind: m.kind, status: m.status, amountCents: Math.abs(cents), occurredOn: m.occurredOn,
      description, accountId, cardId: m.cardId, destinationAccountId, tagIds: m.tagIds, chargedCardId: m.chargedCardId ?? null,
    };
  }

  /** Compra no cartão: na fatura (sai da conta quando ela vence) ou cobrada da conta do cartão no próprio dia. */
  private corpoCartao(card: Card, day: string, cents: number, description: string | null, fechamento: boolean): MovementRequest {
    const base = { amountCents: Math.abs(cents), occurredOn: day, tagIds: [] as string[] };
    return fechamento
      ? { ...base, kind: 'EXPENSE', cardId: card.id, description: description ?? 'Compra no cartão' }
      : { ...base, kind: 'EXPENSE', accountId: card.paymentAccountId, chargedCardId: card.id, description: description ?? (/^cart[aã]o/i.test(invoiceName(card)) ? `Compra no ${invoiceName(card)}` : `Compra no cartão ${invoiceName(card)}`) };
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
  /**
   * Valor novo esperando uma resposta antes de gravar. Cartão: vai para a fatura (sim) ou sai da conta no dia (não)?
   * Economias: é uma retirada (da reserva para a conta) ou uma entrada (da conta para a reserva)?
   */
  protected readonly pergunta = signal<{ day: string; cat: 'cartao' | 'economia'; cents: number; description: string | null; reserveId?: string } | null>(null);
  /** Destinos da tela Economias (contas do tipo reserva) que ainda estão ativos. */
  protected readonly reservas = computed(() => this.store.accounts().filter((a) => !a.archived && a.type === 'RESERVE'));
  protected readonly aviso = signal<{ texto: string; erro: boolean } | null>(null);
  private avisoTimer: ReturnType<typeof setTimeout> | undefined;

  /** Lançamentos da célula que dá para editar (faturas não: abrem a fatura). */
  private cellItems(day: string, cat: Category): Entry[] {
    const items = (this.byDay(day.slice(0, 7)).get(day) ?? []).filter((e) => e.category === cat);
    // na coluna do cartão entram também as compras no crédito do dia, menos quando a célula tem fatura (ela abre a fatura)
    if (cat !== 'cartao' || items.some((e) => e.invoice || e.movement?.paidInvoiceId)) return items;
    return [...items, ...this.creditoItems(day)];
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
      // abre a fatura da linha clicada (ex.: a de janeiro quando a tabela está em janeiro), não a do mês atual
      const inv = fatura.invoice ?? this.store.invoiceById().get(fatura.movement!.paidInvoiceId!);
      if (inv) this.dialogs.openInvoice(inv.cardId, inv.id);
      return;
    }
    if (items.length) return this.abrirCelula(day, cat);
    this.editing.set({ day, cat, items, initial: '' });
    setTimeout(() => document.querySelector<HTMLInputElement>('input.celula')?.select());
  }

  cancel() { this.editing.set(null); this.pergunta.set(null); }

  /** Campo da célula vazia: o valor (e, opcionalmente, a descrição depois dele) cria o lançamento. */
  async commit(text: string) {
    const cell = this.editing();
    if (!cell || this.saving() || this.pergunta()) return;
    const raw = (text ?? '').trim();
    if (!raw) return this.cancel();
    return this.addItem(raw, true);
  }

  private parse(raw: string): { cents: number; description: string | null } | null {
    const match = raw.trim().match(/^([+\-−]?\s*(?:R\$\s*)?[\d.,]+)\s*(.*)$/);
    const cents = match ? parseCents(match[1].replace('−', '-').replace(/\s/g, '')) : NaN;
    if (!match || !cents || Number.isNaN(cents)) return null;
    return { cents, description: match[2].trim() || null };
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
      this.pergunta.set({ day: cell.day, cat: 'cartao', cents: v.cents, description: v.description });
      setTimeout(() => document.querySelector<HTMLButtonElement>('.pop.pergunta .sim')?.focus());
      return;
    }
    if (cell.cat === 'economia') {
      // antes de gravar, pergunta se o valor sai da economia (retirada) ou entra nela (entrada)
      const reserve = this.reservas()[0];
      if (!reserve) return this.toast('Crie um destino na tela Economias antes', true);
      this.editing.set(null);
      this.pergunta.set({ day: cell.day, cat: 'economia', cents: v.cents, description: v.description, reserveId: reserve.id });
      // um valor digitado com sinal de menos já deixa a retirada em foco
      setTimeout(() => document.querySelector<HTMLButtonElement>(`.pop.pergunta .${v.cents < 0 ? 'retirada' : 'entrada'}`)?.focus());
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
    if (!p || p.cat !== 'cartao' || this.saving()) return;
    this.pergunta.set(null);
    const card = this.store.cards().find((c) => !c.archived);
    if (!card) return this.toast('Cadastre um cartão antes', true);
    const body = this.corpoCartao(card, p.day, p.cents, p.description, fechamento);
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
      this.toast(`Cobrado no dia ${dayMonth(p.day)}, direto da conta do cartão`, false);
    }
  }

  protected nomeReserva(id: string | undefined): string {
    return this.reservas().find((a) => a.id === id)?.name ?? 'a economia';
  }

  escolherDestino(reserveId: string) {
    const p = this.pergunta();
    if (p) this.pergunta.set({ ...p, reserveId });
  }

  /** Resposta da pergunta das economias: retirada tira da reserva e devolve para a conta; entrada tira da conta e guarda na reserva. */
  async confirmEconomia(retirada: boolean) {
    const p = this.pergunta();
    if (!p || p.cat !== 'economia' || this.saving()) return;
    this.pergunta.set(null);
    const body = await this.newBody(p.day, 'economia', p.cents, p.description, { retirada, reserveId: p.reserveId });
    if (!body) return;
    const created = await this.run({
      add: [this.store.draft(body)],
      write: () => this.api.createMovement(body),
      confirmed: (list) => list,
    }, true);
    if (!created) return;
    const nome = this.nomeReserva(p.reserveId);
    this.toast(retirada ? `Retirada de ${money(p.cents, 'none')} de ${nome}` : `Entrada de ${money(p.cents, 'none')} em ${nome}`, false);
  }

  /**
   * Para onde vai um valor novo de cada coluna. Em economias, `retirada` diz o sentido (sem ele, valor negativo é retirada)
   * e `reserveId` o destino (sem ele, o primeiro).
   */
  private async newBody(day: string, cat: Category, cents: number, description: string | null,
    economia: { retirada?: boolean; reserveId?: string } = {}): Promise<MovementRequest | null> {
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
      const reserve = accounts.find((a) => a.type === 'RESERVE' && a.id === economia.reserveId) ?? accounts.find((a) => a.type === 'RESERVE');
      if (!reserve) { this.toast('Crie um destino na tela Economias antes', true); return null; }
      const resgate = economia.retirada ?? cents < 0;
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
    if (close) this.editing.set(null);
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

  /** Setas ao lado do título: vai para o mês anterior ou o próximo (sem limite), puxando o período junto se precisar. */
  step(n: number) {
    const m = addMonths(this.selected(), n);
    if (m < this.start() || m > addMonths(this.start(), 11)) this.start.set(m < this.start() ? m : addMonths(m, -11));
    this.selected.set(m);
  }

  shift(n: number) {
    const s = addMonths(this.start(), n);
    this.start.set(s);
    this.selected.set(s);
  }
}
