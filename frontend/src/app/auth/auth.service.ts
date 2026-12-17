import { HttpClient, HttpErrorResponse, HttpXsrfTokenExtractor } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { catchError, defer, finalize, map, Observable, of, shareReplay, switchMap, tap, throwError } from 'rxjs';

const LOGIN_URL = '/api/auth/login';
const CSRF_URL = '/api/auth/csrf';
const REFRESH_URL = '/api/auth/refresh';
const LOGOUT_URL = '/api/auth/logout';
export const CUSTOMER_PROFILE_URL = '/api/auth/me';

export interface LoginCredentials {
  email: string;
  password: string;
}

interface AccessTokenResponse {
  accessToken: string;
}

export interface CustomerProfile {
  id: number;
  name: string;
  email: string;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly xsrf = inject(HttpXsrfTokenExtractor);
  private readonly token = signal<string | null>(null);
  private csrfReady = false;
  private csrfRequest?: Observable<void>;
  private refreshRequest?: Observable<string>;
  private logoutPending = false;
  readonly accessToken = this.token.asReadonly();

  login(credentials: LoginCredentials): Observable<void> {
    return defer(() => this.logoutPending
      ? throwError(() => new Error('Sign-out is in progress'))
      : this.afterRefresh().pipe(
        switchMap(() => this.authPost<AccessTokenResponse>(LOGIN_URL, credentials)),
        map(({ accessToken }) => this.token.set(accessToken)),
      ));
  }

  refresh(): Observable<string> {
    return defer(() => {
      if (this.logoutPending) {
        return throwError(() => new Error('Sign-out is in progress'));
      }
      if (!this.refreshRequest) {
        const previousToken = this.token();
        this.refreshRequest = this.authPost<AccessTokenResponse>(REFRESH_URL, null).pipe(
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
      this.logoutPending = true;
      // Send logout after the browser has received any pending replacement cookie.
      return this.afterRefresh().pipe(
        switchMap(() => this.authPost<void>(LOGOUT_URL, null)),
        tap(() => this.token.set(null)),
        finalize(() => { this.logoutPending = false; }),
      );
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

  getProfile(): Observable<CustomerProfile> {
    return this.http.get<CustomerProfile>(CUSTOMER_PROFILE_URL);
  }

  clearSessionIfCurrent(token: string | null): boolean {
    if (this.token() !== token) {
      return false;
    }
    this.token.set(null);
    return true;
  }
}
