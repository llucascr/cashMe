import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';
import { AuthService } from './auth.service';

const requireLogin: CanActivateFn = () =>
  inject(AuthService).loggedIn() ? true : inject(Router).parseUrl('/login');

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./pages/login.page').then((m) => m.LoginPage) },
  { path: 'cadastro', data: { modo: 'register' }, loadComponent: () => import('./pages/login.page').then((m) => m.LoginPage) },
  {
    path: '',
    canActivate: [requireLogin],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'saldos' },
      { path: 'saldos', loadComponent: () => import('./pages/saldos.page').then((m) => m.SaldosPage) },
      { path: 'lancamentos', loadComponent: () => import('./pages/lancamentos.page').then((m) => m.LancamentosPage) },
      { path: 'faturas', loadComponent: () => import('./pages/faturas.page').then((m) => m.FaturasPage) },
      { path: 'cartoes', redirectTo: 'faturas' },
      { path: 'economias', loadComponent: () => import('./pages/economias.page').then((m) => m.EconomiasPage) },
      { path: 'tags', loadComponent: () => import('./pages/tags.page').then((m) => m.TagsPage) },
      { path: 'contas', loadComponent: () => import('./pages/accounts.page').then((m) => m.AccountsPage) },
      { path: 'importar', loadComponent: () => import('./pages/importar.page').then((m) => m.ImportarPage) },
      { path: 'bancos', loadComponent: () => import('./pages/open-finance.page').then((m) => m.OpenFinancePage) },
      { path: 'recorrencias', loadComponent: () => import('./pages/recurrences.page').then((m) => m.RecurrencesPage) },
    ],
  },
  { path: '**', redirectTo: '' },
];
