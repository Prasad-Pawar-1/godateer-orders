import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse, HttpXsrfTokenExtractor } from '@angular/common/http';
import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, defer, finalize, firstValueFrom, from, map, Observable, of, shareReplay, switchMap, tap, throwError } from 'rxjs';
import { BrowserSession } from './browser-session';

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
  accountId?: string;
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
  private readonly browser = inject(BrowserSession);
  private readonly router = inject(Router);
  private readonly destroy = inject(DestroyRef);
  private readonly token = signal<string | null>(null);
  private readonly initializing = signal(false);
  private readonly restoreError = signal<'changed' | 'unavailable' | null>(null);
  readonly sessionState = computed(() => this.initializing() ? 'initializing'
    : this.token() !== null ? 'authenticated' : 'anonymous');
  readonly sessionRestoreError = this.restoreError.asReadonly();
  readonly signedIn = computed(() => this.token() !== null);
  private readonly role = signal<AccountRole | null>(null);
  readonly accountRole = computed(() => this.signedIn() ? this.role() : null);
  readonly customerSignedIn = computed(() => this.signedIn() && this.role() === 'CUSTOMER');
  private accountId: string | null = null;
  private csrfReady = false;
  private csrfRequest?: Observable<void>;
  private refreshRequest?: Observable<string>;
  private profileRequest?: Observable<AccountProfile>;
  private profileRevision?: number;
  private restoreRejected = false;
  private logoutRequest?: Observable<void>;
  constructor() {
    this.browser.changes.pipe(takeUntilDestroyed()).subscribe(() => {
      const hadSession = this.token() !== null;
      this.token.set(null);
      this.accountId = null;
      if (hadSession || /^\/(account|admin)(?:[/?#]|$)/.test(this.router.url)) {
        void this.router.navigateByUrl('/login', {
          replaceUrl: true, state: { sessionRestoreFailure: 'changed' },
        });
      }
    });
  }

  accessToken(): string | null {
    this.browser.revision();
    return this.token();
  }

  sessionRevision(): number {
    return this.browser.revision();
  }

  assertCurrent(revision: number): void {
    if (this.sessionRevision() !== revision) throw this.changedSession();
  }

  initializeSession(): void {
    if (this.initializing() || (this.accessToken() && !this.restoreError()) ||
        !this.browser.hasSessionHistory()) return;
    const revision = this.sessionRevision();
    this.initializing.set(true);
    this.restoreError.set(null);
    this.restoreAccess().pipe(
      switchMap(() => this.getProfile()),
      takeUntilDestroyed(this.destroy),
      finalize(() => this.initializing.set(false)),
    ).subscribe({
      error: (error: unknown) => {
        // An explicit login can replace the session while the startup profile is in flight.
        if (this.sessionRevision() !== revision && this.token()) return;
        const status = error instanceof HttpErrorResponse ? error.status : 0;
        if (status !== 401) this.restoreError.set(status === 409 ? 'changed' : 'unavailable');
      },
    });
  }

  restoreAccess(): Observable<string> {
    return defer(() => {
      const token = this.accessToken();
      if (token) return of(token);
      if (this.restoreRejected && !this.browser.isStale()) {
        return throwError(() => new HttpErrorResponse({ status: 401 }));
      }
      return this.refresh();
    });
  }

  login(credentials: LoginCredentials): Observable<void> {
    return defer(() => this.logoutRequest
      ? throwError(() => new Error('Sign-out is in progress'))
      : this.afterRefresh().pipe(
        switchMap(() => this.withSessionCookieLock(() => {
          const revision = this.sessionRevision();
          return this.authPost<AccessTokenResponse>(LOGIN_URL, credentials, revision).pipe(
            map(response => {
              this.assertCurrent(revision);
              this.storeAccess(response);
              this.browser.publishChange();
            }),
          );
        })),
      ));
  }

  refresh(): Observable<string> {
    return defer(() => {
      if (this.logoutRequest) {
        return throwError(() => new Error('Sign-out is in progress'));
      }
      if (!this.refreshRequest) {
        const revision = this.sessionRevision();
        const previousToken = this.token();
        const expected = this.accountId ?? this.browser.accountHint();
        if (this.accountId === null && !this.browser.canRestore()) {
          return throwError(() => this.browser.isStale() ? this.changedSession() : new HttpErrorResponse({ status: 401 }));
        }
        this.refreshRequest = this.withSessionCookieLock(
          () => {
            this.assertCurrent(revision);
            return this.authPost<AccessTokenResponse>(REFRESH_URL, null, revision, expected).pipe(
              map(response => {
                this.assertCurrent(revision);
                this.storeAccess(response, expected);
                return response.accessToken;
              }),
            );
          },
        ).pipe(
          tap({
            error: (error: unknown) => {
              if (this.sessionRevision() !== revision) return;
              if (error instanceof HttpErrorResponse && error.status === 409) {
                this.browser.invalidate();
              } else if (error instanceof HttpErrorResponse && error.status === 401) {
                this.clearSessionIfCurrent(previousToken);
                this.restoreRejected = true;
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
      const revision = this.sessionRevision();
      const expected = this.accountId ?? this.browser.accountHint();
      if (this.browser.isStale()) return throwError(() => this.changedSession());
      // Keep logout running if its initiating view is destroyed during navigation.
      this.logoutRequest ??= this.afterRefresh().pipe(
        switchMap(() => this.withSessionCookieLock(() => {
          this.assertCurrent(revision);
          return this.authPost<void>(LOGOUT_URL, null, revision, expected).pipe(tap(() => {
            this.assertCurrent(revision);
            this.token.set(null);
            this.accountId = null;
            this.browser.rememberAccount(null);
            this.restoreRejected = true;
            this.browser.publishChange();
          }));
        })),
        tap({ error: (error: unknown) => {
          if (this.sessionRevision() === revision && error instanceof HttpErrorResponse && error.status === 409) {
            this.browser.invalidate();
          }
        } }),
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

  private authPost<T>(url: string, body: LoginCredentials | null, revision: number,
      expected: string | null = null): Observable<T> {
    return this.ensureCsrf().pipe(
      switchMap(() => {
        this.assertCurrent(revision);
        return this.http.post<T>(url, body, expected ? { headers: { 'X-Expected-Account': expected } } : {});
      }),
      tap({
        error: (error: unknown) => {
          if (error instanceof HttpErrorResponse && error.status === 403) {
            this.csrfReady = false;
          }
        },
      }),
    );
  }

  ensureCsrf(): Observable<void> {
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
    const load = () => this.http.get<AccountProfile>(CUSTOMER_PROFILE_URL)
      .pipe(tap(profile => this.role.set(profile.role)));
    return defer(() => {
      if (!this.initializing()) return load();
      const revision = this.sessionRevision();
      if (!this.profileRequest || this.profileRevision !== revision) {
        this.profileRevision = revision;
        const request = load().pipe(
          finalize(() => { if (this.profileRequest === request) this.profileRequest = undefined; }),
          shareReplay({ bufferSize: 1, refCount: false }),
        );
        this.profileRequest = request;
      }
      return this.profileRequest;
    });
  }

  activeAccountId(): string | null {
    return this.accessToken() ? this.accountId : null;
  }

  clearSessionIfCurrent(token: string | null): boolean {
    if (this.accessToken() !== token) {
      return false;
    }
    this.token.set(null);
    this.accountId = null;
    return true;
  }

  endChangedCredentials(revision: number): void {
    this.assertCurrent(revision);
    this.token.set(null);
    this.accountId = null;
    this.browser.rememberAccount(null);
    this.restoreRejected = true;
    this.browser.publishChange();
  }

  private storeAccess(response: AccessTokenResponse, expected: string | null = null): void {
    const id = response.accountId === undefined ? this.tokenSubject(response.accessToken) : response.accountId;
    if (typeof id !== 'string' || !/^\d+$/.test(id) || (expected !== null && id !== expected)) {
      throw this.changedSession();
    }
    if (this.accountId !== id) this.role.set(null);
    this.accountId = id;
    this.browser.rememberAccount(id);
    this.restoreRejected = false;
    this.restoreError.set(null);
    this.token.set(response.accessToken);
  }

  private tokenSubject(token: string): unknown {
    // Older auth responses expose the account ID only as the JWT subject.
    // Use it as an identity hint. The API still validates the JWT and authorizes requests.
    try {
      const segments = token.split('.');
      if (segments.length !== 3 || !segments.every(segment => /^[\w-]+$/.test(segment))) return null;
      const claims: { sub?: unknown } | null = JSON.parse(atob(segments[1].replace(/-/g, '+').replace(/_/g, '/')));
      return claims?.sub;
    } catch {
      return null;
    }
  }

  private changedSession(): HttpErrorResponse {
    return new HttpErrorResponse({ status: 409, statusText: 'Browser session changed' });
  }
}
