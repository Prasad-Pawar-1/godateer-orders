import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { firstValueFrom } from 'rxjs';
import { routes } from '../app.routes';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { SiteNavigation } from '../ui/site-navigation';

describe('Customer sign-in', () => {
  const credentials = { email: 'customer@example.test', password: ' exact password with spaces ' };
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  let router: Router;
  let auth: AuthService;

  beforeEach(async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    auth = TestBed.inject(AuthService);
    harness = await RouterTestingHarness.create('/login');
  });

  afterEach(() => {
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  function finishCsrf(value = 'csrf-proof') {
    const request = http.expectOne({ method: 'GET', url: '/api/auth/csrf' });
    document.cookie = `XSRF-TOKEN=${value}; Path=/`;
    request.flush(null, { status: 204, statusText: 'No Content' });
  }

  function fillAndSubmit(): void {
    const page = harness.routeNativeElement!;
    for (const [id, value] of Object.entries(credentials)) {
      const input = page.querySelector<HTMLInputElement>('#' + id)!;
      input.value = value;
      input.dispatchEvent(new Event('input', { bubbles: true }));
    }
    submit();
  }

  function submit(): void {
    harness.routeNativeElement!.querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    harness.detectChanges();
  }

  function loginRequest() {
    return http.expectOne({ method: 'POST', url: '/api/auth/login' });
  }

  function tokenWithSubject(id: string): string {
    return `e30.${btoa(JSON.stringify({ sub: id })).replace(/=+$/, '')}.signature`;
  }

  it.each(['CUSTOMER', 'ADMIN', 'SUPER_ADMIN'] as const)(
    'signs in a %s in a fresh tab when the backend returns only an access token', async (role) => {
      fillAndSubmit();
      finishCsrf();
      const token = tokenWithSubject('42');
      loginRequest().flush({ accessToken: token });
      await harness.fixture.whenStable();
      expect(router.url).toBe('/account');
      const profile = http.expectOne('/api/auth/me');
      expect(profile.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
      profile.flush({ id: 42, name: 'Signed-in account', email: credentials.email, role });
      expect(sessionStorage.getItem('godateer:tab-account-hint')).toBe('42');
    },
  );

  async function signIn(): Promise<void> {
    fillAndSubmit();
    finishCsrf();
    loginRequest().flush({ accessToken: 'test-token', accountId: '1' });
    await harness.fixture.whenStable();
    harness.detectChanges();
  }

  it('toggles password visibility without submitting or changing its value', () => {
    const page = harness.routeNativeElement!;
    expect(page.querySelector('app-brand-lockup img')?.getAttribute('src')).toBe('brand/godateer-lockup.webp');
    const input = page.querySelector<HTMLInputElement>('#password')!;
    const toggle = page.querySelector<HTMLButtonElement>('[aria-controls="password"]')!;
    input.value = credentials.password;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    toggle.click();
    harness.detectChanges();
    expect(input.type).toBe('text');
    expect(input.value).toBe(credentials.password);
    toggle.click();
    harness.detectChanges();
    expect(input.type).toBe('password');
    expect(input.value).toBe(credentials.password);
    http.expectNone('/api/auth/login');
  });

  it('guards account navigation when the in-memory session is empty', async () => {
    const navigation = harness.navigateByUrl('/account');
    await vi.waitFor(() => finishCsrf());
    http.expectOne('/api/auth/refresh').flush(null, { status: 401, statusText: 'Unauthorized' });
    await navigation;
    expect(router.url).toBe('/login');
    http.expectNone('/api/auth/me');
  });

  it('waits for refresh during account navigation after reload', async () => {
    const navigation = harness.navigateByUrl('/account');
    await vi.waitFor(() => finishCsrf());
    const refresh = http.expectOne({ method: 'POST', url: '/api/auth/refresh' });
    expect(refresh.request.headers.get('X-XSRF-TOKEN')).toBe('csrf-proof');
    expect(router.url).toBe('/login');
    http.expectNone('/api/auth/me');
    const restoredToken = tokenWithSubject('1');
    refresh.flush({ accessToken: restoredToken });
    await navigation;

    expect(router.url).toBe('/account');
    const profile = http.expectOne('/api/auth/me');
    expect(profile.request.headers.get('Authorization')).toBe(`Bearer ${restoredToken}`);
    profile.flush({ id: 42, name: 'Restored Customer', email: credentials.email });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Restored Customer');
  });

  it('binds reload restoration to the previous tab identity even if the change marker was missed', async () => {
    sessionStorage.setItem('godateer:tab-account-hint', '7');
    const navigation = harness.navigateByUrl('/account');
    await vi.waitFor(() => finishCsrf());
    const refresh = http.expectOne('/api/auth/refresh');
    expect(refresh.request.headers.get('X-Expected-Account')).toBe('7');
    refresh.flush(null, { status: 409, statusText: 'Conflict' });
    await navigation;
    expect(router.url).toBe('/login');
    http.expectNone('/api/auth/me');
  });

  it('submits once, preserves the password, and fetches the signed-in profile', async () => {
    fillAndSubmit();
    submit();
    http.expectNone('/api/auth/login');
    finishCsrf();
    const login = loginRequest();
    expect(login.request.body).toEqual(credentials);
    expect(login.request.headers.has('Authorization')).toBe(false);
    expect(login.request.headers.get('X-XSRF-TOKEN')).toBe('csrf-proof');
    expect(harness.routeNativeElement!.querySelector('fieldset')?.disabled).toBe(true);
    login.flush({ accessToken: 'test-token', accountId: '1' });
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(router.url).toBe('/account');
    const profile = http.expectOne({ method: 'GET', url: '/api/auth/me' });
    expect(profile.request.headers.get('Authorization')).toBe('Bearer test-token');
    profile.flush({ id: 42, name: 'Customer Name', email: credentials.email });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Customer Name');
    expect(harness.routeNativeElement!.textContent).toContain(credentials.email);
  });

  it('shows the server-authoritative staff role on the account page', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({
      id: 1, name: 'Staff account', email: credentials.email, role: 'SUPER_ADMIN',
    });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Staff role');
    expect(harness.routeNativeElement!.textContent).toContain('Super admin');
  });

  it('shows a generic error on a login 401 and permits a retry', () => {
    fillAndSubmit();
    finishCsrf();
    loginRequest().flush({ detail: 'Private backend detail' }, { status: 401, statusText: 'Unauthorized' });
    harness.detectChanges();

    expect(harness.routeNativeElement!.querySelector('[role="alert"]')?.textContent)
      .toContain('Sign-in failed. Check your email and password.');
    expect(harness.routeNativeElement!.textContent).not.toContain('Private backend detail');
    expect(router.url).toBe('/login');
    submit();
    loginRequest().error(new ProgressEvent('error'));
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('[role="alert"]')?.textContent)
      .toContain('Try again.');
    expect(harness.routeNativeElement!.querySelector('fieldset')?.disabled).toBe(false);
  });

  it('shows a separate CSRF error and renews proof before the next login attempt', () => {
    fillAndSubmit();
    finishCsrf();
    loginRequest().flush(null, { status: 403, statusText: 'Forbidden' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('[role="alert"]')?.textContent)
      .toContain('security check for sign-in failed');
    http.expectNone('/api/auth/refresh');

    submit();
    finishCsrf('renewed-proof');
    const retry = loginRequest();
    expect(retry.request.headers.get('X-XSRF-TOKEN')).toBe('renewed-proof');
    retry.flush(null, { status: 401, statusText: 'Unauthorized' });
  });

  it('attaches the token only to the explicitly protected same-origin endpoint', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email });
    const client = TestBed.inject(HttpClient);

    const sameOriginProfile = new URL('/api/auth/me', document.location.href).href;
    client.get(sameOriginProfile).subscribe();
    const protectedRequest = http.expectOne(sameOriginProfile);
    expect(protectedRequest.request.headers.get('Authorization')).toBe('Bearer test-token');
    protectedRequest.flush({});

    const publicUrls = ['/api/auth/login', '/api/auth/register', '/api/auth/verify-email', '/actuator/health',
      '/api/auth/me/other', 'https://external.example/api/auth/me', '//external.example/api/auth/me'];
    for (const url of publicUrls) {
      client.get(url).subscribe();
      const request = http.expectOne(url);
      expect(request.request.headers.has('Authorization')).toBe(false);
      request.flush({});
    }
    client.post('/api/auth/register', {}).subscribe({ error: () => {} });
    const register = http.expectOne({ method: 'POST', url: '/api/auth/register' });
    expect(register.request.headers.has('Authorization')).toBe(false);
    register.flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(auth.accessToken()).toBe('test-token');
  });

  it('refreshes on a protected 401 and retries the original request with the replacement token', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    const refresh = http.expectOne('/api/auth/refresh');
    expect(refresh.request.headers.has('Authorization')).toBe(false);
    expect(refresh.request.headers.get('X-XSRF-TOKEN')).toBe('csrf-proof');
    refresh.flush({ accessToken: 'replacement-token', accountId: '1' });
    const retry = http.expectOne('/api/auth/me');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer replacement-token');
    retry.flush({ id: 42, name: 'Recovered Customer', email: credentials.email });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Recovered Customer');
  });

  it.each([{ accessToken: 'other-account-token', accountId: '2' }, { accessToken: tokenWithSubject('2') }])(
    'never replays a protected request under another account after a missed tab event (%#)', async (response) => {
      await signIn();
      http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email, role: 'CUSTOMER' });
      const result = firstValueFrom(auth.getProfile());
      const rejected = expect(result).rejects.toMatchObject({ status: 409 });
      http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
      const refresh = http.expectOne('/api/auth/refresh');
      expect(refresh.request.headers.get('X-Expected-Account')).toBe('1');
      refresh.flush(response);
      http.expectNone('/api/auth/me');
      await rejected;
      expect(auth.accessToken()).toBeNull();
    },
  );

  it.each([200, 401])('discards a delayed protected %s after a new login in the same tab', async (status) => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email, role: 'CUSTOMER' });
    const rejected = expect(firstValueFrom(auth.getProfile())).rejects.toMatchObject({ status: 409 });
    const original = http.expectOne('/api/auth/me');
    const nextLogin = firstValueFrom(auth.login({ ...credentials, email: 'another@example.test' }));
    loginRequest().flush({ accessToken: 'new-token', accountId: '2' });
    await nextLogin;
    original.flush({}, { status, statusText: status === 200 ? 'OK' : 'Unauthorized' });
    await rejected;
    http.expectNone('/api/auth/refresh');
    http.expectNone('/api/auth/me');
    expect(auth.accessToken()).toBe('new-token');
  });

  it('clears state on a missed tab event and refuses to restore the changed cookie', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email, role: 'CUSTOMER' });
    localStorage.setItem('godateer:browser-session-change', 'new-browser-marker');
    expect(auth.accessToken()).toBeNull();
    await expect(firstValueFrom(auth.refresh())).rejects.toMatchObject({ status: 409 });
    await harness.fixture.whenStable();
    harness.detectChanges();
    http.expectNone('/api/auth/refresh');
    expect(router.url).toBe('/login');
    expect(harness.routeNativeElement!.textContent).toContain('browser session changed');
  });

  it('shares one refresh for concurrent and late protected 401 responses', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email });
    for (let request = 0; request < 3; request++) {
      auth.getProfile().subscribe();
    }
    const [first, second, late] = http.match('/api/auth/me');
    first.flush(null, { status: 401, statusText: 'Unauthorized' });
    second.flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush({ accessToken: 'replacement-token', accountId: '1' });
    late.flush(null, { status: 401, statusText: 'Unauthorized' });

    const retries = http.match('/api/auth/me');
    expect(retries).toHaveLength(3);
    for (const retry of retries) {
      expect(retry.request.headers.get('Authorization')).toBe('Bearer replacement-token');
      retry.flush({ id: 1, name: 'Customer', email: credentials.email });
    }
    http.expectNone('/api/auth/refresh');
  });

  it('clears a rejected session and redirects when refresh itself returns 401', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.expectOne('/api/auth/refresh').flush(null, { status: 401, statusText: 'Unauthorized' });
    await harness.fixture.whenStable();

    expect(auth.accessToken()).toBeNull();
    expect(router.url).toBe('/login');
  });

  it('waits for the origin lock before refreshing and retains single-tab sharing', async () => {
    let releaseOtherTab!: () => void;
    const otherTab = new Promise<void>((resolve) => { releaseOtherTab = resolve; });
    const request = vi.fn((_name: string, callback: () => Promise<string>) => otherTab.then(callback));
    await withLocks(request, async () => {
      const first = firstValueFrom(auth.refresh());
      const second = firstValueFrom(auth.refresh());
      expect(request).toHaveBeenCalledExactlyOnceWith('godateer-orders:session-cookie', expect.any(Function));
      http.expectNone('/api/auth/csrf');
      http.expectNone('/api/auth/refresh');

      releaseOtherTab();
      await vi.waitFor(() => finishCsrf());
      const refresh = http.expectOne('/api/auth/refresh');
      expect(refresh.request.headers.get('X-XSRF-TOKEN')).toBe('csrf-proof');
      refresh.flush({ accessToken: 'replacement', accountId: '1' });
      await expect(Promise.all([first, second])).resolves.toEqual(['replacement', 'replacement']);
      expect(auth.accessToken()).toBe('replacement');
    });
  });

  it('does not send an unlocked refresh if the browser rejects lock acquisition', async () => {
    const failure = new DOMException('Lock unavailable', 'SecurityError');
    await withLocks(vi.fn().mockRejectedValueOnce(failure), async () => {
      await expect(firstValueFrom(auth.refresh())).rejects.toBe(failure);
      http.expectNone('/api/auth/refresh');
      expect(auth.accessToken()).toBeNull();
    });
  });

  async function withLocks(request: unknown, test: () => Promise<void>): Promise<void> {
    const previous = Object.getOwnPropertyDescriptor(navigator, 'locks');
    Object.defineProperty(navigator, 'locks', { configurable: true, value: { request } });
    try {
      await test();
    } finally {
      if (previous) {
        Object.defineProperty(navigator, 'locks', previous);
      } else {
        Reflect.deleteProperty(navigator, 'locks');
      }
    }
  }

  it('finishes delayed logout after navigation is destroyed and shares duplicate calls', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email });
    harness.detectChanges();
    const header = TestBed.createComponent(SiteNavigation);
    header.detectChanges();
    header.nativeElement.querySelector('nav button').click();
    const request = http.expectOne('/api/auth/logout');
    const duplicate = firstValueFrom(auth.logout());
    http.expectNone('/api/auth/logout');

    header.destroy();
    await harness.navigateByUrl('/');
    http.expectOne('/api/products').flush([]);
    expect(request.cancelled).toBe(false);
    expect(auth.accessToken()).toBe('test-token');
    request.flush(null, { status: 204, statusText: 'No Content' });

    await duplicate;
    expect(auth.accessToken()).toBeNull();
    expect(router.url).toBe('/');
  });

  it('keeps the session on logout failure and clears it only on success', async () => {
    await signIn();
    http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', email: credentials.email });
    harness.detectChanges();
    const header = TestBed.createComponent(SiteNavigation);
    header.detectChanges();
    const signOut: HTMLButtonElement = header.nativeElement.querySelector('nav button');
    signOut.click();
    const failed = http.expectOne({ method: 'POST', url: '/api/auth/logout' });
    expect(failed.request.headers.get('X-XSRF-TOKEN')).toBe('csrf-proof');
    expect(failed.request.headers.has('Authorization')).toBe(false);
    failed.error(new ProgressEvent('error'));
    header.detectChanges();
    expect(auth.accessToken()).toBe('test-token');
    expect(router.url).toBe('/account');
    expect(header.nativeElement.textContent).toContain('Sign-out could not be confirmed.');

    signOut.click();
    http.expectOne('/api/auth/logout').flush(null, { status: 204, statusText: 'No Content' });
    await harness.fixture.whenStable();
    expect(auth.accessToken()).toBeNull();
    expect(router.url).toBe('/login');
  });
});
