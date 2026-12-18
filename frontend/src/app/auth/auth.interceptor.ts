import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, of, switchMap, throwError } from 'rxjs';
import { AuthService, CUSTOMER_PROFILE_URL } from './auth.service';

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const document = inject(DOCUMENT);
  const url = URL.parse(request.url, document.baseURI);

  if (!url || url.origin !== document.location.origin || url.pathname !== CUSTOMER_PROFILE_URL ||
      url.username || url.password || request.method !== 'GET') {
    return next(request);
  }

  const auth = inject(AuthService);
  const router = inject(Router);
  const token = auth.accessToken();
  const withBearer = (accessToken: string | null) => accessToken
    ? request.clone({ setHeaders: { Authorization: `Bearer ${accessToken}` } })
    : request;

  return next(withBearer(token)).pipe(
    catchError((error: unknown) => {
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
        switchMap((accessToken) => next(withBearer(accessToken)).pipe(
          catchError((failure: unknown) => {
            if (failure instanceof HttpErrorResponse && failure.status === 401 &&
                auth.clearSessionIfCurrent(accessToken)) {
              void router.navigateByUrl('/login', { replaceUrl: true });
            }
            return throwError(() => failure);
          }),
        )),
      );
    }),
  );
};
