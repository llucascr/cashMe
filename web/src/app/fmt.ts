// Formatação no padrão do design: "R$ 3.434,10", "−R$ 45,90" (sinal de menos tipográfico), "+R$ 5.200,00".

const NUM = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const MINUS = '−';

/** Valor em reais. sign: 'auto' mostra só o menos; 'always' mostra + e −. */
export function money(cents: number | null | undefined, sign: 'auto' | 'always' | 'none' = 'auto'): string {
  const v = cents ?? 0;
  const abs = `R$ ${NUM.format(Math.abs(v) / 100)}`;
  if (sign === 'none') return abs;
  if (v < 0) return MINUS + abs;
  if (sign === 'always' && v > 0) return '+' + abs;
  return abs;
}

/** Sem o "R$": "+7.000,00", "−1.639,90". */
export function num(cents: number, sign: 'auto' | 'always' = 'auto'): string {
  const abs = NUM.format(Math.abs(cents) / 100);
  if (cents < 0) return MINUS + abs;
  return sign === 'always' && cents > 0 ? '+' + abs : abs;
}

/** Valor curto para gráficos: "1,2k", "−0,5k", "300". */
export function compact(cents: number): string {
  const v = cents / 100;
  const sign = v < 0 ? MINUS : '';
  const a = Math.abs(v);
  return sign + (a / 1000).toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 }) + 'k';
}

/** "1234,56" ou "1.234,56" em centavos. */
export function parseCents(text: string | number | null | undefined): number {
  if (text === null || text === undefined || text === '') return 0;
  if (typeof text === 'number') return Math.round(text * 100);
  let s = text.trim().replace(/\s|R\$/g, '');
  if (s.includes(',')) s = s.replace(/\./g, '').replace(',', '.');
  const value = Number(s);
  return Number.isFinite(value) ? Math.round(value * 100) : NaN;
}

export const MONTHS = ['janeiro', 'fevereiro', 'março', 'abril', 'maio', 'junho', 'julho', 'agosto', 'setembro', 'outubro', 'novembro', 'dezembro'];
export const MONTHS_SHORT = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez'];
export const WEEKDAYS = ['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sáb'];
const WEEKDAYS_LONG = ['Domingo', 'Segunda-feira', 'Terça-feira', 'Quarta-feira', 'Quinta-feira', 'Sexta-feira', 'Sábado'];

const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** Data ISO (AAAA-MM-DD) sem fuso. */
export function parts(iso: string): { y: number; m: number; d: number } {
  const [y, m, d] = iso.split('-').map(Number);
  return { y, m, d };
}
export function weekday(iso: string): number {
  const { y, m, d } = parts(iso);
  return new Date(Date.UTC(y, m - 1, d)).getUTCDay();
}
export function weekdayShort(iso: string): string { return WEEKDAYS[weekday(iso)]; }
export function isWeekend(iso: string): boolean { const w = weekday(iso); return w === 0 || w === 6; }
export function longDate(iso: string): string {
  const { y, m, d } = parts(iso);
  return `${WEEKDAYS_LONG[weekday(iso)]}, ${d} de ${MONTHS[m - 1]} de ${y}`;
}
/** "20/jan" */
export function dayMonth(iso: string): string {
  const { m, d } = parts(iso);
  return `${d}/${MONTHS_SHORT[m - 1]}`;
}
/** "12 dez" */
export function dayMonthSpace(iso: string): string {
  const { m, d } = parts(iso);
  return `${d} ${MONTHS_SHORT[m - 1]}`;
}

// Meses no formato "AAAA-MM"
export function ym(iso: string): string { return iso.slice(0, 7); }
export function addMonths(month: string, n: number): string {
  const [y, m] = month.split('-').map(Number);
  const t = y * 12 + (m - 1) + n;
  return `${Math.floor(t / 12)}-${String((t % 12) + 1).padStart(2, '0')}`;
}
export function monthName(month: string): string { return MONTHS[Number(month.slice(5, 7)) - 1]; }
export function monthTitle(month: string): string { if (!month) return ''; return `${cap(monthName(month))} ${month.slice(0, 4)}`; }
/** "dez/2026" */
export function monthShortYear(month: string): string { return `${MONTHS_SHORT[Number(month.slice(5, 7)) - 1]}/${month.slice(0, 4)}`; }
/** "jan/27" */
export function monthShortYY(month: string): string { return `${MONTHS_SHORT[Number(month.slice(5, 7)) - 1]}/${month.slice(2, 4)}`; }
export function monthShort(month: string): string { return MONTHS_SHORT[Number(month.slice(5, 7)) - 1]; }
export function daysInMonth(month: string): number {
  const [y, m] = month.split('-').map(Number);
  return new Date(Date.UTC(y, m, 0)).getUTCDate();
}
export function lastDay(month: string): string { return `${month}-${String(daysInMonth(month)).padStart(2, '0')}`; }
export function firstDay(month: string): string { return `${month}-01`; }
export function capitalize(s: string): string { return cap(s); }
