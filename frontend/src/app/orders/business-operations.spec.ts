import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { AuthService } from '../auth/auth.service';
import { authInterceptor } from '../auth/auth.interceptor';

describe('Staff business operations', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    TestBed.configureTestingModule({ providers: [
      provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(),
    ] });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create('/login');
    TestBed.inject(AuthService).login({ email: 'operator@example.test', password: 'test password' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'fixture-token', accountId: '3' });
  });

  afterEach(() => {
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  async function open(path: string) {
    const nav = harness.navigateByUrl(path);
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({ id: 3, name: 'Operator', role: 'ADMIN' }));
    await nav;
    harness.detectChanges();
    return harness.routeNativeElement!;
  }

  it('loads metrics with bearer proof and renders a filtered action and the empty recent-orders state', async () => {
    const page = await open('/admin');
    const request = http.expectOne('/api/admin/dashboard');
    expect(request.request.headers.get('Authorization')).toBe('Bearer fixture-token');
    request.flush({ metrics: {
      registeredCustomers: 6, totalOrders: 0, awaitingConfirmation: 0, activeOrders: 0, deliveredOrders: 0,
      cancelledOrders: 0, failedOrders: 0, revenuePaise: 0, lowStockSkus: 2, outOfStockSkus: 1,
      completedCustomers: 0, repeatCustomers: 0,
    }, recentOrders: [], lowStockThreshold: 5 });
    await vi.waitFor(() => {
      harness.detectChanges();
      expect(page.textContent).toContain('No orders have been placed yet.');
    });
    expect(page.querySelector('a[href="/admin/orders?status=PLACED"]')).not.toBeNull();
    expect(page.textContent).toContain('Low stock means 1 to 5 packets.');
  });

  it('requires explicit packet counts and submits only a valid failed-delivery reconciliation', async () => {
    const page = await open('/admin/orders/12');
    const order = { summary: { id: 12, status: 'OUT_FOR_DELIVERY', orderNumber: 'GO-12', paymentStatus: 'PENDING',
      subtotalPaise: 11800, deliveryPaise: 0, totalPaise: 11800 }, address: {},
      items: [{ sku: 'FRESH', name: 'Fresh mushrooms', quantity: 2 }], history: [] };
    http.expectOne('/api/admin/orders/12').flush(order);
    const button = await vi.waitFor(() => {
      harness.detectChanges();
      const action = [...page.querySelectorAll('button')].find(button => button.textContent?.trim() === 'Record failed delivery');
      expect(action).toBeDefined();
      return action!;
    });
    button.click();
    harness.detectChanges();
    const set = (id: string, value: string) => {
      const field = page.querySelector<HTMLInputElement>('#' + id)!;
      field.value = value;
      field.dispatchEvent(new Event('input', { bubbles: true }));
    };
    const submit = () => {
      page.querySelector('dialog form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
      harness.detectChanges();
    };
    set('cancel-reason', 'Customer unavailable');
    set('return-sellable-0', '1');
    set('return-unsellable-0', '0');
    submit();
    expect(document.activeElement?.id).toBe('return-unsellable-0');
    expect(page.textContent).toContain('* Sellable and unsellable counts must add up');
    http.expectNone('/api/admin/orders/12/status');
    set('return-unsellable-0', '1');
    submit();
    submit();
    const request = http.expectOne('/api/admin/orders/12/status');
    expect(request.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    expect(request.request.body).toMatchObject({ status: 'DELIVERY_FAILED', expectedStatus: 'OUT_FOR_DELIVERY',
      reason: 'Customer unavailable', returns: [{ sku: 'FRESH', sellable: 1, unsellable: 1 }] });
    request.flush({ ...order, summary: { ...order.summary, status: 'DELIVERY_FAILED' }, returns: request.request.body.returns });
    harness.detectChanges();
    expect(page.textContent).toContain('1 restocked');
  });
});
