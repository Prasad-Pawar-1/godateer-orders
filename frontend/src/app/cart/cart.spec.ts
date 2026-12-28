import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { authInterceptor } from '../auth/auth.interceptor';
import { AuthService } from '../auth/auth.service';

describe('Checkout preview', () => {
  it('shows the server-validated total and offers no order placement action', async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    TestBed.configureTestingModule({ providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/login');
    const auth = TestBed.inject(AuthService);
    auth.login({ email: 'customer@example.test', password: 'example' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'test-token', accountId: '1' });

    const navigation = harness.navigateByUrl('/checkout');
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({ id: 1, name: 'Customer', role: 'CUSTOMER' }));
    await navigation;
    const item = { productId: 2, name: 'Mushrooms', packWeightGrams: 200, quantity: 2, subtotalPaise: 11800, stockQuantity: 6 };
    const cart = { count: 2, items: [item], totalPaise: 11800, valid: true };
    await vi.waitFor(() => {
      harness.detectChanges();
      const checkout = http.expectOne('/api/customer/checkout');
      expect(checkout.request.headers.get('Authorization')).toBe('Bearer test-token');
      checkout.flush({ cart, addresses: [], selectedAddressId: null, deliveryPaise: 0, totalPaise: 11800, ready: false });
    });
    await vi.waitFor(() => http.expectOne('/api/customer/cart').flush(cart));
    harness.detectChanges();
    const page = harness.routeNativeElement!.textContent;
    expect(page).toContain('₹118');
    expect(page).toContain('Checkout is not ready');
    expect(page).toContain('Order placement is not available');
    expect(page).not.toContain('Place Order');
    expect(TestBed.inject(Router).url).toBe('/checkout');

    await harness.navigateByUrl('/');
    http.expectOne('/actuator/health').flush({ status: 'UP' });
    http.expectOne('/api/products').flush([{
      id: 2, name: 'Mushrooms', sku: 'TEST-200', slug: 'test-pack', pricePaise: 5900,
      packWeightGrams: 200, description: 'Test pack', inStock: true,
    }]);
    harness.detectChanges();
    const add = harness.routeNativeElement!.querySelector('article button') as HTMLButtonElement;
    add.click();
    add.click();
    const change = http.expectOne({ method: 'POST', url: '/api/customer/cart/items/2' });
    expect(change.request.body).toEqual({ quantity: 1 });
    expect(change.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    change.flush({ ...cart, count: 3 });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Packet added to your cart.');
    expect(harness.routeNativeElement!.textContent).toContain('Cart  (3)');

    add.click();
    http.expectOne({ method: 'POST', url: '/api/customer/cart/items/2' })
      .flush({ code: 'AVAILABILITY_CHANGED' }, { status: 409, statusText: 'Conflict' });
    http.expectOne('/api/products').flush([{
      id: 2, name: 'Mushrooms', sku: 'TEST-200', slug: 'test-pack', pricePaise: 5900,
      packWeightGrams: 200, description: 'Test pack', inStock: false, lowStockPackets: null,
    }]);
    await vi.waitFor(() => {
      harness.detectChanges();
      http.expectOne('/api/customer/cart').flush({ ...cart, items: [{ ...item, stockQuantity: 0 }] });
    });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Stock changed before we could add this packet.');
    const soldOut = harness.routeNativeElement!.querySelector('article button') as HTMLButtonElement;
    expect(soldOut.disabled).toBe(true);
    expect(soldOut.textContent).toContain('Out of stock');
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });
});
