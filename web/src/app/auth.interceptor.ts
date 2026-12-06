import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { HttpClient } from '@angular/common/http';
import { AuthService } from './auth.service';
import { AuthResponse } from './models';

/** Põe o Bearer em toda chamada e, num 401, tenta uma vez trocar o refresh token. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const http = inject(HttpClient);
  const router = inject(Router);

  const withToken = (r: HttpRequest<unknown>) =>
    auth.accessToken && !r.url.includes('/api/auth/')
      ? r.clone({ setHeaders: { Authorization: `Bearer ${auth.accessToken}` } })
      : r;

  return next(withToken(req)).pipe(
    catchError((err: HttpErrorResponse) => {
      if (err.status !== 401 || req.url.includes('/api/auth/') || !auth.refreshToken) {
        return throwError(() => err);
      }
      return http.post<AuthResponse>('/api/auth/refresh', { refreshToken: auth.refreshToken }).pipe(
        switchMap((res) => {
          auth.save(res);
          return next(withToken(req));
        }),
        catchError((refreshErr) => {
          auth.clear();
          router.navigateByUrl('/login');
          return throwError(() => refreshErr);
        }),
      );
    }),
  );
};
