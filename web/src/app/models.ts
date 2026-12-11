// Tipos espelhando o contrato da API (ver /v3/api-docs). Valores sempre em centavos.

export type AccountType = 'CHECKING' | 'WALLET' | 'SAVINGS' | 'RESERVE';
export type MovementKind = 'INCOME' | 'EXPENSE' | 'TRANSFER';
export type MovementStatus = 'PLANNED' | 'DONE';
export type Frequency = 'WEEKLY' | 'MONTHLY' | 'YEARLY';

export interface User { id: string; name: string; email: string; timezone: string; currency: string; }
export interface AuthResponse { accessToken: string; refreshToken: string; expiresIn: number; user: User; }

export interface Account {
  id: string; name: string; type: AccountType; initialBalanceCents: number;
  initialBalanceDate: string; archived: boolean; balanceTodayCents: number;
  goalCents: number | null; description: string | null;
}

export interface Card {
  id: string; name: string; limitCents: number; availableLimitCents: number;
  closingDay: number; dueDay: number; paymentAccountId: string; archived: boolean;
  lastDigits: string | null; color: CardColor; virtual: boolean;
}

export type CardColor = 'VIOLET' | 'GREEN' | 'GRAPHITE';

export interface Invoice {
  id: string; cardId: string; referenceMonth: string; closingDate: string; dueDate: string;
  status: 'OPEN' | 'CLOSED' | 'PAID'; totalCents: number; paymentMovementId: string | null;
}

export interface Movement {
  id: string; kind: MovementKind; status: MovementStatus; amountCents: number; occurredOn: string;
  description: string | null; accountId: string | null; cardId: string | null; invoiceId: string | null;
  destinationAccountId: string | null; paidInvoiceId: string | null; recurrenceId: string | null;
  installmentGroupId: string | null; installmentNumber: number | null; installmentsCount: number | null;
  tagIds: string[];
  /** Compra no cartão cobrada no próprio dia, direto da conta (não entra na fatura). */
  chargedCardId?: string | null;
}

export interface MovementRequest {
  kind: MovementKind; status?: MovementStatus | null; amountCents: number; occurredOn: string;
  description?: string | null; accountId?: string | null; cardId?: string | null;
  destinationAccountId?: string | null; tagIds?: string[]; installments?: number | null;
  chargedCardId?: string | null;
}

export interface Recurrence {
  id: string; kind: MovementKind; amountCents: number; description: string; accountId: string | null;
  cardId: string | null; destinationAccountId: string | null; frequency: Frequency; intervalCount: number;
  startDate: string; endDate: string | null; generatedUntil: string | null; active: boolean;
  tagIds: string[]; nextOccurrence: string | null;
}

export interface Tag { id: string; name: string; color: string; }

export interface UpcomingItem {
  date: string; type: 'MOVEMENT' | 'INVOICE'; description: string | null; amountCents: number; kind: string; id: string;
}

export interface Today {
  today: string; balanceTodayCents: number; endOfMonthBalanceCents: number; savingsGoalCents: number;
  daysRemaining: number; dailyAvailableCents: number; spentTodayCents: number; remainingTodayCents: number;
  firstNegativeDate: string | null; pendingCount: number; upcoming: UpcomingItem[];
}

export interface DayBalance { date: string; balanceCents: number; }
export interface MonthBalance { month: string; endBalanceCents: number; minBalanceCents: number; minBalanceDate: string; }
export interface Projection { from: string; to: string; days: DayBalance[]; months: MonthBalance[]; firstNegativeDate: string | null; }

export interface MonthSummary {
  month: string; incomeCents: number; expenseCents: number; savedCents: number; savingsGoalCents: number;
  reserveNetCents: number; expensesByTag: { tagId: string; name: string; color: string; totalCents: number }[];
  untaggedExpenseCents: number;
}

export const KIND_LABEL: Record<MovementKind, string> = { INCOME: 'Entrada', EXPENSE: 'Saída', TRANSFER: 'Transferência' };
export const ACCOUNT_TYPE_LABEL: Record<AccountType, string> = {
  CHECKING: 'Corrente', WALLET: 'Carteira', SAVINGS: 'Poupança', RESERVE: 'Reserva',
};
export const FREQUENCY_LABEL: Record<Frequency, string> = { WEEKLY: 'Semanal', MONTHLY: 'Mensal', YEARLY: 'Anual' };
