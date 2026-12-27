// Cria um usuário de demonstração com os dados usados nas telas do Figma.
// Uso: node web/scripts/seed-demo.mjs [http://localhost:8080]
// Login: demo@cashme.dev / cashme123. Pensado para "hoje" = 6/dez/2026, mas funciona em qualquer data.
const API = process.argv[2] ?? 'http://localhost:8080';
const EMAIL = 'demo@cashme.dev';
const PASSWORD = 'cashme123';
let token = '';

async function call(method, path, body) {
  const res = await fetch(API + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!res.ok) throw new Error(`${method} ${path} -> ${res.status} ${await res.text()}`);
  return res.status === 204 ? null : res.json();
}

const reais = (v) => Math.round(v * 100);

const auth = await call('POST', '/api/auth/register', { name: 'Lucas', email: EMAIL, password: PASSWORD, timezone: 'America/Sao_Paulo' })
  .catch(() => call('POST', '/api/auth/login', { email: EMAIL, password: PASSWORD }));
token = auth.accessToken;
if ((await call('GET', '/api/accounts')).length) {
  console.log('Usuário demo já tem dados; nada a fazer.');
  process.exit(0);
}

// Tags, com as cores da paleta do design
const C = { verde: '#1F9D6B', azul: '#2F6FDE', roxo: '#7A4FD6', laranja: '#E0A100', vermelho: '#D9533B', cinza: '#7A847F' };
const tagDefs = {
  trabalho: C.verde, casa: C.azul, reserva: C.azul, investimento: C.azul, mercado: C.laranja, streaming: C.roxo,
  impostos: C.cinza, roupas: C.roxo, viagem: C.laranja, 'alimentação': C.laranja, transporte: C.cinza,
  presentes: C.vermelho, natal: C.vermelho,
};
const tag = {};
for (const [name, color] of Object.entries(tagDefs)) tag[name] = (await call('POST', '/api/tags', { name, color })).id;

// Contas: o saldo inicial foi cadastrado hoje (6/dez); o histórico anterior não entra no saldo
const account = async (name, type, initial, date, extra = {}) =>
  (await call('POST', '/api/accounts', { name, type, initialBalanceCents: reais(initial), initialBalanceDate: date, archived: false, ...extra })).id;
const corrente = await account('Conta corrente', 'CHECKING', 2880, '2026-12-06');
const carteira = await account('Carteira', 'WALLET', 180, '2026-12-06');
const digital = await account('Conta digital', 'CHECKING', 420, '2026-12-06');
const reserva = await account('Reserva de emergência', 'RESERVE', 8750, '2026-01-01', { goalCents: reais(15000), description: 'Poupança · rende 100% do CDI' });
const invest = await account('Investimentos', 'RESERVE', 4420, '2026-01-01', { description: 'Tesouro e CDB' });
const viagem = await account('Viagem 2027', 'RESERVE', 1000, '2026-01-01', { goalCents: reais(6000), description: 'Conta separada · até jul/27' });

// Faturas: uma por banco. Os dois cartões do Nubank (físico e virtual) caem na mesma.
const fatura = async (bank, limit, closingDay, dueDay, numbers, color) =>
  call('POST', '/api/cards', {
    name: bank, bank, numbers, limitCents: reais(limit), closingDay, dueDay, paymentAccountId: corrente, archived: false, color, virtual: false,
  });
const nubank = await fatura('Nubank', 10000, 8, 15, [{ lastDigits: '3108', virtual: false }, { lastDigits: '0592', virtual: true }], 'VIOLET');
const itau = await fatura('Itaú', 4000, 3, 10, [{ lastDigits: '7741', virtual: false }], 'GREEN');
const principal = { cardId: nubank.id, cardNumberId: nubank.numbers[0].id };
const cVirtual = { cardId: nubank.id, cardNumberId: nubank.numbers[1].id };
const cViagem = { cardId: itau.id, cardNumberId: itau.numbers[0].id };

const mov = (kind, value, date, description, src, tags = [], extra = {}) =>
  call('POST', '/api/movements', {
    kind, amountCents: reais(value), occurredOn: date, description, status: 'DONE', tagIds: tags.map((t) => tag[t]), ...src, ...extra,
  });

