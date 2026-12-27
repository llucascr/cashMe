import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom, Observable } from 'rxjs';
import {
  Account, AuthResponse, BankAccount, BankConnection, BankTransaction, Card, CardRequest, Invoice, InvoiceMonth, Movement, MovementRequest,
  MonthSummary, PostingOutcome, Projection, Recurrence, Tag, Today,
} from './models';

/** Cliente da API do CashMe. Métodos devolvem Promise para simplificar as telas. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  private p<T>(o: Observable<T>): Promise<T> {
    return firstValueFrom(o);
  }

  // autenticação
  register(body: { name: string; email: string; password: string; timezone?: string }) {
    return this.p(this.http.post<AuthResponse>('/api/auth/register', body));
  }
  login(body: { email: string; password: string }) {
    return this.p(this.http.post<AuthResponse>('/api/auth/login', body));
  }
  logout(refreshToken: string) {
    return this.p(this.http.post<void>('/api/auth/logout', { refreshToken }));
  }

  // contas
  accounts() { return this.p(this.http.get<Account[]>('/api/accounts')); }
  saveAccount(body: Partial<Account>, id?: string) {
    return this.p(id ? this.http.put<Account>(`/api/accounts/${id}`, body) : this.http.post<Account>('/api/accounts', body));
  }
  archiveAccount(id: string) { return this.p(this.http.delete<void>(`/api/accounts/${id}`)); }

  // cartões e faturas
  cards() { return this.p(this.http.get<Card[]>('/api/cards')); }
  saveCard(body: CardRequest, id?: string) {
    return this.p(id ? this.http.put<Card>(`/api/cards/${id}`, body) : this.http.post<Card>('/api/cards', body));
  }
  archiveCard(id: string) { return this.p(this.http.delete<void>(`/api/cards/${id}`)); }
  /** Junta a fatura `id` à de destino, do mesmo banco. Não dá para desfazer. */
  mergeCard(id: string, targetCardId: string) {
    return this.p(this.http.post<Card>(`/api/cards/${id}/merge`, { targetCardId }));
  }
  /** Faturas que vencem no mês; sem mês, a API escolhe o da primeira fatura a pagar. */
  invoiceMonth(month?: string) {
    return this.p(this.http.get<InvoiceMonth>('/api/invoices/month', { params: month ? { month } : {} }));
  }
  allInvoices() { return this.p(this.http.get<Invoice[]>('/api/invoices')); }
  invoices(cardId: string) { return this.p(this.http.get<Invoice[]>(`/api/cards/${cardId}/invoices`)); }
  invoiceMovements(id: string) { return this.p(this.http.get<Movement[]>(`/api/invoices/${id}/movements`)); }
  payInvoice(id: string, body: { accountId?: string | null; paidOn?: string | null }) {
    return this.p(this.http.post<Invoice>(`/api/invoices/${id}/payment`, body));
  }
  unpayInvoice(id: string) { return this.p(this.http.delete<Invoice>(`/api/invoices/${id}/payment`)); }

  // lançamentos
  movements(filter: Record<string, string | null | undefined>) {
    let params = new HttpParams();
    for (const [k, v] of Object.entries(filter)) if (v) params = params.set(k, v);
    return this.p(this.http.get<Movement[]>('/api/movements', { params }));
  }
  pending() { return this.p(this.http.get<Movement[]>('/api/movements/pending')); }
  createMovement(body: MovementRequest) { return this.p(this.http.post<Movement[]>('/api/movements', body)); }
  updateMovement(id: string, body: MovementRequest) { return this.p(this.http.put<Movement>(`/api/movements/${id}`, body)); }
  confirmMovement(id: string, body: { amountCents?: number | null; occurredOn?: string | null } = {}) {
    return this.p(this.http.post<Movement>(`/api/movements/${id}/confirm`, body));
  }
  deleteMovement(id: string) { return this.p(this.http.delete<void>(`/api/movements/${id}`)); }
  deleteInstallmentGroup(id: string) { return this.p(this.http.delete<void>(`/api/installment-groups/${id}`)); }

  // recorrências
  recurrences() { return this.p(this.http.get<Recurrence[]>('/api/recurrences')); }
  saveRecurrence(body: Partial<Recurrence>, id?: string) {
    return this.p(id ? this.http.put<Recurrence>(`/api/recurrences/${id}`, body) : this.http.post<Recurrence>('/api/recurrences', body));
  }
  deleteRecurrence(id: string) { return this.p(this.http.delete<void>(`/api/recurrences/${id}`)); }

  // tags
  tags() { return this.p(this.http.get<Tag[]>('/api/tags')); }
  saveTag(body: { name: string; color: string }, id?: string) {
    return this.p(id ? this.http.put<Tag>(`/api/tags/${id}`, body) : this.http.post<Tag>('/api/tags', body));
  }
  deleteTag(id: string) { return this.p(this.http.delete<void>(`/api/tags/${id}`)); }

  // plano, projeção e resumo
  plan(month: string) { return this.p(this.http.get<{ month: string; savingsGoalCents: number }>(`/api/plans/${month}`)); }
  savePlan(month: string, savingsGoalCents: number) {
    return this.p(this.http.put<{ month: string; savingsGoalCents: number }>(`/api/plans/${month}`, { savingsGoalCents }));
  }
  today() { return this.p(this.http.get<Today>('/api/today')); }
  projection(from?: string, to?: string) {
    let params = new HttpParams();
    if (from) params = params.set('from', from);
    if (to) params = params.set('to', to);
    return this.p(this.http.get<Projection>('/api/projection', { params }));
  }
  summary(month: string) { return this.p(this.http.get<MonthSummary>(`/api/summary/${month}`)); }

  // Open Finance (Pluggy)
  connectToken(connectionId?: string) {
    return this.p(this.http.post<{ accessToken: string; includeSandbox: boolean; updateItem: string | null }>(
      '/api/open-finance/connect-token', { connectionId: connectionId ?? null }));
  }
  registerConnection(itemId: string) {
    return this.p(this.http.post<BankConnection>('/api/open-finance/connections', { itemId }));
  }
  connections() { return this.p(this.http.get<BankConnection[]>('/api/open-finance/connections')); }
  disconnect(id: string) { return this.p(this.http.delete<void>(`/api/open-finance/connections/${id}`)); }
  linkBankAccount(id: string, body: { accountId?: string | null; cardId?: string | null }) {
    return this.p(this.http.put<BankAccount>(`/api/open-finance/accounts/${id}/link`, body));
  }
  bankTransactions(bankAccountId: string, outcome?: PostingOutcome) {
    let params = new HttpParams().set('bankAccountId', bankAccountId);
    if (outcome) params = params.set('outcome', outcome);
    return this.p(this.http.get<BankTransaction[]>('/api/open-finance/transactions', { params }));
  }
}

/** Mensagem legível de um erro da API (ProblemDetail). */
export function errorMessage(err: unknown): string {
  if (err instanceof HttpErrorResponse) {
    const body = err.error as { detail?: string; title?: string } | null;
    if (body?.detail) return body.detail;
    if (err.status === 0) return 'Não consegui falar com a API. Ela está rodando em localhost:8080?';
    return body?.title ?? `Erro ${err.status}`;
  }
  return String(err);
}
