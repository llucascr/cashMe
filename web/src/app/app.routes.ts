import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes } from '@angular/router';
import { AuthService } from './auth.service';

const requireLogin: CanActivateFn = () =>
  inject(AuthService).loggedIn() ? true : inject(Router).parseUrl('/login');

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./pages/login.page').then((m) => m.LoginPage) },
  {
    path: '',
    canActivate: [requireLogin],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'hoje' },
      { path: 'hoje', loadComponent: () => import('./pages/today.page').then((m) => m.TodayPage) },
      { path: 'lancamentos', loadComponent: () => import('./pages/movements.page').then((m) => m.MovementsPage) },
      { path: 'contas', loadComponent: () => import('./pages/accounts.page').then((m) => m.AccountsPage) },
      { path: 'cartoes', loadComponent: () => import('./pages/cards.page').then((m) => m.CardsPage) },
      { path: 'recorrencias', loadComponent: () => import('./pages/recurrences.page').then((m) => m.RecurrencesPage) },
      { path: 'tags', loadComponent: () => import('./pages/tags.page').then((m) => m.TagsPage) },
      { path: 'projecao', loadComponent: () => import('./pages/projection.page').then((m) => m.ProjectionPage) },
    ],
  },
  { path: '**', redirectTo: '' },
];
