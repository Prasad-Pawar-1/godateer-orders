import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, of, switchMap, tap, throwError } from 'rxjs';
import { AuthService, CUSTOMER_PROFILE_URL } from './auth.service';

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const document = inject(DOCUMENT);
  const url = URL.parse(request.url, document.baseURI);

  if (!url || url.origin !== document.location.origin || url.username || url.password) {
    return next(request);
  }
  const protectedRead = request.method === 'GET' &&
    ([CUSTOMER_PROFILE_URL, '/api/admin/dashboard', '/api/admin/accounts', '/api/admin/products', '/api/admin/customers',
      '/api/customer/cart', '/api/customer/checkout', '/api/admin/serviceable-pins',
      '/api/customer/profile', '/api/customer/addresses'].includes(url.pathname) ||
      /^\/api\/admin\/customers\/\d+$/.test(url.pathname) ||
      /^\/api\/admin\/products\/\d+\/movements$/.test(url.pathname));
  const protectedWrite = (request.method === 'POST' &&
    (['/api/admin/accounts', '/api/admin/products', '/api/customer/password', '/api/customer/addresses'].includes(url.pathname) ||
      /^\/api\/admin\/accounts\/\d+\/resend$/.test(url.pathname) ||
      /^\/api\/admin\/products\/\d+\/adjustments$/.test(url.pathname))) ||
    (request.method === 'PUT' && /^\/api\/admin\/products\/\d+$/.test(url.pathname)) ||
    (request.method === 'PUT' && (url.pathname === '/api/customer/profile' ||
      /^\/api\/customer\/addresses\/\d+(?:\/default)?$/.test(url.pathname))) ||
    (request.method === 'DELETE' && /^\/api\/customer\/addresses\/\d+$/.test(url.pathname)) ||
    (request.method === 'PATCH' && /^\/api\/admin\/customers\/\d+\/status$/.test(url.pathname)) ||
    (request.method === 'PATCH' && /^\/api\/admin\/accounts\/\d+\/status$/.test(url.pathname));
  const cartWrite = (['POST', 'PUT', 'DELETE'].includes(request.method) &&
    /^\/api\/customer\/cart\/items\/\d+$/.test(url.pathname)) ||
    (request.method === 'DELETE' && url.pathname === '/api/customer/cart') ||
    (request.method === 'POST' && url.pathname === '/api/admin/serviceable-pins') ||
    (request.method === 'PATCH' && /^\/api\/admin\/serviceable-pins\/\d+$/.test(url.pathname));
  const orderRead = request.method === 'GET' && /^\/api\/(customer|admin)\/orders(?:\/\d+)?$/.test(url.pathname);
  const orderWrite = (request.method === 'POST' && url.pathname === '/api/customer/orders') ||
    (request.method === 'PATCH' && /^\/api\/(customer\/orders\/\d+\/cancel|admin\/orders\/\d+\/status)$/.test(url.pathname));
  if (!protectedRead && !protectedWrite && !cartWrite && !orderRead && !orderWrite) {
    return next(request);
  }

  const auth = inject(AuthService);
  const router = inject(Router);
  const token = auth.accessToken();
  const revision = auth.sessionRevision();
  const withBearer = (accessToken: string | null) => accessToken
    ? request.clone({ setHeaders: { Authorization: `Bearer ${accessToken}` } })
    : request;

  if (protectedWrite || cartWrite || orderWrite) {
    return next(withBearer(token)).pipe(tap(() => auth.assertCurrent(revision)));
  }

  return next(withBearer(token)).pipe(
    catchError((error: unknown) => {
      auth.assertCurrent(revision);
      if (!(error instanceof HttpErrorResponse) || error.status !== 401 || !token) {
        return throwError(() => error);
      }
      const current = auth.accessToken();
      if (!current) {
        return throwError(() => error);
      }

      // A late 401 can arrive after a different request already refreshed the token.
      const replacement = current !== token ? of(current) : auth.refresh();
      return replacement.pipe(
        catchError((failure: unknown) => {
          if (failure instanceof HttpErrorResponse && failure.status === 401 && !auth.accessToken()) {
            void router.navigateByUrl('/login', { replaceUrl: true });
          }
          return throwError(() => failure);
        }),
        switchMap((accessToken) => {
          auth.assertCurrent(revision);
          return next(withBearer(accessToken)).pipe(
            catchError((failure: unknown) => {
              if (failure instanceof HttpErrorResponse && failure.status === 401 &&
                  auth.clearSessionIfCurrent(accessToken)) {
                void router.navigateByUrl('/login', { replaceUrl: true });
              }
              return throwError(() => failure);
            }),
          );
        }),
      );
    }),
    tap(() => auth.assertCurrent(revision)),
  );
};
