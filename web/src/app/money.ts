const BRL = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

export function brl(cents: number | null | undefined): string {
  return BRL.format((cents ?? 0) / 100);
}

/** Converte "1.234,56", "1234.56" ou "12" em centavos. */
export function toCents(text: string | number | null | undefined): number {
  if (text === null || text === undefined || text === '') return 0;
  if (typeof text === 'number') return Math.round(text * 100);
  let s = text.trim().replace(/\s|R\$/g, '');
  if (s.includes(',')) s = s.replace(/\./g, '').replace(',', '.');
  const value = Number(s);
  return Number.isFinite(value) ? Math.round(value * 100) : NaN;
}

export function fromCents(cents: number): string {
  return (cents / 100).toFixed(2).replace('.', ',');
}

export function todayIso(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export function dateBr(iso: string | null | undefined): string {
  if (!iso) return '';
  const [y, m, d] = iso.split('-');
  return `${d}/${m}/${y}`;
}
