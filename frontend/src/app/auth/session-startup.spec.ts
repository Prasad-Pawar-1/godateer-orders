import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { App } from '../app';
import { routes } from '../app.routes';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('Session startup', () => {
  let fixture: ComponentFixture<App>;
  let http: HttpTestingController;
  let router: Router;

  const marker = 'godateer:browser-session-change';
  const tabMarker = 'godateer:tab-session-change';
  const hint = 'godateer:tab-account-hint';
  const profile = { id: 7, name: 'Customer Test', email: 'customer@example.test', role: 'CUSTOMER' };

  beforeEach(() => {
    localStorage.removeItem(marker);
    sessionStorage.removeItem(tabMarker);
    sessionStorage.removeItem(hint);
    TestBed.configureTestingModule({ providers: [
      provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(),
    ] });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    http.verify();
    localStorage.removeItem(marker);
    sessionStorage.removeItem(tabMarker);
    sessionStorage.removeItem(hint);
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  function rememberSession(): void {
    localStorage.setItem(marker, 'prior-session');
    sessionStorage.setItem(tabMarker, 'prior-session');
    sessionStorage.setItem(hint, '7');
  }

  async function openCatalogue(): Promise<void> {
    fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await router.navigateByUrl('/');
    fixture.detectChanges();
    http.expectOne('/api/products').flush([]);
  }

  async function refreshRequest() {
    http.expectOne('/api/auth/csrf').flush(null);
    return vi.waitFor(() => http.expectOne({ method: 'POST', url: '/api/auth/refresh' }));
  }

  it('restores a catalogue reload before loading the cart and keeps the session across navigation', async () => {
    rememberSession();
    await openCatalogue();
    expect(fixture.nativeElement.textContent).toContain('Restoring your session');
    expect(fixture.nativeElement.querySelector('a[href="/login"]')).toBeNull();
    http.expectNone('/api/customer/cart');
    const refresh = await refreshRequest();
    expect(refresh.request.headers.get('X-Expected-Account')).toBe('7');
    refresh.flush({ accessToken: 'restored', accountId: '7' });
    const me = http.expectOne('/api/auth/me');
    http.expectNone('/api/customer/cart');
    me.flush(profile);
    fixture.detectChanges();
    const cart = http.expectOne('/api/customer/cart');
    expect(cart.request.headers.get('Authorization')).toBe('Bearer restored');
    cart.flush({ items: [], count: 0, valid: true, totalPaise: 0 });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('My account');
    await router.navigateByUrl('/account');
    fixture.detectChanges();
    http.expectOne('/api/auth/me').flush(profile);
    await router.navigateByUrl('/');
    fixture.detectChanges();
    http.expectOne('/api/products').flush([]);
    http.expectNone('/api/auth/refresh');
  });

  it('shares one refresh when protected navigation starts during public startup', async () => {
    rememberSession();
    await openCatalogue();
    const refresh = await refreshRequest();
    const navigation = router.navigateByUrl('/account');
    await vi.waitFor(() => expect(router.getCurrentNavigation()?.initialUrl.toString()).toBe('/account'));
    http.expectNone('/api/auth/refresh');
    http.expectNone('/api/auth/me');
    refresh.flush({ accessToken: 'restored', accountId: '7' });
    await navigation;
    fixture.detectChanges();
    http.expectOne('/api/auth/me').flush(profile);
    expect(router.url).toBe('/account');
    http.expectNone('/api/auth/refresh');
  });

  it('offers a retry when startup fails without a session rejection', async () => {
    rememberSession();
    await openCatalogue();
    (await refreshRequest()).flush(null, { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Your session could not be restored');
    const buttons = [...fixture.nativeElement.querySelectorAll('button')] as HTMLButtonElement[];
    buttons.find(button => button.textContent?.trim() === 'Retry session')!.click();
    (await refreshRequest()).flush({ accessToken: 'restored', accountId: '7' });
    http.expectOne('/api/auth/me').flush(profile);
    fixture.detectChanges();
    http.expectOne('/api/customer/cart').flush({ items: [], count: 0, valid: true, totalPaise: 0 });
    expect(TestBed.inject(AuthService).sessionState()).toBe('authenticated');
  });

  it('keeps a fresh anonymous catalogue public without starting auth or cart requests', async () => {
    await openCatalogue();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('a[href="/login"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('a[href="/register"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelectorAll('nav[aria-label="Main navigation"]')).toHaveLength(1);
    http.expectNone('/api/auth/csrf');
    http.expectNone('/api/auth/refresh');
    http.expectNone('/api/auth/me');
    http.expectNone('/api/customer/cart');
  });

  it('settles on the public catalogue when the refresh session is rejected', async () => {
    rememberSession();
    await openCatalogue();
    (await refreshRequest()).flush(null, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();
    expect(router.url).toBe('/');
    expect(TestBed.inject(AuthService).sessionState()).toBe('anonymous');
    expect(fixture.nativeElement.querySelector('a[href="/login"]')).not.toBeNull();
    await router.navigateByUrl('/account');
    expect(router.url).toBe('/login');
    http.expectNone('/api/auth/refresh');
    http.expectNone('/api/customer/cart');
  });

  it('discards a delayed restoration response after a cross-tab identity change', async () => {
    rememberSession();
    await openCatalogue();
    const refresh = await refreshRequest();
    localStorage.setItem(marker, 'different-session');
    window.dispatchEvent(new Event('storage'));
    refresh.flush({ accessToken: 'stale', accountId: '7' });
    expect(TestBed.inject(AuthService).accessToken()).toBeNull();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('The browser session changed');
    http.expectNone('/api/auth/me');
    http.expectNone('/api/customer/cart');
  });
});
