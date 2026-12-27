import { Component, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../api.service';
import {
  Account, ACCOUNT_TYPE_LABEL, BankAccount, BankConnection, BankTransaction, Card, CONNECTION_STATUS_LABEL,
  OUTCOME_LABEL,
} from '../models';
import { brl, dateBr } from '../money';
import { AvatarMenu, Viewport } from '../mobile';
import { PluggyConnectService } from '../pluggy-connect.service';

/**
 * Bancos conectados pelo Open Finance (spec 002 do backend). O usuário conecta o banco na janela da Pluggy, liga cada
 * conta do banco a uma conta, reserva ou cartão do CashMe, e daí em diante o backend lança sozinho o que acontecer no
 * banco, sem mexer no que já estava lançado.
 */
@Component({
  selector: 'app-open-finance',
  imports: [FormsModule, AvatarMenu],
  template: `
    <div class="apoio">
    @if (vp.mobile()) { <div class="cabecalho-apoio"><h1>Bancos conectados</h1><app-avatar-menu /></div> } @else { <h1>Bancos conectados</h1> }
    @if (error()) { <div class="error">{{ error() }}</div> }
    <div class="card">
      <p class="muted" style="margin-top:0;margin-bottom:14px">Conecte seu banco pelo Open Finance. Daqui para frente, entradas, saídas,
        compras no cartão, pagamentos de fatura e economias viram lançamentos sozinhos. O que já está lançado no CashMe
        nunca é alterado: quando o banco informa algo que já existe, o CashMe só reconhece que é o mesmo.</p>
      <button class="primary" (click)="connect()" [disabled]="busy()">{{ busy() ? 'Abrindo…' : 'Conectar banco' }}</button>
    </div>

    @for (c of connections(); track c.id) {
      <div class="card">
        <div class="cabecalho-conexao">
          @if (c.connectorImageUrl) { <img [src]="c.connectorImageUrl" alt="" width="28" height="28" /> }
          <h2>{{ c.connectorName ?? 'Banco' }}</h2>
          <span class="badge" [class.alerta]="c.status === 'NEEDS_RECONNECT' || c.status === 'ERROR'">{{ statusLabel[c.status] }}</span>
          <span class="spacer"></span>
          @if (c.status === 'NEEDS_RECONNECT' || c.status === 'ERROR') {
            <button class="link" (click)="reconnect(c)">Reconectar</button>
          }
          <button class="link danger" (click)="disconnect(c)">Desconectar</button>
        </div>
        <p class="muted">
          Lança o que acontecer a partir de {{ dateBr(c.cutoffDate) }}.
          @if (c.lastSyncedAt) { Última atualização: {{ dateTime(c.lastSyncedAt) }}. }
          @if (c.statusMessage) { <br />{{ c.statusMessage }} }
        </p>
        <table>
          <thead><tr><th>Conta do banco</th><th class="num">Saldo no banco</th><th>Lançar em</th><th></th></tr></thead>
          <tbody>
            @for (a of c.accounts; track a.id) {
              <tr>
                <td>{{ a.name }} @if (a.numberEnding) { <span class="muted">…{{ a.numberEnding }}</span> }
                  @if (a.needsAttentionCount > 0) { <span class="badge alerta">{{ a.needsAttentionCount }} {{ a.needsAttentionCount === 1 ? 'precisa' : 'precisam' }} de atenção</span> }
                </td>
                <td class="num">{{ a.balanceCents === null ? '—' : brl(a.balanceCents) }}</td>
                <td>
                  @if (a.type === 'CREDIT') {
                    <select [ngModel]="a.linkedCardId ?? ''" (ngModelChange)="link(a, { cardId: $event || null })">
                      <option value="">Não lançar (sem ligação)</option>
                      @for (k of cards(); track k.id) { <option [value]="k.id">{{ k.bank || k.name }}</option> }
                    </select>
                  } @else {
                    <select [ngModel]="a.linkedAccountId ?? ''" (ngModelChange)="link(a, { accountId: $event || null })">
                      <option value="">Não lançar (sem ligação)</option>
                      @for (k of accounts(); track k.id) { <option [value]="k.id">{{ k.name }} ({{ typeLabel[k.type] }})</option> }
                    </select>
                  }
                </td>
                <td class="actions"><button class="link" (click)="toggleHistory(a)">{{ open() === a.id ? 'Fechar' : 'Histórico' }}</button></td>
              </tr>
              @if (open() === a.id) {
                <tr><td colspan="4">
                  <table class="historico">
                    <thead><tr><th>Data</th><th>Descrição</th><th class="num">Valor</th><th>Resultado</th></tr></thead>
                    <tbody>
                      @for (t of history(); track t.id) {
                        <tr [class.muted]="t.outcome === 'BEFORE_CUTOFF'">
                          <td>{{ dateBr(t.occurredOn) }}</td>
                          <td>{{ t.description }} @if (t.totalInstallments) { <span class="muted">({{ t.installmentNumber }}/{{ t.totalInstallments }})</span> }</td>
                          <td class="num" [class.neg]="t.direction === 'DEBIT'">{{ t.direction === 'DEBIT' ? '−' : '' }}{{ brl(t.amountCents) }}</td>
                          <td><span class="badge" [class.alerta]="t.outcome === 'NEEDS_ATTENTION'">{{ t.outcome ? outcomeLabel[t.outcome] : '—' }}</span></td>
                        </tr>
                      } @empty { <tr><td colspan="4" class="muted">Nenhuma transação recebida ainda.</td></tr> }
                    </tbody>
                  </table>
                </td></tr>
              }
            } @empty { <tr><td colspan="4" class="muted">As contas aparecem assim que o banco terminar de enviar os dados.</td></tr> }
          </tbody>
        </table>
      </div>
    }
    </div>
  `,
  styles: `
    .cabecalho-conexao { display: flex; align-items: center; gap: 10px; }
    .cabecalho-conexao h2 { margin: 0; }
    .cabecalho-conexao img { border-radius: 6px; }
    .spacer { flex: 1; }
    .badge { margin-left: 6px; }
    .badge.alerta { background: var(--negativo); color: #fff; }
    .historico { margin: 4px 0 8px; }
    select { max-width: 260px; }
  `,
})
export class OpenFinancePage implements OnInit, OnDestroy {
  protected readonly vp = inject(Viewport);
  private readonly api = inject(ApiService);
  private readonly pluggy = inject(PluggyConnectService);
  protected readonly brl = brl;
  protected readonly dateBr = dateBr;
  protected readonly statusLabel = CONNECTION_STATUS_LABEL;
  protected readonly outcomeLabel = OUTCOME_LABEL;
  protected readonly typeLabel = ACCOUNT_TYPE_LABEL;

  protected readonly connections = signal<BankConnection[]>([]);
  protected readonly accounts = signal<Account[]>([]);
  protected readonly cards = signal<Card[]>([]);
  protected readonly history = signal<BankTransaction[]>([]);
  protected readonly open = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  private poll: ReturnType<typeof setTimeout> | undefined;
  private polls = 0;

  ngOnInit() {
    this.loadAll();
  }

  ngOnDestroy() {
    clearTimeout(this.poll);
  }

  private async loadAll() {
    try {
      const [connections, accounts, cards] = await Promise.all([this.api.connections(), this.api.accounts(), this.api.cards()]);
      this.accounts.set(accounts.filter((a) => !a.archived));
      this.cards.set(cards.filter((c) => !c.archived));
      this.setConnections(connections);
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  private async reload() {
    try {
      this.setConnections(await this.api.connections());
      const id = this.open();
      if (id) this.history.set(await this.api.bankTransactions(id));
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  /** Enquanto alguma conexão sincroniza, confere de novo a cada 5 s (até 2 min). */
  private setConnections(list: BankConnection[]) {
    this.connections.set(list);
    clearTimeout(this.poll);
    if (list.some((c) => c.status === 'SYNCING') && this.polls < 24) {
      this.polls++;
      this.poll = setTimeout(() => this.reload(), 5000);
    }
  }

  async connect() {
    await this.runConnect();
  }

  async reconnect(c: BankConnection) {
    await this.runConnect(c);
  }

  private async runConnect(c?: BankConnection) {
    this.busy.set(true);
    this.error.set('');
    try {
      const result = await this.pluggy.open(c?.id);
      if (result && 'itemId' in result) {
        if (!c) await this.api.registerConnection(result.itemId);
        this.polls = 0;
        await this.reload();
      } else if (result && 'error' in result) {
        this.error.set('Não foi possível conectar o banco. Tente de novo.');
      }
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async disconnect(c: BankConnection) {
    if (!confirm(`Desconectar ${c.connectorName ?? 'este banco'}? Os lançamentos que já foram feitos continuam no CashMe.`)) return;
    try {
      await this.api.disconnect(c.id);
      await this.reload();
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  async link(a: BankAccount, body: { accountId?: string | null; cardId?: string | null }) {
    this.error.set('');
    try {
      await this.api.linkBankAccount(a.id, body);
      await this.reload();
    } catch (e) {
      this.error.set(errorMessage(e));
      await this.reload();
    }
  }

  async toggleHistory(a: BankAccount) {
    if (this.open() === a.id) {
      this.open.set(null);
      return;
    }
    this.open.set(a.id);
    this.history.set([]);
    try {
      this.history.set(await this.api.bankTransactions(a.id));
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  protected dateTime(iso: string) {
    return new Date(iso).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' });
  }
}
