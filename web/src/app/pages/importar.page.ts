import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { errorMessage } from '../api.service';
import { dayMonth, money, MONTHS } from '../fmt';
import { Store } from '../store';

// Tipos da API de importação (/api/imports/spreadsheet)
type ImportColumn = 'INCOME' | 'EXPENSE' | 'DAILY' | 'SAVING' | 'CARD';
type ItemStatus = 'NEW' | 'DUPLICATE' | 'DIFFERENT' | 'BLOCKED';
type CardMode = 'PURCHASE' | 'ACCOUNT';
interface Part { amountCents: number; description: string | null; }
interface PreviewItem {
  date: string; column: ImportColumn; sheetCents: number; existingCents: number; amountCents: number;
  status: ItemStatus; message: string | null; parts: Part[]; cells: string[];
}
interface Preview {
  cardMode: CardMode; from: string | null; to: string | null; items: PreviewItem[]; warnings: string[];
  targets: { incomeAndExpenseAccount: string | null; dailyAccount: string | null; dailyAccountWillBeCreated: boolean; savingAccount: string | null; card: string | null };
  counts: { newItems: number; duplicates: number; different: number; blocked: number };
}
interface ConfirmResult { created: number; duplicates: number; skipped: number; errors: string[]; }

interface Row { key: string; item: PreviewItem; }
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
  imports: [FormsModule, RouterLink],
  template: `
    <div class="pagina">
      <div class="cabecalho">
        <div>
          <h1>Importar planilha</h1>
          <p class="sub">Traga os lançamentos de uma planilha .xlsx com as colunas data, entrada, saída, diário, economia e cartão</p>
        </div>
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
          <div class="opcao">
            <span class="rotulo">Coluna cartão entra como</span>
            <div class="segmento sutil">
              <button [class.ativo]="cardMode() === 'PURCHASE'" (click)="modo('PURCHASE')">Compra no cartão</button>
              <button [class.ativo]="cardMode() === 'ACCOUNT'" (click)="modo('ACCOUNT')">Saída da conta</button>
            </div>
          </div>
        </div>
        <p class="dica suave">
          Uma aba por ano com os meses lado a lado, uma aba por mês ou blocos um embaixo do outro: o título do mês fica acima do cabeçalho.
          Somas como <span class="mono">=68,49+36,84</span> viram um lançamento por valor, e o comentário da célula vira a descrição.
          @if (cardMode() === 'PURCHASE') { A compra entra no primeiro cartão e pesa no saldo no vencimento da fatura. }
          @else { O valor sai da conta corrente no próprio dia, como na fórmula de saldo da planilha. }
        </p>
      </div>

      @if (erro(); as e) { <div class="aviso erro">{{ e }}</div> }
      @if (lendo()) { <div class="aviso">Lendo a planilha…</div> }

      @if (resultado(); as r) {
        <div class="aviso ok">
          <strong>{{ r.created }} {{ r.created === 1 ? 'lançamento criado' : 'lançamentos criados' }}.</strong>
          @if (r.duplicates) { {{ r.duplicates }} já estavam lançados e foram pulados. }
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

        <div class="destinos suave">
          Entradas e saídas em <strong>{{ p.targets.incomeAndExpenseAccount ?? '—' }}</strong> ·
          diários em <strong>{{ p.targets.dailyAccount }}</strong>{{ p.targets.dailyAccountWillBeCreated ? ' (será criada)' : '' }} ·
          economias em <strong>{{ p.targets.savingAccount ?? '—' }}</strong>
          @if (p.cardMode === 'PURCHASE') { · cartão em <strong>{{ p.targets.card ?? '—' }}</strong> }
        </div>

        @if (p.warnings.length) {
          <div class="aviso">
            <strong>Avisos da leitura</strong>
            @for (w of p.warnings; track $index) { <div>{{ w }}</div> }
          </div>
        }

        @if (temPassado()) {
          <p class="dica suave">Meses passados vêm desmarcados: servem só de histórico, porque o saldo das contas começa na data do saldo inicial. Marque se quiser trazê-los.</p>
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
                  @if (r.item.message) { <span class="msg" [class.neg]="r.item.status === 'BLOCKED'">{{ r.item.message }}</span> }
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
            <button class="btn primario" [disabled]="!marcados().size || salvando()" (click)="confirmar()">
              {{ salvando() ? 'Importando…' : 'Importar ' + previstos() + (previstos() === 1 ? ' lançamento' : ' lançamentos') }}
            </button>
          </div>
        }
      }
    </div>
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
    .destinos { font-size: 13px; }
    .destinos strong { color: var(--texto); font-weight: 500; }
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
  `,
})
export class ImportarPage {
  private readonly http = inject(HttpClient);
  private readonly store = inject(Store);
  protected readonly money = money;
  protected readonly dayMonth = dayMonth;

