/**
 * Cor do saldo previsto (issue #20): só a coluna de saldo muda de cor.
 * - `neg`: saldo negativo.
 * - `alerta` ("caindo muito"): positivo, mas abaixo de metade do maior saldo dos 30 dias anteriores.
 * - `ok`: o resto.
 * A mesma regra está no iOS (CashMeCore/BalanceTone.swift).
 */
export type Tom = 'ok' | 'alerta' | 'neg';

/** Quantos dias antes do dia entram no pico. */
export const JANELA_DIAS = 30;
/** Abaixo desta fração do pico, o saldo está "caindo muito". */
export const FRACAO_DO_PICO = 0.5;

export function tomDoSaldo(saldo: number, pico: number | null): Tom {
  if (saldo < 0) return 'neg';
  if (pico !== null && pico > 0 && saldo < pico * FRACAO_DO_PICO) return 'alerta';
  return 'ok';
}

function diaNum(iso: string): number {
  return Math.round(Date.UTC(+iso.slice(0, 4), +iso.slice(5, 7) - 1, +iso.slice(8, 10)) / 86_400_000);
}

/** Tom de cada dia de uma série de saldos diários (data ISO → centavos). */
export function tonsPorDia(saldos: Map<string, number>): Map<string, Tom> {
  const dias = [...saldos.entries()].map(([iso, v]) => ({ iso, n: diaNum(iso), v })).sort((a, b) => a.n - b.n);
  const out = new Map<string, Tom>();
  // janela deslizante com máximo monotônico: O(n)
  const fila: { n: number; v: number }[] = [];
  for (const d of dias) {
    while (fila.length && fila[0].n < d.n - JANELA_DIAS) fila.shift();
    out.set(d.iso, tomDoSaldo(d.v, fila.length ? fila[0].v : null));
    while (fila.length && fila[fila.length - 1].v <= d.v) fila.pop();
    fila.push({ n: d.n, v: d.v });
  }
  return out;
}
