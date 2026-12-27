import { Card } from './models';

/** Bancos sugeridos no cadastro, com a cor de cada um (cor cheia e fundo claro). */
const BANKS: { name: string; color: string; soft: string; match: RegExp }[] = [
  { name: 'Nubank', color: '#7a1fb8', soft: '#f1e6f8', match: /^nu(bank)?\b/ },
  { name: 'Itaú', color: '#b84d06', soft: '#fbeadd', match: /^itau\b/ },
  { name: 'C6 Bank', color: '#262b31', soft: '#e9eaec', match: /^c6\b/ },
  { name: 'Bradesco', color: '#b3122f', soft: '#f9e5e9', match: /^bradesco\b/ },
  { name: 'Santander', color: '#c1140f', soft: '#fbe6e5', match: /^santander\b/ },
  { name: 'Banco do Brasil', color: '#1f4e9e', soft: '#e5ecf7', match: /^(banco do brasil|bb)\b/ },
  { name: 'Caixa', color: '#0a62a3', soft: '#e2eef7', match: /^caixa\b/ },
  { name: 'Inter', color: '#b85200', soft: '#fbeadc', match: /^(banco )?inter\b/ },
  { name: 'Mercado Pago', color: '#006a9e', soft: '#e0f0f8', match: /^mercado pago\b/ },
  { name: 'PicPay', color: '#0b7a3e', soft: '#e1f3e9', match: /^picpay\b/ },
  { name: 'XP', color: '#3a3a3a', soft: '#ebebeb', match: /^xp\b/ },
];

/** Cores antigas do cadastro, para banco fora da lista. */
const FALLBACK: Record<string, { color: string; soft: string }> = {
  VIOLET: { color: '#5b34c4', soft: '#ece7fa' },
  GREEN: { color: '#0f5a43', soft: '#e1efea' },
  GRAPHITE: { color: '#262b31', soft: '#e9eaec' },
};

export const BANK_NAMES = BANKS.map((b) => b.name);

/** Mesma comparação da API: sem diferenciar maiúsculas, acentos e espaços. */
export function bankKey(bank: string | null | undefined): string {
  return (bank ?? '').trim().normalize('NFD').replace(/\p{M}/gu, '').replace(/\s+/g, ' ').toLowerCase();
}

/** Grafia da lista para banco conhecido ("nubank" vira "Nubank"); os outros ficam como foram digitados. */
export function bankLabel(bank: string): string {
  return BANK_NAMES.find((n) => bankKey(n) === bankKey(bank)) ?? bank.trim();
}

export function knownBank(bank: string | null | undefined): boolean {
  const key = bankKey(bank);
  return BANKS.some((b) => b.match.test(key));
}

export function bankColor(card: Card | undefined): { color: string; soft: string } {
  const key = bankKey(card?.bank);
  return BANKS.find((b) => key && b.match.test(key)) ?? FALLBACK[card?.color ?? 'VIOLET'] ?? FALLBACK['VIOLET'];
}

/** Nome da fatura: o banco ou, enquanto ele não foi informado, o apelido do cadastro. */
export function invoiceName(card: Card | undefined): string {
  return card?.bank || card?.name || 'Cartão';
}

/** Uma escolha por cartão físico ou virtual, no formato "c:fatura:cartão" usado nos campos de origem. */
export function cardOptions(cards: Card[]): { value: string; label: string }[] {
  return cards.flatMap((c) => c.numbers.length
    ? c.numbers.map((n) => ({ value: `c:${c.id}:${n.id}`, label: `${invoiceName(c)} •••• ${n.lastDigits}${n.virtual ? ' (virtual)' : ''}` }))
    : [{ value: `c:${c.id}:`, label: invoiceName(c) }]);
}
