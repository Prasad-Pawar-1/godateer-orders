import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { authInterceptor } from '../auth/auth.interceptor';
import { AccountRole, AuthService } from '../auth/auth.service';

describe('Administrator flows', () => {
  let harness: RouterTestingHarness;
  let http: HttpTestingController;
  const email = 'staff@example.test';
  const password = ' exact staff password ';
  const endpoint = '/api/admin/accounts';

  beforeAll(() => {
    // jsdom does not implement native modal dialogs.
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
      providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting()],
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

  function login(): void {
    TestBed.inject(AuthService).login({ email, password }).subscribe();
    csrf();
    http.expectOne('/api/auth/login').flush({ accessToken: 'staff-token', accountId: '1' });
  }

  async function profile(role: AccountRole): Promise<void> {
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({ id: 2, name: 'Staff', email, role }));
  }

  function setValue(selector: string, value: string): void {
    const input = harness.routeNativeElement!.querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
  }

  function submit(selector: string): void {
    harness.routeNativeElement!.querySelector(selector)!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    harness.detectChanges();
  }

  it('lets staff create a SKU and confirm a stock movement with bearer and CSRF proof', async () => {
    login();
    const navigation = harness.navigateByUrl('/admin/products');
    await profile('ADMIN');
    await navigation;
    const load = () => http.expectOne(request => request.url === '/api/admin/products' && request.method === 'GET');
    const pack = { id: 42, sku: 'FRESH-500', name: 'Fresh 500 g', description: 'Cook in a pan',
      packWeightGrams: 500, pricePaise: 9900, active: false, stockQuantity: 0 };
    const page = (items: object[]) => ({ items, total: items.length, page: 0, size: 20 });
    const flushResource = (request: () => ReturnType<typeof load>, items: object[]) =>
      vi.waitFor(() => {
        harness.detectChanges();
        request().flush(page(items));
      });
    await flushResource(load, []);
    harness.detectChanges();
    const click = (label: string) => {
      const buttons = [...harness.routeNativeElement!.querySelectorAll('button')];
      buttons.find(button => button.textContent?.trim() === label)!.click();
      harness.detectChanges();
    };
    click('Create product');
    const editor = harness.routeNativeElement!.querySelector<HTMLDialogElement>('dialog[open]');
    expect(editor?.textContent).toContain('New product');
    submit('form:has([formControlName="sku"])');
    http.expectNone({ method: 'POST', url: '/api/admin/products' });
    expect(document.activeElement?.id).toBe('product-sku');
    expect(editor?.textContent).toContain('* SKU is required.');
    setValue('[formControlName="sku"]', pack.sku);
    setValue('[formControlName="name"]', pack.name);
    setValue('[formControlName="description"]', pack.description);
    setValue('[formControlName="packWeightGrams"]', '500');
    setValue('[formControlName="price"]', '99');
    submit('form:has([formControlName="sku"])');
    const create = http.expectOne({ method: 'POST', url: '/api/admin/products' });
    expect(create.request.headers.get('Authorization')).toBe('Bearer staff-token');
    expect(create.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(create.request.body.price).toBe(99);
    create.flush(pack);
    harness.detectChanges();
    await flushResource(load, [pack]);
    harness.detectChanges();
    click('Edit product');
    const edit = harness.routeNativeElement!.querySelector('dialog[open]')!;
    expect(edit.textContent).toContain('Edit FRESH-500');
    expect(edit.textContent).toContain('Create a new SKU for a different pack size.');
    const weight = edit.querySelector<HTMLInputElement>('#product-weight')!;
    expect(weight.readOnly).toBe(true);
    expect(weight.value).toBe('500');
    setValue('[formControlName="name"]', 'Edited fresh pack');
    submit('dialog[open] form');
    const update = http.expectOne({ method: 'PUT', url: '/api/admin/products/42' });
    expect(update.request.body).toEqual({
      name: 'Edited fresh pack', description: pack.description, price: 99, active: false,
    });
    update.flush({ ...pack, name: 'Edited fresh pack' });
    await flushResource(load, [{ ...pack, name: 'Edited fresh pack' }]);
    harness.detectChanges();

    click('Manage stock');
    const historyUrl = '/api/admin/products/42/movements';
    const history = () => http.expectOne(request => request.url === historyUrl);
    await flushResource(history, []);
    harness.detectChanges();
    submit('form:has([formControlName="reason"])');
    expect(harness.routeNativeElement!.textContent).toContain('* Reason is required.');
    expect(document.activeElement?.id).toBe('stock-reason');
    setValue('[formControlName="reason"]', 'Morning delivery');
    submit('form:has([formControlName="reason"])');
    const url = '/api/admin/products/42/adjustments';
    http.expectNone(url);
    click('Confirm movement');
    const movement = http.expectOne({ method: 'POST', url });
    expect(movement.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(movement.request.body).toMatchObject({ type: 'ADD', quantity: 1, reason: 'Morning delivery' });
    const result = { actorId: 1, id: 1, movementType: 'ADD', quantityChange: 1,
      previousQuantity: 0, resultingQuantity: 1, reason: 'Morning delivery', createdAt: '2026-12-27T06:00:00Z' };
    movement.flush(result);
    harness.detectChanges();
    await flushResource(load, [{ ...pack, stockQuantity: 1 }]);
    await flushResource(history, [result]);
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Stock movement recorded.');
    expect(harness.routeNativeElement!.textContent).toContain('Morning delivery');
  });

  it('redirects ADMIN away from owner account management', async () => {
    login();
    const navigation = harness.navigateByUrl('/admin/accounts');
    await profile('ADMIN');
    await navigation;
    expect(TestBed.inject(Router).url).toBe('/admin-access');
    expect(harness.routeNativeElement!.textContent).toContain('Administrator access denied');
    http.expectNone(endpoint);
  });

  it('requires sign-in when restoring an unauthenticated administrator session', async () => {
    const navigation = harness.navigateByUrl('/admin');
    await vi.waitFor(() => csrf());
    http.expectOne('/api/auth/refresh').flush(null, { status: 401, statusText: 'Unauthorized' });
    await navigation;
    expect(TestBed.inject(Router).url).toBe('/login');
    http.expectNone('/api/auth/me');
  });

  it('offers a retry to the requested admin page after a service outage', async () => {
    login();
    const navigation = harness.navigateByUrl('/admin/accounts');
    await vi.waitFor(() => http.expectOne('/api/auth/me')
      .flush(null, { status: 503, statusText: 'Unavailable' }));
    await navigation;
    expect(TestBed.inject(Router).url).toBe('/admin-access');
    expect(harness.routeNativeElement!.textContent).toContain('temporarily unavailable');
    expect(harness.routeNativeElement!.querySelector('a[href="/admin/accounts"]')!.textContent).toContain('Try again');
  });

  it('shows the owner list, applies filters and uses CSRF and bearer proof for invitations', async () => {
    login();
    const navigation = harness.navigateByUrl('/admin/accounts');
    await profile('SUPER_ADMIN');
    await navigation;
    const initial = http.expectOne(request => request.method === 'GET' && request.url === endpoint);
    expect(initial.request.headers.get('Authorization')).toBe('Bearer staff-token');
    expect(harness.routeNativeElement!.textContent).toContain('Loading administrators');
    initial.flush({ items: [], page: 0, size: 20, total: 0 });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('No administrators');

    setValue('input[type=search]', 'staff');
    submit('form.controls');
    const filtered = http.expectOne(request => request.url === endpoint && request.params.get('query') === 'staff');
    expect(filtered.request.params.get('page')).toBe('0');
    filtered.flush({ items: [], page: 0, size: 20, total: 0 });

    setValue('#invite-name', 'Staff');
    setValue('#invite-email', email);
    submit('form.fields');
    const invite = http.expectOne({ method: 'POST', url: endpoint });
    expect(invite.request.body).toEqual({ name: 'Staff', email });
    expect(invite.request.headers.get('Authorization')).toBe('Bearer staff-token');
    expect(invite.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    invite.flush({ detail: 'An account already uses that email.' }, { status: 409, statusText: 'Conflict' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('#invite-email-error')!.textContent)
      .toContain('* An account already uses this email.');
    expect(document.activeElement?.id).toBe('invite-email');
  });

  it('accepts an invitation with exact password, cookie proof and no bearer credentials', async () => {
    const token = 'a'.repeat(43);
    await harness.navigateByUrl('/accept-invitation#' + token);
    setValue('#password', password);
    setValue('#confirmation', 'different password');
    submit('form');
    http.expectNone('/api/auth/csrf');
    expect(harness.routeNativeElement!.querySelector('#confirmation-error')!.textContent)
      .toContain('* Enter the same password again.');
    expect(document.activeElement?.id).toBe('confirmation');
    setValue('#confirmation', password);
    submit('form');
    csrf();
    const acceptance = http.expectOne({ method: 'POST', url: '/api/auth/accept-admin-invitation' });
    expect(acceptance.request.body).toEqual({ token, password });
    expect(acceptance.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(acceptance.request.headers.has('Authorization')).toBe(false);
    acceptance.flush(null, { status: 204, statusText: 'No Content' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Invitation accepted');
  });
});
