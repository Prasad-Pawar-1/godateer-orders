import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse, HttpXsrfTokenExtractor } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { catchError, defer, finalize, firstValueFrom, from, map, Observable, of, shareReplay, switchMap, tap, throwError } from 'rxjs';

const LOGIN_URL = '/api/auth/login';
const CSRF_URL = '/api/auth/csrf';
const REFRESH_URL = '/api/auth/refresh';
const SESSION_COOKIE_LOCK = 'godateer-orders:session-cookie';
const LOGOUT_URL = '/api/auth/logout';
export const CUSTOMER_PROFILE_URL = '/api/auth/me';

export interface LoginCredentials {
  email: string;
  password: string;
}

interface AccessTokenResponse {
  accessToken: string;
}

export type AccountRole = 'CUSTOMER' | 'ADMIN' | 'SUPER_ADMIN';

export interface AccountProfile {
  id: number;
  name: string;
  email: string;
  role: AccountRole;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);
  private readonly xsrf = inject(HttpXsrfTokenExtractor);
  private readonly token = signal<string | null>(null);
  private csrfReady = false;
  private csrfRequest?: Observable<void>;
  private refreshRequest?: Observable<string>;
  private logoutRequest?: Observable<void>;
  readonly accessToken = this.token.asReadonly();

  login(credentials: LoginCredentials): Observable<void> {
    return defer(() => this.logoutRequest
      ? throwError(() => new Error('Sign-out is in progress'))
      : this.afterRefresh().pipe(
        switchMap(() => this.withSessionCookieLock(
          () => this.authPost<AccessTokenResponse>(LOGIN_URL, credentials),
        )),
        map(({ accessToken }) => this.token.set(accessToken)),
      ));
  }

  refresh(): Observable<string> {
    return defer(() => {
      if (this.logoutRequest) {
        return throwError(() => new Error('Sign-out is in progress'));
      }
      if (!this.refreshRequest) {
        const previousToken = this.token();
        this.refreshRequest = this.withSessionCookieLock(
          () => this.authPost<AccessTokenResponse>(REFRESH_URL, null),
        ).pipe(
          map(({ accessToken }) => accessToken),
          tap({
            next: (token) => this.token.set(token),
            error: (error: unknown) => {
              if (error instanceof HttpErrorResponse && error.status === 401) {
                this.clearSessionIfCurrent(previousToken);
              }
            },
          }),
          finalize(() => { this.refreshRequest = undefined; }),
          shareReplay({ bufferSize: 1, refCount: false }),
        );
      }
      return this.refreshRequest;
    });
  }

  logout(): Observable<void> {
    return defer(() => {
      // Keep logout running if its initiating view is destroyed during navigation.
      this.logoutRequest ??= this.afterRefresh().pipe(
        switchMap(() => this.withSessionCookieLock(() => this.authPost<void>(LOGOUT_URL, null))),
        tap(() => this.token.set(null)),
        finalize(() => { this.logoutRequest = undefined; }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
      return this.logoutRequest;
    });
  }

  private withSessionCookieLock<T>(operation: () => Observable<T>): Observable<T> {
    return defer(() => {
      const locks = this.document.defaultView?.navigator.locks;
      if (!locks || typeof locks.request !== 'function') {
        return operation();
      }
      // Start the request only after the previous tab's response has updated the cookie.
      // Let a failed acquisition surface as retryable instead of sending an unlocked request.
      return from(Promise.resolve(locks.request(SESSION_COOKIE_LOCK, () => firstValueFrom(operation()))));
    });
  }

  private afterRefresh(): Observable<void> {
    return this.refreshRequest?.pipe(map(() => undefined), catchError(() => of(undefined)))
      ?? of(undefined);
  }

  private authPost<T>(url: string, body: LoginCredentials | null): Observable<T> {
    return this.ensureCsrf().pipe(
      switchMap(() => this.http.post<T>(url, body)),
      tap({
        error: (error: unknown) => {
          if (error instanceof HttpErrorResponse && error.status === 403) {
            this.csrfReady = false;
          }
        },
      }),
    );
  }

  private ensureCsrf(): Observable<void> {
    if (this.csrfReady && this.xsrf.getToken()) {
      return of(undefined);
    }
    this.csrfRequest ??= this.http.get<void>(CSRF_URL).pipe(
      tap(() => { this.csrfReady = true; }),
      finalize(() => { this.csrfRequest = undefined; }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.csrfRequest;
  }

  getProfile(): Observable<AccountProfile> {
    return this.http.get<AccountProfile>(CUSTOMER_PROFILE_URL);
  }

  clearSessionIfCurrent(token: string | null): boolean {
    if (this.token() !== token) {
      return false;
    }
    this.token.set(null);
    return true;
  }
}
