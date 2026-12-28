import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Home } from './home';
import { CartApi } from './cart/cart-api';

describe('Home', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('uses fresh catalogue availability after replenishment despite stale cart stock', () => {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges();
    http.expectOne('/actuator/health').flush({ status: 'UP' });
    TestBed.inject(CartApi).cart.set({ count: 2, totalPaise: 11800, valid: true, items: [{
      productId: 1, sku: 'FRESH-200', name: 'Mushrooms', packWeightGrams: 200, pricePaise: 5900,
      stockQuantity: 2, active: true, quantity: 2, priceChanged: false, subtotalPaise: 11800,
    }] });
    const product = { id: 1, sku: 'FRESH-200', slug: 'fresh', name: 'Mushrooms', description: 'Fresh pack',
      packWeightGrams: 200, pricePaise: 5900, inStock: true };
    const button = () => fixture.nativeElement.querySelector('article button') as HTMLButtonElement;
    http.expectOne('/api/products').flush([{ ...product, lowStockPackets: 2 }]);
    fixture.detectChanges();
    expect(button().disabled).toBe(true);

    for (const lowStockPackets of [4, null]) {
      fixture.componentInstance['retryCatalogue']();
      http.expectOne('/api/products').flush([{ ...product, lowStockPackets }]);
      fixture.detectChanges();
      expect(button().disabled).toBe(false);
      expect(button().textContent).toContain('Add to cart');
    }
  });

  it('shows loading and then displays the backend status', () => {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const status = page.querySelector('footer [role="status"]');

    expect(page.querySelector('h1')?.textContent).toContain('Godateer catalogue');
    expect(page.querySelector('a[href="/register"]')).not.toBeNull();
    expect(page.querySelector('a[href="/login"]')).not.toBeNull();
    expect(status?.textContent).toContain('Checking backend health');

    http.expectOne({ method: 'GET', url: '/actuator/health' }).flush({ status: 'UP' });
    http.expectOne('/api/products').flush([]);
    fixture.detectChanges();

    expect(status?.textContent).toContain('Backend health: UP');
  });

  it('shows an error when the backend returns HTTP 503', () => {
    const fixture = TestBed.createComponent(Home);
    const page = fixture.nativeElement as HTMLElement;

    http.expectOne({ method: 'GET', url: '/actuator/health' }).flush(
      { status: 'DOWN' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    http.expectOne('/api/products').flush([]);
    fixture.detectChanges();

    expect(page.querySelector('footer [role="status"]')?.textContent).toContain(
      'Could not check backend health.',
    );
  });

  it('renders API details and matches the three product images by SKU', () => {
    const fixture = TestBed.createComponent(Home);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('main [role="status"]')?.textContent).toContain('Loading products');
    http.expectOne('/actuator/health').flush({ status: 'UP' });
    http.expectOne({ method: 'GET', url: '/api/products' }).flush([
      { id: 1, sku: 'GOD-OYS-FRESH-200', slug: 'oyster-mushrooms-200g', name: 'Fresh Oyster Mushrooms',
        description: 'Cook in a stir-fry.', packWeightGrams: 200, pricePaise: 5900, inStock: true },
      { id: 2, sku: 'GOD-OYS-DRIED-050', slug: 'dried-oyster-mushrooms-50g', name: 'Dried Oyster Mushrooms',
        description: 'Soak first.', packWeightGrams: 50, pricePaise: 13900, inStock: false },
      { id: 3, sku: 'GOD-OYS-POWDER-050', slug: 'oyster-mushroom-powder-50g', name: 'Oyster Mushroom Powder',
        description: 'Stir into a sauce.', packWeightGrams: 50, pricePaise: 14900, inStock: true, lowStockPackets: 3 },
    ]);
    fixture.detectChanges();

    const cards = page.querySelectorAll('article');
    expect(cards).toHaveLength(3);
    expect(cards[0].textContent).toContain('Fresh Oyster Mushrooms');
    expect(cards[0].textContent).toContain('200 g');
    expect(cards[0].textContent).toContain('₹59');
    expect(cards[0].textContent).toContain('In stock');
    expect(cards[1].textContent).toContain('50 g');
    expect(cards[1].textContent).toContain('₹139');
    expect(cards[1].textContent).toContain('Out of stock');
    expect(cards[2].textContent).toContain('₹149');
    expect(cards[2].textContent).toContain('Stir into a sauce.');
    expect(Array.from(page.querySelectorAll('article img'), (img) => img.getAttribute('src'))).toEqual([
      'catalogue/fresh-oyster-200g.jpg', 'catalogue/dried-oyster-50g.jpg', 'catalogue/oyster-powder-50g.jpg',
    ]);
    expect(page.querySelector('article button')?.textContent).toContain('Add to cart');
    const soldOut = page.querySelectorAll<HTMLButtonElement>('article button')[1];
    expect(soldOut.textContent).toContain('Out of stock');
    expect(soldOut.disabled).toBe(true);
    expect(page.textContent).toContain('Only 3 packets left');
  });

  it('shows an error and retries into the empty state', () => {
    const fixture = TestBed.createComponent(Home);
    const page = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    http.expectOne('/actuator/health').flush({ status: 'UP' });
    http.expectOne('/api/products').flush(null, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('could not be loaded');

    page.querySelector<HTMLButtonElement>('button.retry')!.click();
    fixture.detectChanges();
    expect(page.querySelector('main [role="status"]')?.textContent).toContain('Loading products');
    http.expectOne('/api/products').flush([]);
    fixture.detectChanges();
    expect(page.querySelector('main [role="status"]')?.textContent).toContain('No products');
  });
});
