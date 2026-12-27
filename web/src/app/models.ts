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
  /** Banco da fatura; nulo nos cadastros antigos, até ser informado. */
  bank: string | null;
  /** Cartões que caem nesta fatura. */
  numbers: CardNumber[];
}

export interface CardNumber { id: string; lastDigits: string; virtual: boolean; }

export type CardRequest = Omit<Card, 'id' | 'availableLimitCents' | 'numbers'> & {
  numbers: { id: string | null; lastDigits: string; virtual: boolean }[];
};

export type CardColor = 'VIOLET' | 'GREEN' | 'GRAPHITE';

export interface Invoice {
  id: string; cardId: string; referenceMonth: string; closingDate: string; dueDate: string;
  status: 'OPEN' | 'CLOSED' | 'PAID'; totalCents: number; paymentMovementId: string | null;
  /** Vem do banco conectado: só soma o que está nele. */
  bankSynced: boolean;
  /** Quanto o total do banco passa da soma das contas (juros, encargos, saldo anterior). */
  bankAdjustmentCents: number;
}

/** Subtotal de um cartão na fatura; sem cardNumberId são as compras sem cartão informado. */
export interface NumberTotal { cardNumberId: string | null; lastDigits: string | null; totalCents: number; count: number; }
export interface InvoiceDetail { invoice: Invoice; numbers: NumberTotal[]; movements: Movement[]; }
/** Faturas que vencem no mês. */
export interface InvoiceMonth { month: string; toPayCents: number; invoices: InvoiceDetail[]; }

export interface Movement {
  id: string; kind: MovementKind; status: MovementStatus; amountCents: number; occurredOn: string;
  description: string | null; accountId: string | null; cardId: string | null; invoiceId: string | null;
  destinationAccountId: string | null; paidInvoiceId: string | null; recurrenceId: string | null;
  installmentGroupId: string | null; installmentNumber: number | null; installmentsCount: number | null;
  tagIds: string[];
  /** Compra que o banco da fatura não informou: não soma no total. */
  outsideBank?: boolean;
  /** Compra no cartão cobrada no próprio dia, direto da conta (não entra na fatura). */
  chargedCardId?: string | null;
  /** Cartão da compra, entre os da fatura. */
  cardNumberId?: string | null;
}

export interface MovementRequest {
  kind: MovementKind; status?: MovementStatus | null; amountCents: number; occurredOn: string;
  description?: string | null; accountId?: string | null; cardId?: string | null;
  destinationAccountId?: string | null; tagIds?: string[]; installments?: number | null;
  chargedCardId?: string | null;
  /** Cartão da compra, entre os da fatura. */
  cardNumberId?: string | null;
}

export interface Recurrence {
  id: string; kind: MovementKind; amountCents: number; description: string; accountId: string | null;
  cardId: string | null; destinationAccountId: string | null; frequency: Frequency; intervalCount: number;
  startDate: string; endDate: string | null; generatedUntil: string | null; active: boolean;
  tagIds: string[]; nextOccurrence: string | null; cardNumberId?: string | null;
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

// Open Finance (Pluggy)
export type ConnectionStatus = 'SYNCING' | 'UPDATED' | 'NEEDS_RECONNECT' | 'ERROR';
export type PostingOutcome =
  | 'POSTED' | 'MATCHED' | 'BEFORE_CUTOFF' | 'WAITING_BANK' | 'WAITING_LINK' | 'NEEDS_ATTENTION' | 'NOT_POSTABLE';

export interface BankAccount {
  id: string; type: 'BANK' | 'CREDIT'; subtype: string | null; name: string | null; numberEnding: string | null;
  balanceCents: number | null; linkedAccountId: string | null; linkedCardId: string | null; needsAttentionCount: number;
}

export interface BankConnection {
  id: string; connectorName: string | null; connectorImageUrl: string | null; status: ConnectionStatus;
  statusMessage: string | null; cutoffDate: string; lastSyncedAt: string | null; accounts: BankAccount[];
}

export interface BankTransaction {
  id: string; bankAccountId: string; occurredOn: string; description: string | null; amountCents: number;
  direction: 'CREDIT' | 'DEBIT'; bankStatus: 'PENDING' | 'POSTED'; outcome: PostingOutcome | null;
  movementId: string | null; installmentNumber: number | null; totalInstallments: number | null;
}

export const CONNECTION_STATUS_LABEL: Record<ConnectionStatus, string> = {
  SYNCING: 'Sincronizando', UPDATED: 'Em dia', NEEDS_RECONNECT: 'Precisa reconectar', ERROR: 'Erro',
};

export const OUTCOME_LABEL: Record<PostingOutcome, string> = {
  POSTED: 'Lançada', MATCHED: 'Já estava lançada', BEFORE_CUTOFF: 'Antes da conexão', WAITING_BANK: 'Aguardando o banco',
  WAITING_LINK: 'Aguardando ligação', NEEDS_ATTENTION: 'Precisa de atenção', NOT_POSTABLE: 'Pagamento de fatura (não lançado)',
};
