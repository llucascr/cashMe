import { Component, computed, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../api.service';
import { CardDialog, SubscriptionDialog } from '../dialogs/simple-dialogs';
import { money, monthName, monthShortYY, monthShortYear } from '../fmt';
import { Card, Movement, Recurrence } from '../models';
import { Store } from '../store';
import { Dialogs } from '../ui';
import { AvatarMenu, Viewport } from '../mobile';

interface Parcel { groupId: string; name: string; detail: string; value: number; remaining: number; }
interface Sub { id: string; name: string; detail: string; value: number; recurrence: Recurrence; }

const COLOR: Record<string, string> = { VIOLET: 'var(--cartao-violeta)', GREEN: 'var(--cartao-verde)', GRAPHITE: 'var(--cartao-grafite)' };
const baseName = (m: Movement) => (m.description ?? 'Compra').replace(/\s*\(\d+\/\d+\)$/, '');

@Component({
  selector: 'app-cartoes',
  imports: [CardDialog, SubscriptionDialog, AvatarMenu],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Cartões</h1>
          <p class="sub">Seus cartões, o que já está comprometido e o que se repete todo mês</p>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
        <span class="spacer"></span>
        @if (vp.mobile()) {
          <button class="btn acao-mais" (click)="editing.set('new')" aria-label="Novo cartão">+</button>
        } @else {
          <button class="btn" (click)="editing.set('new')">+ Novo cartão</button>
        }
      </div>

      <div class="kpis">
        <div class="kpi">
          <p class="rotulo">Faturas de {{ mes() }}</p>
          <p class="valor">{{ money(kpi().faturas) }}</p>
          <p class="detalhe">{{ kpi().faturasDetalhe }}</p>
        </div>
        <div class="kpi">
          <p class="rotulo">Recorrente por mês</p>
          <p class="valor">{{ money(kpi().subs + kpi().parcelas) }}</p>
          <p class="detalhe">{{ money(kpi().subs) }} em assinaturas + {{ money(kpi().parcelas) }} em parcelas</p>
        </div>
        <div class="kpi destaque">
          <p class="rotulo">Limite livre</p>
          <p class="valor">{{ money(kpi().livre) }}</p>
          <p class="detalhe">de {{ money(kpi().limite) }} somando os cartões</p>
        </div>
        <div class="kpi">
          <p class="rotulo">Parcelas terminam</p>
          <p class="valor">{{ kpi().fim?.quando ?? '—' }}</p>
          <p class="detalhe">{{ kpi().fim ? 'última: ' + kpi().fim!.nome : 'nenhuma compra parcelada' }}</p>
        </div>
      </div>

      <div class="colunas">
        @for (c of view(); track c.card.id) {
          <div class="painel coluna">
            <div class="topo">
              <button class="plastico" [style.--cor]="color(c.card)" (click)="editing.set(c.card)" [attr.aria-label]="'Editar ' + c.card.name">
                <span class="brilho"></span>
                <span class="l1"><span class="c">c</span><b>{{ c.card.name }}</b><span class="spacer"></span><span class="tipo">{{ c.card.virtual ? 'virtual' : 'crédito' }}</span></span>
                <span class="spacer-v"></span>
                <span class="chip"></span>
                <span class="spacer-v"></span>
                <span class="l3"><span class="final">•••• {{ c.card.lastDigits ?? '····' }}</span><span class="spacer"></span><span class="marca-c">CashMe</span></span>
              </button>
              <div class="fatura">
                <div>
                  <p class="rot">Fatura de {{ mes() }}</p>
                  <p class="val">{{ money(c.fatura) }}</p>
                </div>
                <span class="spacer"></span>
                <div class="dias"><p class="suave">fecha dia {{ c.card.closingDay }}</p><p>vence dia {{ c.card.dueDay }}</p></div>
              </div>
              <div class="uso">
                <div class="trilho"><div [style.width.%]="c.pct"></div></div>
                <div class="uso-l"><span class="suave">usado {{ money(c.usado) }}</span><span class="spacer"></span><span class="marca">livre {{ money(c.card.availableLimitCents) }}</span></div>
              </div>
            </div>

            <div class="grupo">
              <b>Assinaturas</b><span class="suave">{{ c.subs.length }}</span><span class="spacer"></span>
              <span class="mono">{{ c.subs.length ? money(c.subsTotal) + '/mês' : '—' }}</span>
              <button class="mais" (click)="newSub(c.card)" [attr.aria-label]="'Nova assinatura no ' + c.card.name" title="Nova assinatura">+</button>
            </div>
            @for (s of c.subs; track s.id) {
              <div class="item">
                <button class="abrir" (click)="subEditing.set({ cardId: c.card.id, sub: s.recurrence })" [attr.aria-label]="'Editar ' + s.name" title="Editar assinatura">
                  <span class="icone cartao sans">↻</span>
                  <span class="txt"><b>{{ s.name }}</b><small>{{ s.detail }}</small></span>
                  <span class="v"><b>{{ money(s.value) }}</b><small>por mês</small></span>
                </button>
                <button class="excluir" (click)="removeSub(s)" [disabled]="busy()" [attr.aria-label]="'Excluir ' + s.name" title="Excluir assinatura">✕</button>
              </div>
            } @empty {
              <button class="nada nada-acao" (click)="newSub(c.card)">Nenhuma assinatura neste cartão · <span class="marca">adicionar</span></button>
            }

            <div class="grupo"><b>Parcelas</b><span class="suave">{{ c.parcels.length }}</span><span class="spacer"></span><span class="mono">{{ c.parcels.length ? money(c.parcelsTotal) + '/mês' : '—' }}</span></div>
            @for (p of c.parcels; track p.groupId) {
              <div class="item">
                <span class="icone diario sans">÷</span>
                <span class="txt"><b>{{ p.name }}</b><small>{{ p.detail }}</small></span>
                <span class="v"><b>{{ money(p.value) }}</b><small>faltam {{ money(p.remaining) }}</small></span>
                <button class="excluir" (click)="removeParcel(p)" [disabled]="busy()" [attr.aria-label]="'Excluir ' + p.name" title="Excluir compra parcelada">✕</button>
              </div>
            } @empty { <div class="nada">Nenhuma compra parcelada neste cartão</div> }

            <div class="rodape">
              <button class="link" (click)="dialogs.invoice.set(c.card.id)">Ver fatura completa ›</button>
              <span class="spacer"></span>
              <button class="link suave" (click)="newSub(c.card)">+ assinatura</button>
              <button class="link suave" (click)="dialogs.newMovement({ kind: 'EXPENSE', cardId: c.card.id })">+ compra</button>
            </div>
          </div>
        } @empty {
          <div class="painel vazio-lista" style="flex:1">Nenhum cartão ainda. Crie o primeiro em “+ Novo cartão”.</div>
        }
      </div>
    </div>
    @if (editing(); as e) {
      <app-card-dialog [card]="e === 'new' ? null : e" (close)="editing.set(null)" />
    }
    @if (subEditing(); as se) {
      <app-subscription-dialog [cardId]="se.cardId" [subscription]="se.sub" (close)="subEditing.set(null)" />
    }
  `,
  styles: `
    .colunas { display: flex; flex-wrap: wrap; gap: 20px; align-items: flex-start; }
    .coluna { flex: 1 1 340px; max-width: 445px; min-width: 0; border-radius: 18px; }
    .topo { display: flex; flex-direction: column; gap: 16px; padding: 20px 20px 16px; }
    .plastico {
      position: relative; overflow: hidden; height: 254px; border: 0; border-radius: 18px; padding: 20px 22px; color: #fff; text-align: left;
      display: flex; flex-direction: column; align-items: stretch;
      background-image: linear-gradient(140deg, rgba(255,255,255,.16) 14.286%, rgba(0,0,0,.18) 85.714%), linear-gradient(var(--cor), var(--cor));
    }
    .brilho { position: absolute; left: 170px; top: -90px; width: 260px; height: 260px; border-radius: 50%; background: rgba(255,255,255,.07); }
    .l1, .l3 { position: relative; display: flex; align-items: center; gap: 10px; }
    .l3 { align-items: flex-end; gap: 0; }
    .l1 .c { width: 24px; height: 24px; border-radius: 7px; background: rgba(255,255,255,.2); display: flex; align-items: center; justify-content: center; font-weight: 700; font-size: 14px; }
    .l1 b { font-weight: 600; font-size: 16px; }
    .l1 .tipo { font-weight: 500; font-size: 13px; opacity: .75; }
    .spacer-v { flex: 1 0 0; }
    .chip { position: relative; width: 38px; height: 28px; border-radius: 6px; background: rgba(237,212,140,.9); }
    .final { font-family: var(--num); font-weight: 500; font-size: 16px; }
    .marca-c { font-weight: 600; font-size: 14px; opacity: .7; }
    .fatura { display: flex; align-items: center; }
    .fatura .rot { font-weight: 500; font-size: 12px; color: var(--texto-suave); }
    .fatura .val { font-family: var(--num); font-weight: 600; font-size: 20px; margin-top: 2px; }
    .dias { text-align: right; font-size: 12px; display: flex; flex-direction: column; gap: 2px; }
    .dias p:last-child { font-weight: 500; }
    .uso { display: flex; flex-direction: column; gap: 6px; }
    .uso-l { display: flex; font-size: 12px; } .uso-l .marca { font-weight: 500; }
    .grupo { display: flex; align-items: center; gap: 8px; padding: 12px 16px 8px; background: var(--superficie-sutil); border-top: 1px solid var(--borda); font-size: 12px; }
    .grupo b { font-weight: 600; font-size: 13px; }
    .grupo .mono { font-weight: 600; font-size: 13px; }
    .item { display: flex; align-items: center; gap: 12px; padding: 10px 16px; border-top: 1px solid var(--borda); }
    .item .txt { flex: 1 0 0; min-width: 1px; display: flex; flex-direction: column; gap: 2px; white-space: nowrap; }
    .item .txt b { font-weight: 500; font-size: 14px; overflow: hidden; text-overflow: ellipsis; }
    .item small { font-size: 12px; color: var(--texto-suave); }
    .item .v { display: flex; flex-direction: column; gap: 2px; align-items: flex-end; white-space: nowrap; }
    .item .v b { font-family: var(--num); font-weight: 600; font-size: 14px; }
    .item .v small { font-size: 11px; color: var(--texto-apagado); }
    .excluir {
      flex: none; width: 28px; height: 28px; border: 1px solid transparent; border-radius: 8px; background: none;
      color: var(--negativo); font-size: 13px; cursor: pointer; opacity: .55;
    }
    .item:hover .excluir, .excluir:focus-visible { opacity: 1; }
    .excluir:hover { background: color-mix(in srgb, var(--negativo) 10%, transparent); border-color: color-mix(in srgb, var(--negativo) 30%, transparent); }
    .excluir:disabled { opacity: .3; cursor: default; }
    .nada { padding: 14px 16px; border-top: 1px solid var(--borda); font-size: 13px; color: var(--texto-apagado); }
    .nada-acao { display: block; width: 100%; border-left: 0; border-right: 0; border-bottom: 0; background: none; text-align: left; cursor: pointer; font: inherit; font-size: 13px; }
    .nada-acao:hover { background: var(--superficie-sutil); }
    .nada-acao .marca { color: var(--marca); font-weight: 500; }
    .mais {
      flex: none; width: 24px; height: 24px; margin-right: -4px; border: 1px solid var(--borda); border-radius: 7px; background: var(--superficie);
      color: var(--marca); font-size: 16px; line-height: 1; cursor: pointer;
    }
    .mais:hover { border-color: var(--marca); }
    .abrir {
      flex: 1 0 0; min-width: 0; display: flex; align-items: center; gap: 12px; padding: 0; border: 0; background: none;
      color: inherit; font: inherit; text-align: left; cursor: pointer;
    }
    .abrir:hover .txt b { text-decoration: underline; text-underline-offset: 2px; }
    .rodape { display: flex; align-items: center; gap: 12px; padding: 12px 16px 14px; border-top: 1px solid var(--borda); }
    .rodape .link.suave { font-size: 13px; }
    @media (max-width: 760px) {
      .colunas { gap: 14px; }
      .coluna { flex: 1 1 100%; max-width: none; }
      .topo { padding: 14px 14px 12px; gap: 14px; }
      .plastico { height: auto; aspect-ratio: 1.586; max-height: 220px; padding: 18px 20px; }
      .brilho { left: 55%; }
      .grupo { padding: 12px 14px 8px; }
      .item { padding: 10px 14px; gap: 10px; }
      .excluir { opacity: 1; }
      .item .txt small { overflow: hidden; text-overflow: ellipsis; }
      .item .v small { max-width: 110px; overflow: hidden; text-overflow: ellipsis; }
      .nada { padding: 14px; }
      .abrir { gap: 10px; }
      .rodape { padding: 12px 14px 14px; flex-wrap: wrap; gap: 8px; }
    }
  `,
})
export class CartoesPage {
  protected readonly vp = inject(Viewport);
  protected readonly store = inject(Store);
  protected readonly dialogs = inject(Dialogs);
  protected readonly money = money;
  protected readonly editing = signal<Card | 'new' | null>(null);
  protected readonly busy = signal(false);
  /** Assinatura aberta no diálogo: nova (sub null) ou editando, sempre já vinculada ao cartão. */
  protected readonly subEditing = signal<{ cardId: string; sub: Recurrence | null } | null>(null);
  private readonly api = inject(ApiService);

  constructor() {
    this.store.reload();
  }

  protected readonly mes = computed(() => monthName(this.store.currentMonth()));
  protected color(c: Card) { return COLOR[c.color] ?? COLOR['VIOLET']; }

  protected readonly view = computed(() => {
    const month = this.store.currentMonth();
    const movements = this.store.movements();
    return this.store.cards().filter((c) => !c.archived).map((card) => {
      const inv = this.store.invoices().find((i) => i.cardId === card.id && i.referenceMonth === month);
      const usado = card.limitCents - card.availableLimitCents;
      const subs: Sub[] = this.store.recurrences()
        .filter((r) => r.cardId === card.id && r.active && r.kind === 'EXPENSE')
        .map((r) => ({ id: r.id, name: r.description, detail: this.freq(r.frequency, r.startDate, r.intervalCount), value: this.monthly(r.amountCents, r.frequency, r.intervalCount), recurrence: r }));
      const parcels = this.parcels(movements.filter((m) => m.cardId === card.id && m.installmentGroupId), month);
      return {
        card, fatura: inv?.totalCents ?? 0, usado, pct: card.limitCents ? Math.min(100, (usado / card.limitCents) * 100) : 0,
        subs, subsTotal: subs.reduce((s, x) => s + x.value, 0),
        parcels, parcelsTotal: parcels.reduce((s, x) => s + x.value, 0),
      };
    });
  });

  protected readonly kpi = computed(() => {
    const cards = this.view();
    const dues = cards.map((c) => c.card.dueDay);
    const ends = this.groups(this.store.movements().filter((m) => m.cardId && m.installmentGroupId))
      .map((g) => g[g.length - 1])
      .filter((m) => m.occurredOn.slice(0, 7) >= this.store.currentMonth())
      .sort((a, b) => b.occurredOn.localeCompare(a.occurredOn));
    const last = ends[0];
    const n = cards.length;
    return {
      faturas: cards.reduce((s, c) => s + c.fatura, 0),
      faturasDetalhe: n ? `${n} ${n === 1 ? 'cartão' : 'cartões'} · ${n === 1 ? 'vence dia ' + dues[0] : `vencem dias ${Math.min(...dues)} a ${Math.max(...dues)}`}` : 'nenhum cartão',
      subs: cards.reduce((s, c) => s + c.subsTotal, 0),
      parcelas: cards.reduce((s, c) => s + c.parcelsTotal, 0),
      livre: cards.reduce((s, c) => s + c.card.availableLimitCents, 0),
      limite: cards.reduce((s, c) => s + c.card.limitCents, 0),
      fim: last ? { quando: monthShortYear(last.occurredOn.slice(0, 7)), nome: `${baseName(last)}, parcela ${last.installmentNumber} de ${last.installmentsCount}` } : null,
    };
  });

  protected newSub(card: Card) { this.subEditing.set({ cardId: card.id, sub: null }); }

  protected removeParcel(p: Parcel) {
    const msg = `Excluir a compra parcelada "${p.name}"?\n\nTodas as parcelas dela (pagas e futuras) serão apagadas das faturas. Não dá para desfazer.`;
    return this.remove(msg, () => this.api.deleteInstallmentGroup(p.groupId), 'Compra parcelada excluída');
  }

  protected removeSub(s: Sub) {
    const msg = `Encerrar a assinatura "${s.name}"?\n\nOs lançamentos previstos dela daqui para frente serão apagados.`;
    return this.remove(msg, () => this.api.deleteRecurrence(s.id), 'Assinatura encerrada');
  }

  private async remove(msg: string, call: () => Promise<unknown>, done: string) {
    if (!confirm(msg)) return;
    this.busy.set(true);
    try {
      await call();
      await this.store.reload();
      this.dialogs.notify(done);
    } catch (e) {
      this.dialogs.notify(errorMessage(e).replace(/^Error: /, ''), true);
    } finally {
      this.busy.set(false);
    }
  }

  private groups(list: Movement[]): Movement[][] {
    const map = new Map<string, Movement[]>();
    for (const m of list) map.set(m.installmentGroupId!, [...(map.get(m.installmentGroupId!) ?? []), m]);
    return [...map.values()].map((g) => g.sort((a, b) => (a.installmentNumber ?? 0) - (b.installmentNumber ?? 0)));
  }

  /** Compras parceladas que ainda têm parcela neste mês ou depois; mostra a parcela do mês. */
  private parcels(list: Movement[], month: string): Parcel[] {
    const out: Parcel[] = [];
    for (const g of this.groups(list)) {
      const idx = g.findIndex((m) => m.occurredOn.slice(0, 7) >= month);
      if (idx < 0) continue;
      const cur = g[idx];
      const last = g[g.length - 1];
      out.push({
        groupId: cur.installmentGroupId!,
        name: baseName(cur),
        detail: `parcela ${cur.installmentNumber} de ${cur.installmentsCount} · até ${monthShortYY(last.occurredOn.slice(0, 7))}`,
        value: cur.amountCents,
        remaining: g.slice(idx + 1).reduce((s, m) => s + m.amountCents, 0),
      });
    }
    return out;
  }

  private freq(f: string, start: string, every: number): string {
    if (f === 'MONTHLY') return every === 1 ? `todo dia ${Number(start.slice(8, 10))}` : `a cada ${every} meses`;
    if (f === 'WEEKLY') return every === 1 ? 'toda semana' : `a cada ${every} semanas`;
    return 'todo ano';
  }

  private monthly(cents: number, f: string, every: number): number {
    if (f === 'MONTHLY') return Math.round(cents / every);
    if (f === 'WEEKLY') return Math.round((cents * 52) / 12 / every);
    return Math.round(cents / 12 / every);
  }
}
