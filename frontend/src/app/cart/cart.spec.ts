import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { authInterceptor } from '../auth/auth.interceptor';
import { AuthService } from '../auth/auth.service';
import { SiteNavigation } from '../ui/site-navigation';

describe('Checkout preview', () => {
  it('revalidates checkout conflicts and requires consent to resolve stock and price issues', async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    sessionStorage.removeItem('godateer:order-attempt:7');
    TestBed.configureTestingModule({ providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/login');
    TestBed.inject(AuthService).login({ email: 'customer@example.test', password: 'example' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'test-token', accountId: '7' });
    const navigation = harness.navigateByUrl('/checkout');
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({ id: 7, name: 'Customer', role: 'CUSTOMER' }));
    await navigation;
    const fresh = { productId: 2, name: 'Fresh mushrooms', sku: 'FRESH', packWeightGrams: 200,
      quantity: 1, subtotalPaise: 5900, pricePaise: 5900, stockQuantity: 6, active: true, priceChanged: false };
    const dried = { ...fresh, productId: 3, name: 'Dried mushrooms', sku: 'DRIED' };
    const cart = { count: 2, items: [fresh, dried], totalPaise: 11800, valid: true };
    const address = { id: 11, label: 'Home', serviceable: true, pinCode: '422001' };
    const summary = { cart, addresses: [address], selectedAddressId: 11, deliveryPaise: 0,
      totalPaise: 11800, ready: true, revision: 'a'.repeat(64) };
    const changedDried = { ...dried, priceChanged: true, pricePaise: 6900, subtotalPaise: 6900 };
    const blocked = { ...cart, valid: false, items: [{ ...fresh, stockQuantity: 0 }, changedDried], totalPaise: 12800 };
    const checkout = (value: object) => vi.waitFor(() => {
      harness.detectChanges();
      http.expectOne('/api/customer/checkout').flush(value);
    });
    const button = (label: string) => {
      harness.detectChanges();
      return [...harness.routeNativeElement!.querySelectorAll('button')].find(node => node.textContent?.trim() === label)!;
    };
    await checkout(summary);
    button('Place order').click();
    http.expectOne({ method: 'POST', url: '/api/customer/orders' })
      .flush({ detail: 'Checkout changed.' }, { status: 409, statusText: 'Conflict' });
    const updated = { ...summary, cart: blocked, ready: false, totalPaise: 12800 };
    await checkout(updated);
    expect(button('Place order').disabled).toBe(true);
    expect(harness.routeNativeElement!.textContent).toContain('Fresh mushrooms is out of stock');
    expect(harness.routeNativeElement!.textContent).toContain('Dried mushrooms has a new price');
    expect(harness.routeNativeElement!.textContent).toContain('₹128');
    expect(harness.routeNativeElement!.querySelector('a[href="/cart#cart-item-2"]')).not.toBeNull();
    button('Recheck availability').click();
    await checkout(updated);
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Availability and totals updated');
    http.expectNone('/api/customer/cart');
    http.expectNone('/api/customer/orders');

    await harness.navigateByUrl('/cart#cart-item-2');
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/cart').flush(blocked); });
    expect(button('Proceed to checkout').disabled).toBe(true);
    button('Remove Fresh mushrooms').click();
    const pricePending = { ...blocked, count: 1, items: [changedDried], totalPaise: 6900 };
    http.expectOne({ method: 'DELETE', url: '/api/customer/cart/items/2' }).flush(pricePending);
    button('Review updated price').click();
    harness.detectChanges();
    http.expectNone('/api/customer/cart/items/3');
    harness.routeNativeElement!.querySelector('dialog form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    const acceptance = http.expectOne({ method: 'PUT', url: '/api/customer/cart/items/3' });
    expect(acceptance.request.body).toEqual({ quantity: 1, expectedPricePaise: 6900 });
    acceptance.flush({ ...pricePending, valid: true, items: [{ ...changedDried, priceChanged: false }] });
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('a[href="/checkout"]')?.textContent).toContain('Proceed to checkout');
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

  it('retries an uncertain placement with the same key and opens confirmation', async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    sessionStorage.removeItem('godateer:order-attempt:7');
    TestBed.configureTestingModule({ providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const harness = await RouterTestingHarness.create('/login');
    TestBed.inject(AuthService).login({ email: 'customer@example.test', password: 'example' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'test-token', accountId: '7' });
    const navigation = harness.navigateByUrl('/checkout');
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush({ id: 7, name: 'Customer', role: 'CUSTOMER' }));
    await navigation;
    const item = { productId: 2, name: 'Mushrooms', sku: 'FRESH', packWeightGrams: 200, quantity: 1, subtotalPaise: 5900 };
    const cart = { count: 1, items: [item], totalPaise: 5900, valid: true };
    const address = { id: 11, label: 'Home', serviceable: true, pinCode: '422001' };
    const revision = 'a'.repeat(64);
    const summary = { cart, addresses: [address], selectedAddressId: 11, deliveryPaise: 0, totalPaise: 5900, ready: true };
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/checkout').flush(summary); });
    http.expectNone('/api/customer/cart');
    const click = (label: string) => {
      harness.detectChanges();
      [...harness.routeNativeElement!.querySelectorAll('button')].find(button => button.textContent?.trim() === label)!.click();
    };
    harness.detectChanges();
    const place = [...harness.routeNativeElement!.querySelectorAll('button')].find(button => button.textContent?.trim() === 'Place order')!;
    expect(place.disabled).toBe(true);
    expect(harness.routeNativeElement!.textContent).toContain('could not get an order-ready review');
    http.expectNone('/api/customer/orders');
    click('Recheck availability');
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/checkout').flush({ ...summary, revision }); });
    click('Place order');
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Submitting your order');
    expect([...harness.routeNativeElement!.querySelectorAll('button')].find(button => button.textContent?.includes('Submitting'))?.disabled).toBe(true);
    const initial = http.expectOne('/api/customer/orders');
    const key = initial.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    expect(initial.request.headers.get('X-XSRF-TOKEN')).toBe('proof');
    initial.flush(null, { status: 503, statusText: 'Unavailable' });
    click('Retry pending order');
    const retry = http.expectOne('/api/customer/orders');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    expect(retry.request.body).toEqual({ addressId: 11, revision });
    const order = { summary: { id: 12, orderNumber: 'GO-10001', status: 'PLACED', paymentStatus: 'PENDING',
      totalPaise: 5900, subtotalPaise: 5900, deliveryPaise: 0 }, items: [item], address, history: [] };
    retry.flush(order);
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/orders/12').flush(order); });
    for (const request of http.match(request => request.url === '/api/customer/cart' || request.url === '/api/customer/checkout')) {
      if (request.cancelled) continue;
      request.flush(request.request.url.endsWith('/cart') ? { items: [], count: 0, totalPaise: 0, valid: false }
        : { cart: { items: [] }, ready: false });
    }
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('GO-10001');
    expect(sessionStorage.getItem('godateer:order-attempt:7')).toBeNull();
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });
  it('locks delivery and resumes the original uncertain order after reload', async () => {
    localStorage.removeItem('godateer:browser-session-change');
    sessionStorage.removeItem('godateer:tab-session-change');
    sessionStorage.removeItem('godateer:tab-account-hint');
    sessionStorage.removeItem('godateer:order-attempt:7');
    const configure = () => {
      TestBed.configureTestingModule({ providers: [provideRouter(routes),
        provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()] });
      return TestBed.inject(HttpTestingController);
    };
    let http = configure();
    let harness = await RouterTestingHarness.create('/login');
    const click = (label: string) => {
      harness.detectChanges();
      [...harness.routeNativeElement!.querySelectorAll('button')]
        .find(button => button.textContent?.trim() === label)!.click();
    };
    TestBed.inject(AuthService).login({ email: 'customer@example.test', password: 'example' }).subscribe();
    document.cookie = 'XSRF-TOKEN=proof; Path=/';
    http.expectOne('/api/auth/csrf').flush(null);
    http.expectOne('/api/auth/login').flush({ accessToken: 'test-token', accountId: '7' });
    const profile = { id: 7, name: 'Customer', role: 'CUSTOMER' };
    const navigation = harness.navigateByUrl('/checkout');
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush(profile));
    await navigation;
    const addresses = [{ id: 11, label: 'Home', serviceable: true }, { id: 12, label: 'Work', serviceable: true }];
    const item = { productId: 2, name: 'Mushrooms', quantity: 1, active: true, stockQuantity: 3, subtotalPaise: 5900 };
    const revision = 'a'.repeat(64);
    const summary = { cart: { items: [item], valid: true, totalPaise: 5900 }, addresses, selectedAddressId: 11,
      deliveryPaise: 0, totalPaise: 5900, ready: true, revision };
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/checkout').flush(summary); });
    harness.detectChanges();
    const selector = harness.routeNativeElement!.querySelector<HTMLSelectElement>('#delivery-address')!;
    selector.value = '12';
    selector.dispatchEvent(new Event('change', { bubbles: true }));
    await vi.waitFor(() => {
      harness.detectChanges();
      http.expectOne('/api/customer/checkout?addressId=12').flush({ ...summary, selectedAddressId: 12 });
    });
    click('Place order');
    const initial = http.expectOne('/api/customer/orders');
    const key = initial.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    expect(initial.request.body).toEqual({ addressId: 12, revision });
    initial.flush(null, { status: 503, statusText: 'Unavailable' });

    const expectRecovery = () => {
      harness.detectChanges();
      const page = harness.routeNativeElement!;
      expect(page.textContent).toContain('original delivery address');
      expect(page.querySelector('#delivery-address')).toBeNull();
      expect(page.textContent).not.toContain('Place order');
    };
    expectRecovery();
    http.verify();

    TestBed.resetTestingModule();
    http = configure();
    harness = await RouterTestingHarness.create('/login');
    const reload = harness.navigateByUrl('/checkout');
    await vi.waitFor(() => http.expectOne('/api/auth/csrf').flush(null));
    http.expectOne('/api/auth/refresh').flush({ accessToken: 'restored-token', accountId: '7' });
    await vi.waitFor(() => http.expectOne('/api/auth/me').flush(profile));
    await reload;
    expectRecovery();
    http.expectNone(request => request.url === '/api/customer/checkout');
    click('Retry pending order');
    const retry = http.expectOne('/api/customer/orders');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    expect(retry.request.body).toEqual({ addressId: 12, revision });
    retry.flush(null, { status: 404, statusText: 'Not Found' });
    expectRecovery();
    expect(sessionStorage.getItem('godateer:order-attempt:7')).not.toBeNull();

    click('Retry pending order');
    http.expectOne('/api/customer/orders')
      .flush({ detail: 'Checkout changed.' }, { status: 409, statusText: 'Conflict' });
    await vi.waitFor(() => { harness.detectChanges(); http.expectOne('/api/customer/checkout').flush(summary); });
    harness.detectChanges();
    expect(harness.routeNativeElement!.querySelector('#delivery-address')).not.toBeNull();
    expect(sessionStorage.getItem('godateer:order-attempt:7')).toBeNull();
    http.verify();
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; Path=/';
  });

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
    http.expectNone('/api/customer/cart');
    harness.detectChanges();
    const page = harness.routeNativeElement!.textContent;
    expect(page).toContain('₹118');
    expect(page).toContain('Checkout is not ready');
    expect(page).toContain('Pay cash on delivery');
    const place = [...harness.routeNativeElement!.querySelectorAll('button')].find(button => button.textContent?.trim() === 'Place order')!;
    expect(place.disabled).toBe(true);
    expect(harness.routeNativeElement!.textContent).toContain('Choose a saved address with an available PIN code');
    http.expectNone('/api/customer/orders');
    expect(TestBed.inject(Router).url).toBe('/checkout');

    await harness.navigateByUrl('/');
    const header = TestBed.createComponent(SiteNavigation);
    header.detectChanges();
    http.expectOne('/api/products').flush([{
      id: 2, name: 'Mushrooms', sku: 'TEST-200', slug: 'test-pack', pricePaise: 5900,
      packWeightGrams: 200, description: 'Test pack', inStock: true,
    }]);
    await vi.waitFor(() => http.expectOne('/api/customer/cart').flush(cart));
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
    header.detectChanges();
    expect(header.nativeElement.querySelector('.cart-navigation')?.textContent).toContain('(3)');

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
