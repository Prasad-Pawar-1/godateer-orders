import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { authInterceptor } from '../auth/auth.interceptor';
import { AuthService } from '../auth/auth.service';

describe('Customer account management', () => {
  let harness: RouterTestingHarness;
  let http: HttpTestingController;

  beforeAll(() => {
    Object.defineProperties(HTMLDialogElement.prototype, {
      showModal: { configurable: true, value(this: HTMLDialogElement) { this.open = true; } },
      close: { configurable: true, value(this: HTMLDialogElement) { this.open = false; } },
    });
  });

  afterAll(() => {
    Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal');
    Reflect.deleteProperty(HTMLDialogElement.prototype, 'close');
  });

  beforeEach(async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create('/login');
  });

  afterEach(() => {
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  function csrf(): void {
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null, { status: 204, statusText: 'No Content' });
  }

  function signIn(): void {
    TestBed.inject(AuthService).login({ email: 'customer@example.test', password: 'sample' }).subscribe();
    csrf();
    http.expectOne('/api/auth/login').flush({ accessToken: 'access-token', accountId: '7' });
  }

  function click(text: string): void {
    harness.detectChanges();
    const buttons = [...harness.routeNativeElement!.querySelectorAll('button')];
    const button = buttons.find(item => item.textContent?.trim().replace(/\s+/g, ' ') === text);
    expect(button, text).toBeDefined();
    button!.click();
    harness.detectChanges();
  }

  function set(id: string, value: string): void {
    const input = harness.routeNativeElement!.querySelector<HTMLInputElement>('#' + id)!;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
  }

  function submit(selector: string): void {
    harness.routeNativeElement!.querySelector(selector)!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    harness.detectChanges();
  }

  it('validates a delivery address, focuses the first field and sends one authorized save', async () => {
    signIn();
    const navigation = harness.navigateByUrl('/account');
    const customer = { id: 7, name: 'Test customer', email: 'customer@example.test', role: 'CUSTOMER' };
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush(customer));
    await navigation;
    harness.detectChanges();
    const page = harness.routeNativeElement!;
    for (const section of ['Personal information', 'Delivery addresses', 'Password and security', 'Order history']) {
      expect(page.textContent).toContain(section);
    }
    expect(page.querySelector('a[href="/cart"]')).toBeNull();
    http.expectNone('/api/customer/profile');
    http.expectNone('/api/customer/addresses');
    click('Edit profile');
    http.expectOne('/api/customer/profile').flush({ ...customer, contactNumber: '9876543210' });
    harness.detectChanges();
    expect(page.querySelector<HTMLInputElement>('#profile-phone')?.value).toBe('9876543210');
    click('Cancel');
    click('View saved addresses');
    await vi.waitFor(() => http.expectOne('/api/customer/addresses').flush([]));
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('No delivery addresses saved.');
    click('Add address');
    submit('dialog form');
    expect(document.activeElement?.id).toBe('address-label');
    expect(harness.routeNativeElement!.textContent).toContain('* Label is required.');
    http.expectNone({ method: 'POST', url: '/api/customer/addresses' });
    const address = { label: 'Home', recipientName: 'Test customer', contactNumber: '9876543210',
      line1: 'House 10', locality: 'Nashik', district: 'Nashik', state: 'Maharashtra', pinCode: '422001' };
    for (const [key, value] of Object.entries(address)) set('address-' + key, value);
    submit('dialog form');
    submit('dialog form');
    const request = http.expectOne({ method: 'POST', url: '/api/customer/addresses' });
    expect(request.request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(request.request.body).toMatchObject(address);
    const saved = { ...address, id: 1, isDefault: true };
    request.flush(saved, { status: 201, statusText: 'Created' });
    await vi.waitFor(() => {
      harness.detectChanges();
      http.expectOne('/api/customer/addresses').flush([saved]);
    });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Default');
  });

  it('sends public reset with CSRF only after matching passwords, preserving whitespace', async () => {
    const token = 'x'.repeat(43);
    await harness.navigateByUrl('/reset-password#' + token);
    set('reset-password', ' exact replacement password ');
    set('reset-confirm', 'different password');
    submit('form');
    expect(document.activeElement?.id).toBe('reset-confirm');
    expect(harness.routeNativeElement!.textContent).toContain('* Enter the same password again.');
    http.expectNone('/api/auth/csrf');
    set('reset-confirm', ' exact replacement password ');
    submit('form');
    csrf();
    const request = http.expectOne('/api/auth/reset-password');
    expect(request.request.headers.get('Authorization')).toBeNull();
    expect(request.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(request.request.body).toEqual({ token, newPassword: ' exact replacement password ' });
    request.flush(null, { status: 204, statusText: 'No Content' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Sign in with your new password.');
  });

  it('keeps forgot-password confirmation generic', async () => {
    await harness.navigateByUrl('/forgot-password');
    set('recovery-email', 'other@example.test');
    submit('form');
    csrf();
    http.expectOne('/api/auth/forgot-password').flush({}, { status: 202, statusText: 'Accepted' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('If password reset can proceed, check your email for a reset link.');
  });

  it('requires staff confirmation before changing a customer status', async () => {
    signIn();
    const navigation = harness.navigateByUrl('/admin/customers');
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({
      id: 7, name: 'Staff', email: 'staff@example.test', role: 'ADMIN',
    }));
    await navigation;
    const customer = { id: 5, name: 'Test customer', email: 'customer@example.test', enabled: true,
      emailVerifiedAt: '2026-12-29T12:00:00Z', registeredAt: null };
    const list = () => http.expectOne(request => request.url === '/api/admin/customers');
    await vi.waitFor(() => { harness.detectChanges(); list().flush({ items: [customer], page: 0, size: 20, total: 1 }); });
    harness.detectChanges();
    click('View details');
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/admin/customers/5').flush(customer); });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Date unavailable');
    click('Disable customer');
    http.expectNone('/api/admin/customers/5/status');
    click('Confirm');
    const change = http.expectOne({ method: 'PATCH', url: '/api/admin/customers/5/status' });
    expect(change.request.body).toEqual({ enabled: false });
    expect(change.request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(change.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    change.flush(null, { status: 204, statusText: 'No Content' });
    await vi.waitFor(() => { harness.detectChanges(); list().flush({ items: [], page: 0, size: 20, total: 0 }); });
    expect(harness.routeNativeElement!.textContent).toContain('Their sessions were revoked.');
  });
});