// Histórico de jan a nov/2026 (fora do saldo, mas conta para tags e economias)
const aportes = { 1: 300, 2: 450, 3: 300, 4: 300, 5: 600, 6: 300, 7: 300, 8: 250, 9: 300, 10: 700, 11: 450 };
for (let m = 1; m <= 11; m++) {
  const d = (day) => `2026-${String(m).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
  await mov('INCOME', 5200, d(5), 'Salário', { accountId: corrente }, ['trabalho']);
  if (m % 3 === 0) await mov('INCOME', 1800, d(12), 'Freela', { accountId: corrente }, ['trabalho']);
  await mov('EXPENSE', 1450, d(10), 'Aluguel', { accountId: corrente }, ['casa']);
  await mov('EXPENSE', 189.9, d(8), 'Internet e luz', { accountId: corrente }, ['casa']);
  await mov('EXPENSE', 300 + m * 3.5, d(2), 'Mercado', { accountId: corrente }, ['mercado']);
  await mov('EXPENSE', 92.4 + m, d(14), 'Padaria e lanches', { accountId: carteira }, ['alimentação']);
  await mov('EXPENSE', 71.3, d(16), 'Uber', { accountId: corrente }, ['transporte']);
  // aportes nas reservas
  const total = aportes[m];
  const extras = { 2: [['Viagem 2027', viagem, 150, 25, 'viagem']], 5: [['Tesouro Selic', invest, 300, 28, 'investimento']],
    10: [['Tesouro Selic', invest, 400, 28, 'investimento']], 11: [['Viagem 2027', viagem, 150, 25, 'viagem']] }[m] ?? [];
  const extraSum = extras.reduce((s, e) => s + e[2], 0);
  await mov('TRANSFER', total - extraSum, d(18), 'Reserva de emergência', { accountId: corrente, destinationAccountId: reserva }, ['reserva']);
  for (const [desc, dest, v, day, t] of extras) await mov('TRANSFER', v, d(day), desc, { accountId: corrente, destinationAccountId: dest }, [t]);
}
await mov('EXPENSE', 1960, '2026-01-20', 'IPTU 2026', { accountId: corrente }, ['casa', 'impostos']);

// Compras parceladas
await mov('EXPENSE', 4120, '2026-10-04', 'Notebook', principal, [], { installments: 10 });
await mov('EXPENSE', 599.7, '2026-11-04', 'Tênis', principal, ['roupas'], { installments: 3 });
await mov('EXPENSE', 1609.8, '2026-09-02', 'Passagem aérea', cViagem, ['viagem'], { installments: 6 });

// Dezembro, já realizado
await mov('EXPENSE', 312.45, '2026-12-01', 'Mercado', { accountId: corrente }, ['mercado']);
await mov('EXPENSE', 48.9, '2026-12-02', 'Farmácia', principal);
await mov('EXPENSE', 23.5, '2026-12-03', 'Uber', principal, ['transporte']);
await mov('EXPENSE', 45.9, '2026-12-06', 'Padaria', { accountId: carteira }, ['alimentação']);
await mov('EXPENSE', 268.2, '2026-11-20', 'Hotel', cViagem, ['viagem']);

// Previstos
await mov('INCOME', 1800, '2026-12-12', 'Freela · site da padaria', { accountId: corrente }, ['trabalho'], { status: 'PLANNED' });
await mov('EXPENSE', 120, '2026-12-20', 'Presente de Natal', principal, ['presentes', 'natal'], { status: 'PLANNED' });
await mov('EXPENSE', 3400, '2026-12-21', 'Hotel de Ano-Novo', principal, ['viagem'], { status: 'PLANNED' });
await mov('EXPENSE', 980, '2027-01-20', 'IPTU 2027', { accountId: corrente }, ['casa', 'impostos'], { status: 'PLANNED' });

// Recorrências (geram os previstos dos próximos 12 meses)
const rec = (kind, value, description, src, day, tags = [], start = '2026-12') =>
  call('POST', '/api/recurrences', {
    kind, amountCents: reais(value), description, frequency: 'MONTHLY', intervalCount: 1, startDate: `${start}-${String(day).padStart(2, '0')}`,
    tagIds: tags.map((t) => tag[t]), ...src,
  });
await rec('INCOME', 5200, 'Salário', { accountId: corrente }, 5, ['trabalho']);
await rec('EXPENSE', 189.9, 'Internet e luz', { accountId: corrente }, 8, ['casa']);
await rec('EXPENSE', 1450, 'Aluguel', { accountId: corrente }, 10, ['casa']);
await rec('TRANSFER', 300, 'Reserva de emergência', { accountId: corrente, destinationAccountId: reserva }, 18, ['reserva']);
await rec('EXPENSE', 55.9, 'Streaming de vídeo', principal, 3, ['streaming'], '2027-01');
await rec('EXPENSE', 21.9, 'Música', principal, 10, ['streaming']);
await rec('EXPENSE', 12.1, 'Armazenamento na nuvem', principal, 22, ['streaming']);
await rec('EXPENSE', 109.9, 'Academia', cViagem, 5, [], '2027-01');
await rec('EXPENSE', 34.9, 'App de idiomas', cVirtual, 14);
await rec('EXPENSE', 9.9, 'Jornal digital', cVirtual, 18);
await mov('EXPENSE', 55.9, '2026-12-03', 'Streaming de vídeo', principal, ['streaming']);
await mov('EXPENSE', 109.9, '2026-12-05', 'Academia', cViagem);

// Previstos de hoje para trás viram realizados
for (const p of await call('GET', '/api/movements/pending')) await call('POST', `/api/movements/${p.id}/confirm`, {});

// Faturas que já venceram ficam pagas no vencimento
const today = new Date().toISOString().slice(0, 10);
for (const c of [nubank.id, itau.id]) {
  for (const inv of await call('GET', `/api/cards/${c}/invoices`)) {
    if (inv.dueDate < today && inv.status !== 'PAID' && inv.totalCents > 0) {
      await call('POST', `/api/invoices/${inv.id}/payment`, { paidOn: inv.dueDate });
    }
  }
}

await call('PUT', '/api/plans/2026-12', { savingsGoalCents: reais(500) });
console.log(`Pronto. Entre com ${EMAIL} / ${PASSWORD}`);
