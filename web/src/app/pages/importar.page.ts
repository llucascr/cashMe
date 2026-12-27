import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService, errorMessage } from '../api.service';
import { CardDialog, ReserveDialog } from '../dialogs/simple-dialogs';
import { dayMonth, money, MONTHS, parseCents } from '../fmt';
import { AccountType } from '../models';
import { Store } from '../store';
import { AvatarMenu, Viewport } from '../mobile';

// Tipos da API de importação (/api/imports/spreadsheet)
type ImportColumn = 'INCOME' | 'EXPENSE' | 'DAILY' | 'SAVING' | 'CARD';
type ItemStatus = 'NEW' | 'DUPLICATE' | 'DIFFERENT' | 'BLOCKED';
interface Part { amountCents: number; description: string | null; }
interface PreviewItem {
  date: string; column: ImportColumn; sheetCents: number; existingCents: number; amountCents: number;
  status: ItemStatus; message: string | null; parts: Part[]; cells: string[];
}
interface Preview {
  from: string | null; to: string | null; items: PreviewItem[]; warnings: string[];
  targets: {
    incomeAndExpenseAccountId: string | null; incomeAndExpenseAccount: string | null;
    dailyAccountId: string | null; dailyAccount: string | null; dailyAccountWillBeCreated: boolean;
    savingAccountId: string | null; savingAccount: string | null; cardId: string | null; card: string | null;
  };
  counts: { newItems: number; duplicates: number; different: number; blocked: number };
}
interface ConfirmResult { created: number; duplicates: number; skipped: number; errors: string[]; adjusted: string[]; }

interface Row { key: string; item: PreviewItem; }
/** O que dá para criar na hora, a partir da prévia. */
type Falta = 'conta' | 'carteira' | 'reserva' | 'cartao';
interface Pendencia { tipo: Falta; titulo: string; texto: string; celulas: number; botao: string; }
interface PendenciaVista extends Pendencia { resolvida: string | null; }

/** Conta nova (corrente ou carteira) criada de dentro da importação. */
@Component({
  selector: 'app-import-account-dialog',
  imports: [FormsModule],
  template: `
    <div class="fundo-dialogo" (click)="close.emit()">
      <form class="dialogo" (click)="$event.stopPropagation()" (ngSubmit)="save()">
        <div class="topo">
          <h2>{{ type() === 'WALLET' ? 'Nova carteira' : 'Nova conta' }}</h2><span class="spacer"></span>
          <button type="button" class="fechar" (click)="close.emit()" aria-label="Fechar">✕</button>
        </div>
        @if (error()) { <div class="erro">{{ error() }}</div> }
        <label class="campo"><span>Nome</span><input [(ngModel)]="name" name="name" [placeholder]="type() === 'WALLET' ? 'Carteira' : 'Nubank'" autofocus /></label>
        <div class="linha-campos">
          @if (type() !== 'WALLET') {
            <label class="campo"><span>Tipo</span>
              <select [(ngModel)]="kind" name="kind"><option value="CHECKING">Corrente</option><option value="SAVINGS">Poupança</option></select>
            </label>
          }
          <label class="campo"><span>Saldo hoje (R$)</span><input [(ngModel)]="initial" name="initial" inputmode="decimal" placeholder="0,00" /></label>
        </div>
        <div class="acoes">
          <button type="button" class="btn secundario" (click)="close.emit()">Cancelar</button>
          <button type="submit" class="btn primario" [disabled]="busy() || !name.trim()">Criar</button>
        </div>
      </form>
    </div>
  `,
})
export class ImportAccountDialog implements OnInit {
  private readonly api = inject(ApiService);
  private readonly store = inject(Store);
  readonly type = input<AccountType>('CHECKING');
  readonly close = output<void>();
  protected readonly error = signal('');
  protected readonly busy = signal(false);
  name = '';
  kind: AccountType = 'CHECKING';
  initial = '';

  ngOnInit() {
    if (this.type() === 'WALLET') this.name = 'Carteira';
  }