  protected readonly arquivo = signal<File | null>(null);
  protected readonly ano = signal(Number(this.store.todayIso().slice(0, 4)) || new Date().getFullYear());
  protected readonly cardMode = signal<CardMode>('PURCHASE');
  protected readonly previa = signal<Preview | null>(null);
  protected readonly marcados = signal<Set<string>>(new Set());
  protected readonly lendo = signal(false);
  protected readonly salvando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly resultado = signal<ConfirmResult | null>(null);
  protected readonly arrastando = signal(false);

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

  protected readonly temPassado = computed(() => this.meses().some((g) => g.past && g.importable));
  protected readonly totalImportavel = computed(() => this.rows().filter((r) => this.importavel(r.item)).length);

  /** Lançamentos que serão criados: uma célula nova com soma vira um por valor; diferença vira um só. */
  protected readonly previstos = computed(() => {
    const sel = this.marcados();
    return this.rows().filter((r) => sel.has(r.key))
      .reduce((n, r) => n + (r.item.status === 'NEW' ? r.item.parts.length : 1), 0);
  });

  protected col(i: PreviewItem) { return COLUMNS[i.column]; }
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
    if (f) this.ler(f);
  }
  protected soltar(ev: DragEvent) {
    ev.preventDefault();
    this.arrastando.set(false);
    const f = ev.dataTransfer?.files?.[0];
    if (f) this.ler(f);
  }
  protected modo(m: CardMode) {
    if (this.cardMode() === m) return;
    this.cardMode.set(m);
    this.reler();
  }
  protected reler() {
    const f = this.arquivo();
    if (f) this.ler(f);
  }
  protected limpar() {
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
      let params = new HttpParams().set('cardMode', this.cardMode());
      if (this.ano()) params = params.set('year', String(this.ano()));
      const p = await firstValueFrom(this.http.post<Preview>('/api/imports/spreadsheet/preview', form, { params }));
      this.previa.set(p);
      // já vêm marcados os novos a partir do mês atual; meses passados ficam só como histórico (lançamentos antes
      // da data do saldo inicial da conta não mudam o saldo) e podem criar faturas antigas em aberto no cartão
      const cur = this.store.currentMonth();
      this.marcados.set(new Set(p.items.filter((i) => i.status === 'NEW' && i.date.slice(0, 7) >= cur)
        .map((i) => `${i.date}|${i.column}`)));
    } catch (e) {
      this.previa.set(null);
      this.erro.set(errorMessage(e));
    } finally {
      this.lendo.set(false);
    }
  }

  protected async confirmar() {
    const sel = this.marcados();
    const items = this.rows().filter((r) => sel.has(r.key)).map((r) => ({
      date: r.item.date, column: r.item.column, parts: r.item.parts, acceptDifference: r.item.status === 'DIFFERENT',
    }));
    if (!items.length || this.salvando()) return;
    this.salvando.set(true);
    this.erro.set(null);
    try {
      const r = await firstValueFrom(this.http.post<ConfirmResult>('/api/imports/spreadsheet/confirm', { items }));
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