  async save() {
    this.busy.set(true);
    this.error.set('');
    try {
      await this.api.saveAccount({
        name: this.name.trim(), type: this.type() === 'WALLET' ? 'WALLET' : this.kind,
        initialBalanceCents: parseCents(this.initial) || 0, archived: false,
      });
      await this.store.reload();
      this.close.emit();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
interface MonthGroup { month: string; label: string; rows: Row[]; importable: number; past: boolean; }

const COLUMNS: Record<ImportColumn, { label: string; cor: string }> = {
  INCOME: { label: 'entrada', cor: 'entradas' },
  EXPENSE: { label: 'saída', cor: 'saidas' },
  DAILY: { label: 'diário', cor: 'diarios' },
  SAVING: { label: 'economia', cor: 'economias' },
  CARD: { label: 'cartão', cor: 'cartao' },
};
const STATUS: Record<ItemStatus, string> = {
  NEW: 'novo', DUPLICATE: 'já lançado', DIFFERENT: 'valor diferente', BLOCKED: 'não dá para importar',
};

@Component({
  selector: 'app-importar',
  imports: [FormsModule, RouterLink, CardDialog, ReserveDialog, ImportAccountDialog, AvatarMenu],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Importar planilha</h1>
          <p class="sub">Traga os lançamentos de uma planilha .xlsx com as colunas data, entrada, saída, diário, economia e cartão</p>
        </div>
        @if (vp.mobile()) { <app-avatar-menu /> }
      </div>

      <div class="painel envio">
        <label class="arquivo" [class.arrastando]="arrastando()" (dragover)="$event.preventDefault(); arrastando.set(true)"
               (dragleave)="arrastando.set(false)" (drop)="soltar($event)">
          <input type="file" accept=".xlsx,.xlsm,.xls" (change)="escolher($event)" />
          <span class="icone">⇪</span>
          <span><strong>{{ arquivo()?.name ?? 'Escolha a planilha' }}</strong>
            <span class="suave">{{ arquivo() ? ' · trocar arquivo' : ' ou arraste aqui' }}</span></span>
        </label>
        <div class="opcoes">
          <label class="opcao">
            <span class="rotulo">Ano dos meses sem ano</span>
            <input class="ano mono" type="number" [ngModel]="ano()" (ngModelChange)="ano.set($event); reler()" min="2000" max="2100" />
          </label>
        </div>
        <p class="dica suave">
          Uma aba por ano com os meses lado a lado, uma aba por mês ou blocos um embaixo do outro: o título do mês fica acima do cabeçalho.
          Somas como <span class="mono">=68,49+36,84</span> viram um lançamento por valor, e o comentário da célula vira a descrição.
          A coluna cartão vira compra no cartão escolhido abaixo e pesa no saldo no vencimento da fatura.
        </p>
      </div>

      @if (erro(); as e) { <div class="aviso erro">{{ e }}</div> }
      @if (lendo()) { <div class="aviso">Lendo a planilha…</div> }

      @if (resultado(); as r) {
        <div class="aviso ok">
          <strong>{{ r.created }} {{ r.created === 1 ? 'lançamento criado' : 'lançamentos criados' }}.</strong>
          @if (r.duplicates) { {{ r.duplicates }} já estavam lançados e foram pulados. }
          @if (r.adjusted.length) { O saldo de {{ r.adjusted.join(', ') }} agora conta desde o primeiro mês importado. }
          <a routerLink="/saldos" class="link">Ver em Saldos</a>
          @for (e of r.errors; track $index) { <div class="neg">{{ e }}</div> }
        </div>
      }

      @if (previa(); as p) {
        <div class="kpis">
          <div class="kpi destaque"><span class="rotulo">Novos</span><span class="valor">{{ p.counts.newItems }}</span><span class="detalhe">dias com valor que o app ainda não tem</span></div>
          <div class="kpi"><span class="rotulo">Já lançados</span><span class="valor">{{ p.counts.duplicates }}</span><span class="detalhe">mesmo valor no mesmo dia: são pulados</span></div>
          <div class="kpi"><span class="rotulo">Valor diferente</span><span class="valor">{{ p.counts.different }}</span><span class="detalhe">marque para lançar só a diferença</span></div>
          <div class="kpi" [class.alerta]="p.counts.blocked > 0"><span class="rotulo">Não importáveis</span><span class="valor">{{ p.counts.blocked }}</span><span class="detalhe">veja o motivo em cada linha</span></div>
        </div>

        <div class="painel destinos">
          <div class="painel-titulo"><strong>Para onde vai cada coluna</strong></div>
          <div class="grade">
            <label class="destino">
              <span class="rotulo"><span class="ponto" style="background:var(--entradas)"></span>Entradas e saídas</span>
              <select [ngModel]="p.targets.incomeAndExpenseAccountId ?? ''" (ngModelChange)="escolher_('main', $event)" [class.falta]="!p.targets.incomeAndExpenseAccountId">
                @if (!p.targets.incomeAndExpenseAccountId) { <option value="">Nenhuma conta</option> }
                @for (a of contas(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
              </select>
              <button type="button" class="link" (click)="abrir('conta')">+ Nova conta</button>
            </label>
            <label class="destino">
              <span class="rotulo"><span class="ponto" style="background:var(--diarios)"></span>Diários</span>
              <select [ngModel]="p.targets.dailyAccountId ?? ''" (ngModelChange)="escolher_('daily', $event)">
                @if (!p.targets.dailyAccountId) { <option value="">Carteira (criada ao importar)</option> }
                @for (a of carteiras(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
              </select>
              <button type="button" class="link" (click)="abrir('carteira')">+ Nova carteira</button>
            </label>
            <label class="destino">
              <span class="rotulo"><span class="ponto" style="background:var(--economias)"></span>Economias</span>
              <select [ngModel]="p.targets.savingAccountId ?? ''" (ngModelChange)="escolher_('saving', $event)" [class.falta]="!p.targets.savingAccountId">
                @if (!p.targets.savingAccountId) { <option value="">Nenhum destino</option> }
                @for (a of reservas(); track a.id) { <option [value]="a.id">{{ a.name }}</option> }
              </select>
              <button type="button" class="link" (click)="abrir('reserva')">+ Novo destino</button>
            </label>
            <label class="destino">
              <span class="rotulo"><span class="ponto" style="background:var(--cartao)"></span>Cartão</span>
              <select [ngModel]="p.targets.cardId ?? ''" (ngModelChange)="escolher_('card', $event)" [class.falta]="!p.targets.cardId">
                @if (!p.targets.cardId) { <option value="">Nenhum cartão</option> }
                @for (c of cartoes(); track c.id) { <option [value]="c.id">{{ c.bank || c.name }}</option> }
              </select>
              <button type="button" class="link" (click)="abrir('cartao')">+ Nova fatura</button>
            </label>
          </div>
        </div>

        @if (p.warnings.length) {
          <div class="aviso">
            <strong>Avisos da leitura</strong>
            @for (w of p.warnings; track $index) { <div>{{ w }}</div> }
          </div>
        }

        @if (ajusteSaldo(); as aj) {
          <label class="aviso historico">
            <span class="marcar"><input type="checkbox" [checked]="contarHistorico()" (change)="contarHistorico.set($any($event.target).checked)" />
              <strong>Contar os meses passados no saldo</strong></span>
            <span>
              O saldo inicial de {{ aj.contas }} passa a valer desde {{ aj.desde }}, para os lançamentos antigos entrarem no saldo,
              como na planilha, que começa do zero no primeiro mês. Se a conta tinha dinheiro antes disso, ajuste o saldo inicial em Contas.
              Desmarcado, os meses passados ficam só no histórico.
            </span>
          </label>
        }
        @for (g of meses(); track g.month) {
          <div class="painel">
            <div class="painel-titulo mes">
              <label class="marcar">
                <input type="checkbox" [checked]="mesMarcado(g)" [indeterminate]="mesParcial(g)" [disabled]="!g.importable" (change)="marcarMes(g, $any($event.target).checked)" />
                <strong>{{ g.label }}</strong>
              </label>
              <span class="suave">{{ g.rows.length }} {{ g.rows.length === 1 ? 'célula' : 'células' }}</span>
              @if (g.past) { <span class="pill">mês passado</span> }
              <span class="spacer"></span>
              <span class="mono suave">{{ resumoMes(g) }}</span>
            </div>
            @for (r of g.rows; track r.key) {
              <div class="linha" [class.apagada]="r.item.status === 'DUPLICATE' || r.item.status === 'BLOCKED'">
                <input type="checkbox" [checked]="marcados().has(r.key)" [disabled]="!importavel(r.item)" (change)="alternar(r.key)" />
                <span class="c-dia mono">{{ dayMonth(r.item.date) }}</span>
                <span class="c-col"><span class="chip" [style.color]="'var(--' + col(r.item).cor + ')'" [style.background]="'var(--' + col(r.item).cor + '-suave)'">{{ col(r.item).label }}</span></span>
                <span class="c-desc">
                  @for (pt of r.item.parts; track $index) {
                    <span [class.suave]="!pt.description">{{ pt.description ?? padrao(r.item, pt) }}@if (r.item.parts.length > 1) { <span class="mono suave"> {{ money(pt.amountCents) }}</span> }</span>
                  }
                  @if (r.item.message) {
                    <span class="msg" [class.neg]="r.item.status === 'BLOCKED'">{{ r.item.message }}
                      @if (faltaDe(r.item); as f) { · <button type="button" class="link" (click)="abrir(f)">{{ botaoDe(f) }}</button> }
                    </span>
                  }
                </span>
                <span class="c-status"><span class="status" [attr.data-s]="r.item.status">{{ statusLabel(r.item) }}</span></span>
                <span class="c-valor mono">{{ money(r.item.sheetCents, r.item.column === 'SAVING' ? 'always' : 'auto') }}</span>
              </div>
            }
          </div>
        } @empty {
          <div class="painel"><div class="vazio-lista">Nenhum valor encontrado na planilha</div></div>
        }

        @if (meses().length) {
          <div class="rodape-fixo">
            <span class="suave">{{ marcados().size }} de {{ totalImportavel() }} células marcadas · {{ previstos() }} lançamentos</span>
            <span class="spacer"></span>
            <button class="btn secundario" (click)="limpar()">Cancelar</button>
            <button class="btn primario" [disabled]="(!marcados().size && !(ajusteSaldo() && contarHistorico())) || salvando()" (click)="confirmar()">
              {{ salvando() ? 'Importando…' : !marcados().size ? 'Corrigir o saldo' : 'Importar ' + previstos() + (previstos() === 1 ? ' lançamento' : ' lançamentos') }}
            </button>
          </div>
        }
      }
    </div>

    @if (mostrarPendencias() && listaPendencias().length && !dialogo()) {
      <div class="fundo-dialogo" (click)="fecharPendencias()">
        <div class="dialogo largo" (click)="$event.stopPropagation()">
          <div class="topo">
            <h2>Falta definir para onde vão alguns valores</h2><span class="spacer"></span>
            <button type="button" class="fechar" (click)="fecharPendencias()" aria-label="Fechar">✕</button>
          </div>
          <p class="suave" style="font-size:13px">Crie o que falta e a prévia é refeita na hora. O que continuar faltando fica de fora da importação.</p>
          @for (pd of listaPendencias(); track pd.tipo) {
            <div class="pendencia" [class.ok]="pd.resolvida !== null">
              <div>
                <strong>{{ pd.titulo }}</strong>
                @if (pd.resolvida !== null) {
                  <div class="feito">✓ {{ pd.resolvida || 'Criado' }} · as células já entram na importação</div>
                } @else {
                  <div class="suave">{{ pd.texto }} · {{ pd.celulas }} {{ pd.celulas === 1 ? 'célula' : 'células' }}</div>
                }
              </div>
              <span class="spacer"></span>
              @if (pd.resolvida === null) {
                <button type="button" class="btn primario" (click)="abrir(pd.tipo)">{{ pd.botao }}</button>
              }
            </div>
          }
          <div class="acoes">
            @if (faltamAinda()) {
              <button type="button" class="btn secundario" (click)="fecharPendencias()">Importar sem eles</button>
            } @else {
              <button type="button" class="btn primario" (click)="fecharPendencias()">Continuar</button>
            }
          </div>
        </div>
      </div>
    }
    @switch (dialogo()) {
      @case ('conta') { <app-import-account-dialog type="CHECKING" (close)="fechouDialogo()" /> }
      @case ('carteira') { <app-import-account-dialog type="WALLET" (close)="fechouDialogo()" /> }
      @case ('reserva') { <app-reserve-dialog (close)="fechouDialogo()" /> }
      @case ('cartao') { <app-card-dialog (close)="fechouDialogo()" /> }
    }
  `,
  styles: `
    .envio { padding: 20px; display: flex; flex-direction: column; gap: 16px; }
    .arquivo { display: flex; align-items: center; gap: 12px; padding: 18px 20px; border: 1.5px dashed var(--borda); border-radius: 12px; cursor: pointer; background: var(--superficie-sutil); }
    .arquivo.arrastando, .arquivo:hover { border-color: var(--marca); background: var(--marca-suave); }
    .arquivo input { display: none; }
    .arquivo .icone { font-size: 20px; color: var(--marca); }
    .opcoes { display: flex; gap: 28px; flex-wrap: wrap; align-items: flex-end; }
    .opcao { display: flex; flex-direction: column; gap: 6px; }
    .opcao .rotulo { font-size: 12px; font-weight: 500; color: var(--texto-suave); }
    .ano { width: 96px; padding: 6px 10px; border: 1px solid var(--borda); border-radius: 8px; font-size: 14px; }
    .dica { font-size: 13px; line-height: 1.5; }
    .aviso { padding: 12px 16px; border-radius: 12px; background: var(--superficie); border: 1px solid var(--borda); font-size: 13px; display: flex; flex-direction: column; gap: 4px; }
    .aviso.erro { background: var(--negativo-suave); border-color: var(--negativo-suave); color: var(--negativo); }
    .aviso.ok { background: var(--marca-suave); border-color: var(--marca-suave); color: var(--marca); }
    .destinos .grade { display: grid; grid-template-columns: repeat(4, 1fr); gap: 16px; padding: 0 20px 18px; }
    .destino { display: flex; flex-direction: column; gap: 6px; }
    .destino .rotulo { display: flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 500; color: var(--texto-suave); }
    .destino .ponto { width: 8px; height: 8px; border-radius: 50%; }
    .destino select { padding: 7px 10px; border: 1px solid var(--borda); border-radius: 8px; font-size: 14px; background: var(--superficie); color: var(--texto); }
    .destino select.falta { border-color: var(--negativo); color: var(--negativo); }
    .destino .link { align-self: flex-start; }
    .pendencia { display: flex; align-items: center; gap: 12px; padding: 12px 14px; border: 1px solid var(--borda); border-radius: 10px; font-size: 14px; }
    .historico { cursor: pointer; }
    .historico .marcar { text-transform: none; }
    .pendencia .suave { font-size: 12px; margin-top: 2px; }
    .pendencia.ok { background: var(--marca-suave); border-color: var(--entradas); color: var(--marca); }
    .pendencia .feito { font-size: 12px; margin-top: 2px; font-weight: 500; }
    .msg .link { font-size: 12px; }
    .mes { border-bottom: 1px solid var(--borda); background: var(--superficie-sutil); }
    .marcar { display: flex; align-items: center; gap: 8px; text-transform: capitalize; }
    .pill { font-size: 11px; padding: 2px 8px; border-radius: 99px; background: var(--pill); color: var(--texto-suave); }
    .linha { display: flex; align-items: center; gap: 14px; padding: 10px 20px; border-bottom: 1px solid var(--borda); font-size: 14px; }
    .linha:last-child { border-bottom: 0; }
    .linha.apagada { color: var(--texto-suave); }
    .c-dia { width: 56px; }
    .c-col { width: 90px; }
    .chip { font-size: 12px; font-weight: 500; padding: 3px 8px; border-radius: 6px; }
    .c-desc { flex: 1 0 0; min-width: 1px; display: flex; flex-direction: column; gap: 2px; }
    .msg { font-size: 12px; color: var(--texto-suave); }
    .msg.neg { color: var(--negativo); }
    .c-status { width: 150px; }
    .status { font-size: 12px; padding: 2px 8px; border-radius: 99px; background: var(--pill); color: var(--texto-suave); }
    .status[data-s='NEW'] { background: var(--marca-suave); color: var(--marca); }
    .status[data-s='DIFFERENT'] { background: var(--diarios-suave); color: #8a6400; }
    .status[data-s='BLOCKED'] { background: var(--negativo-suave); color: var(--negativo); }
    .c-valor { width: 130px; text-align: right; font-weight: 500; }
    .rodape-fixo { position: sticky; bottom: 0; display: flex; align-items: center; gap: 10px; padding: 14px 20px; background: var(--superficie); border: 1px solid var(--borda); border-radius: 14px; box-shadow: 0 -4px 16px rgba(0,0,0,.04); }
    .vazio-lista { padding: 28px; text-align: center; color: var(--texto-suave); }
    @media (max-width: 760px) {
      .envio { padding: 14px; }
      .arquivo { padding: 16px; }
      .opcoes { gap: 16px; }
      .destinos .grade { grid-template-columns: 1fr 1fr; padding: 0 14px 14px; gap: 12px; }
      .linha { flex-wrap: wrap; gap: 6px 10px; padding: 10px 14px; }
      .c-dia { width: auto; }
      .c-col { width: auto; }
      .c-desc { flex-basis: 100%; order: 5; }
      .c-status { width: auto; }
      .c-valor { width: auto; margin-left: auto; }
      .rodape-fixo { flex-wrap: wrap; padding: 12px 14px; bottom: calc(84px + env(safe-area-inset-bottom)); }
    }
  `,
})
export class ImportarPage {
  protected readonly vp = inject(Viewport);
  private readonly http = inject(HttpClient);
  protected readonly store = inject(Store);
  protected readonly money = money;
  protected readonly dayMonth = dayMonth;

  protected readonly arquivo = signal<File | null>(null);
  protected readonly ano = signal(Number(this.store.todayIso().slice(0, 4)) || new Date().getFullYear());
  protected readonly previa = signal<Preview | null>(null);
  protected readonly marcados = signal<Set<string>>(new Set());
  protected readonly lendo = signal(false);
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly resultado = signal<ConfirmResult | null>(null);
  protected readonly arrastando = signal(false);
  /** Destinos escolhidos; vazio é a escolha automática do servidor. */
  private readonly escolha = signal<{ main?: string; daily?: string; saving?: string; card?: string }>({});
  protected readonly dialogo = signal<Falta | null>(null);
  /** Tudo que faltou desde que o arquivo foi lido: o que já foi resolvido continua no popup, em verde. */
  private readonly vistas = signal<Pendencia[]>([]);
  protected readonly listaPendencias = computed<PendenciaVista[]>(() => {
    const atuais = new Set(this.pendencias().map((x) => x.tipo));
    const t = this.previa()?.targets;
    const nome = (f: Falta) => (f === 'conta' ? t?.incomeAndExpenseAccount : f === 'reserva' ? t?.savingAccount : f === 'cartao' ? t?.card : t?.dailyAccount) ?? '';
    return this.vistas().map((x) => ({ ...(this.pendencias().find((y) => y.tipo === x.tipo) ?? x), resolvida: atuais.has(x.tipo) ? null : nome(x.tipo) }));
  });
  protected readonly faltamAinda = computed(() => this.listaPendencias().some((x) => !x.resolvida));
  protected readonly mostrarPendencias = signal(false);
  private pendenciasDispensadas = false;
  private antesDoDialogo = new Set<string>();

  protected readonly contas = computed(() => this.store.accounts().filter((a) => !a.archived && a.type !== 'RESERVE' && a.type !== 'WALLET'));
  protected readonly carteiras = computed(() => this.store.accounts().filter((a) => !a.archived && a.type === 'WALLET'));
  protected readonly reservas = computed(() => this.store.accounts().filter((a) => !a.archived && a.type === 'RESERVE'));
  protected readonly cartoes = computed(() => this.store.cards().filter((c) => !c.archived));

  /** O que está bloqueando células por falta de conta, destino ou cartão. */
  protected readonly pendencias = computed<Pendencia[]>(() => {
    const p = this.previa();
    if (!p) return [];
    const bloqueados = p.items.filter((i) => i.status === 'BLOCKED');
    const n = (cols: ImportColumn[]) => bloqueados.filter((i) => cols.includes(i.column)).length;
    const out: Pendencia[] = [];
    // economia sem conta corrente só conta aqui quando o destino já existe; sem destino ela aparece no item do destino
    const semConta = n(['INCOME', 'EXPENSE']) + (p.targets.savingAccountId ? n(['SAVING']) : 0);
    if (!p.targets.incomeAndExpenseAccountId && semConta) {
      out.push({ tipo: 'conta', titulo: 'Conta corrente', texto: 'Recebe as entradas e paga as saídas e economias', celulas: semConta, botao: 'Criar conta' });
    }
    if (!p.targets.savingAccountId && n(['SAVING'])) {
      out.push({ tipo: 'reserva', titulo: 'Destino das economias', texto: 'Reserva para onde vai o que você guarda', celulas: n(['SAVING']), botao: 'Criar destino' });
    }
    if (!p.targets.cardId && n(['CARD'])) {
      out.push({ tipo: 'cartao', titulo: 'Cartão de crédito', texto: 'Recebe as compras da coluna cartão', celulas: n(['CARD']), botao: 'Criar fatura' });
    }
    return out;
  });

  constructor() {
    this.store.reload();
  }

  private readonly rows = computed<Row[]>(() =>
    (this.previa()?.items ?? []).map((item) => ({ key: `${item.date}|${item.column}`, item })));

  protected readonly meses = computed<MonthGroup[]>(() => {
    const cur = this.store.currentMonth();
    const map = new Map<string, Row[]>();
    for (const r of this.rows()) {
      const m = r.item.date.slice(0, 7);
      map.set(m, [...(map.get(m) ?? []), r]);
    }
    return [...map.entries()].sort((a, b) => a[0].localeCompare(b[0])).map(([month, rows]) => ({
      month, rows, past: month < cur,
      label: `${MONTHS[Number(month.slice(5, 7)) - 1]} ${month.slice(0, 4)}`,
      importable: rows.filter((r) => this.importavel(r.item)).length,
    }));
  });

  protected readonly contarHistorico = signal(true);
  /**
   * Primeiro dia do mês mais antigo que vai estar no app (marcado ou já lançado antes), quando ele é anterior ao saldo
   * inicial de alguma conta de destino. Conta os já lançados para corrigir uma importação feita antes deste ajuste.
   */
  protected readonly ajusteSaldo = computed(() => {
    const t = this.previa()?.targets;
    const sel = this.marcados();
    const datas = this.rows().filter((r) => sel.has(r.key) || r.item.status === 'DUPLICATE' || r.item.status === 'DIFFERENT')
      .map((r) => r.item.date).filter((d) => d < this.store.todayIso()).sort();
    if (!t || !datas.length) return null;
    const desde = datas[0].slice(0, 7) + '-01';
    const ids = [t.incomeAndExpenseAccountId, t.dailyAccountId, t.savingAccountId].filter((x): x is string => !!x);
    const contas = this.store.accounts().filter((a) => ids.includes(a.id) && a.initialBalanceDate > desde);
    if (!contas.length) return null;
    const { y, m } = { y: desde.slice(0, 4), m: Number(desde.slice(5, 7)) };
    return {
      iso: desde,
      desde: `01/${String(m).padStart(2, "0")}/${y}`,
      contas: contas.map((a) => `${a.name} (${money(a.initialBalanceCents)})`).join(', '),
    };
  });
  protected readonly totalImportavel = computed(() => this.rows().filter((r) => this.importavel(r.item)).length);

  /** Lançamentos que serão criados: uma célula nova com soma vira um por valor; diferença vira um só. */
  protected readonly previstos = computed(() => {
    const sel = this.marcados();
    return this.rows().filter((r) => sel.has(r.key))
      .reduce((n, r) => n + (r.item.status === 'NEW' ? r.item.parts.length : 1), 0);
  });

  protected col(i: PreviewItem) { return COLUMNS[i.column]; }

  protected faltaDe(i: PreviewItem): Falta | null {
    const t = this.previa()?.targets;
    if (i.status !== 'BLOCKED' || !t) return null;
    if (i.column === 'CARD' && !t.cardId) return 'cartao';
    if (i.column === 'SAVING' && !t.savingAccountId) return 'reserva';
    if (!t.incomeAndExpenseAccountId && i.column !== 'CARD' && i.column !== 'DAILY') return 'conta';
    return null;
  }
  protected botaoDe(f: Falta) {
    return { conta: 'criar conta', carteira: 'criar carteira', reserva: 'criar destino', cartao: 'criar fatura' }[f];
  }

  protected escolher_(campo: 'main' | 'daily' | 'saving' | 'card', id: string) {
    this.escolha.set({ ...this.escolha(), [campo]: id || undefined });
    this.reler();
  }

  protected abrir(f: Falta) {
    // guarda o que já existe para achar o que for criado e já escolher como destino
    this.antesDoDialogo = new Set([...this.store.accounts().map((a) => a.id), ...this.store.cards().map((c) => c.id)]);
    this.dialogo.set(f);
  }

  protected async fechouDialogo() {
    const f = this.dialogo();
    this.dialogo.set(null);
    await this.store.reload();
    const novo = (ids: string[]) => ids.find((id) => !this.antesDoDialogo.has(id));
    const contas = this.store.accounts();
    const criado = f === 'cartao' ? novo(this.store.cards().map((c) => c.id))
      : novo(contas.filter((a) => f === 'reserva' ? a.type === 'RESERVE' : f === 'carteira' ? a.type === 'WALLET' : a.type !== 'RESERVE' && a.type !== 'WALLET').map((a) => a.id));
    if (!criado || !f) return;
    const campo = { conta: 'main', carteira: 'daily', reserva: 'saving', cartao: 'card' }[f];
    this.escolha.set({ ...this.escolha(), [campo]: criado });
    this.reler();
  }

  protected fecharPendencias() {
    this.mostrarPendencias.set(false);
    this.pendenciasDispensadas = true;
  }
  /** Descrição que o lançamento recebe quando a célula não tem comentário (a mesma da tela Saldos). */
  protected padrao(i: PreviewItem, pt: Part) {
    const t = this.previa()?.targets;
    switch (i.column) {
      case 'INCOME': return 'Entrada';
      case 'EXPENSE': return 'Saída';
      case 'DAILY': return 'Gasto do dia';
      case 'SAVING': return pt.amountCents < 0 ? 'Resgate' : (t?.savingAccount ?? 'Economia');
      case 'CARD': return 'Compra no cartão';
    }
  }
  protected importavel(i: PreviewItem) { return i.status === 'NEW' || i.status === 'DIFFERENT'; }
  protected statusLabel(i: PreviewItem) {
    return i.status === 'DIFFERENT' ? `diferença ${money(i.amountCents, 'always')}` : STATUS[i.status];
  }

  protected mesMarcado(g: MonthGroup) {
    const sel = this.marcados();
    const imp = g.rows.filter((r) => this.importavel(r.item));
    return imp.length > 0 && imp.every((r) => sel.has(r.key));
  }
  protected mesParcial(g: MonthGroup) {
    const sel = this.marcados();
    const n = g.rows.filter((r) => sel.has(r.key)).length;
    return n > 0 && !this.mesMarcado(g);
  }
  protected marcarMes(g: MonthGroup, on: boolean) {
    const sel = new Set(this.marcados());
    for (const r of g.rows) {
      if (!this.importavel(r.item)) continue;
      if (on) sel.add(r.key); else sel.delete(r.key);
    }
    this.marcados.set(sel);
  }
  protected alternar(key: string) {
    const sel = new Set(this.marcados());
    if (sel.has(key)) sel.delete(key); else sel.add(key);
    this.marcados.set(sel);
  }
  protected resumoMes(g: MonthGroup) {
    const novos = g.rows.filter((r) => r.item.status === 'NEW').length;
    const dup = g.rows.filter((r) => r.item.status === 'DUPLICATE').length;
    return [novos ? `${novos} novos` : '', dup ? `${dup} já lançados` : ''].filter(Boolean).join(' · ');
  }

  protected escolher(ev: Event) {
    const input = ev.target as HTMLInputElement;
    const f = input.files?.[0];
    input.value = '';
    if (f) this.novo(f);
  }
  protected soltar(ev: DragEvent) {
    ev.preventDefault();
    this.arrastando.set(false);
    const f = ev.dataTransfer?.files?.[0];
    if (f) this.novo(f);
  }
  private novo(f: File) {
    this.previa.set(null);
    this.marcados.set(new Set());
    this.pendenciasDispensadas = false;
    this.vistas.set([]);
    this.mostrarPendencias.set(false);
    this.ler(f);
  }
  protected reler() {
    const f = this.arquivo();
    if (f) this.ler(f);
  }
  protected limpar() {
    this.pendenciasDispensadas = false;
    this.vistas.set([]);
    this.mostrarPendencias.set(false);
    this.arquivo.set(null);
    this.previa.set(null);
    this.marcados.set(new Set());
  }

  private async ler(f: File) {
    this.arquivo.set(f);
    this.erro.set(null);
    this.resultado.set(null);
    this.lendo.set(true);
    try {
      const form = new FormData();
      form.append('file', f, f.name);
      let params = new HttpParams();
      if (this.ano()) params = params.set('year', String(this.ano()));
      const e = this.escolha();
      if (e.main) params = params.set('incomeAndExpenseAccountId', e.main);
      if (e.daily) params = params.set('dailyAccountId', e.daily);
      if (e.saving) params = params.set('savingAccountId', e.saving);
      if (e.card) params = params.set('cardId', e.card);
      this.bloqueadosAntes = new Set((this.previa()?.items ?? []).filter((i) => i.status === 'BLOCKED').map((i) => `${i.date}|${i.column}`));
      const p = await firstValueFrom(this.http.post<Preview>('/api/imports/spreadsheet/preview', form, { params }));
      this.previa.set(p);
      // já vêm marcados os novos a partir do mês atual; meses passados ficam só como histórico (lançamentos antes
      // da data do saldo inicial da conta não mudam o saldo) e podem criar faturas antigas em aberto no cartão
      const antes = this.marcados();
      const releitura = antes.size > 0;
      this.marcados.set(new Set(p.items.filter((i) => i.status === 'NEW'
        && (releitura ? antes.has(`${i.date}|${i.column}`) || this.bloqueadosAntes.has(`${i.date}|${i.column}`) : true))
        .map((i) => `${i.date}|${i.column}`)));
      // falta conta, destino ou cartão: abre o popup para criar na hora
      const ja = new Set(this.vistas().map((x) => x.tipo));
      const novas = this.pendencias().filter((x) => !ja.has(x.tipo));
      if (novas.length) this.vistas.set([...this.vistas(), ...novas]);
      if (this.pendencias().length && !this.pendenciasDispensadas) this.mostrarPendencias.set(true);
    } catch (e) {
      this.previa.set(null);
      this.erro.set(errorMessage(e));
    } finally {
      this.lendo.set(false);
    }
  }

  private bloqueadosAntes = new Set<string>();

  protected async confirmar() {
    const sel = this.marcados();
    const items = this.rows().filter((r) => sel.has(r.key)).map((r) => ({
      date: r.item.date, column: r.item.column, parts: r.item.parts, acceptDifference: r.item.status === 'DIFFERENT',
    }));
    const t = this.previa()?.targets;
    const destinations = {
      incomeAndExpenseAccountId: t?.incomeAndExpenseAccountId, dailyAccountId: t?.dailyAccountId,
      savingAccountId: t?.savingAccountId, cardId: t?.cardId,
    };
    // também vale com a carteira que ainda vai ser criada: ela nasce com o saldo desde o primeiro mês
    const aj = this.ajusteSaldo();
    const primeiro = items.map((i) => i.date).sort()[0];
    const balancesFrom = !this.contarHistorico() ? null
      : aj ? aj.iso : primeiro && primeiro < this.store.todayIso() ? primeiro.slice(0, 7) + '-01' : null;
    if ((!items.length && !balancesFrom) || this.salvando()) return;
    this.salvando.set(true);
    this.erro.set(null);
    try {
      const r = await firstValueFrom(this.http.post<ConfirmResult>('/api/imports/spreadsheet/confirm', { items, destinations, balancesFrom }));
      this.resultado.set(r);
      this.previa.set(null);
      this.marcados.set(new Set());
      await this.store.reload();
    } catch (e) {
      this.erro.set(errorMessage(e));
    } finally {
      this.salvando.set(false);
    }
  }
}
