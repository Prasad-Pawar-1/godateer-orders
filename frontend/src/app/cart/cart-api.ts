import { DOCUMENT } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, DestroyRef, inject, Injectable, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Observable, switchMap, tap } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { SavedAddress } from '../customer/customer-api';

export interface CartItem {
  productId: number; sku: string; name: string; packWeightGrams: number; pricePaise: number;
  stockQuantity: number; active: boolean; quantity: number; priceChanged: boolean; subtotalPaise: number;
}
export interface Cart { items: CartItem[]; count: number; totalPaise: number; valid: boolean; }
export interface Checkout {
  cart: Cart; addresses: (SavedAddress & { serviceable: boolean })[];
  selectedAddressId: number | null; deliveryPaise: number; totalPaise: number; ready: boolean; revision: string | null;
}
const CART = '/api/customer/cart';

export function isAvailabilityConflict(error: unknown): boolean {
  return error instanceof HttpErrorResponse && error.status === 409 && error.error?.code === 'AVAILABILITY_CHANGED';
}

@Injectable({ providedIn: 'root' })
export class CartApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly window = inject(DOCUMENT).defaultView;
  private readonly channel = this.openChannel();
  readonly changes = signal(0);
  private readonly checkoutCount = signal<{ account: string; count: number } | null>(null);
  readonly checkoutCartCount = computed(() => {
    const summary = this.checkoutCount();
    return this.auth.signedIn() && summary?.account === this.auth.activeAccountId() ? summary.count : null;
  });
  private remoteChanges = 0;
  private readonly cartRequested = signal(false);
  readonly cart = rxResource({
    params: () => this.cartRequested() && this.auth.customerSignedIn() ? this.auth.activeAccountId() ?? undefined : undefined,
    stream: () => this.http.get<Cart>(CART),
  });

  watchCart(): void {
    this.cartRequested.set(true);
  }

  constructor() {
    const receive = (id: unknown) => {
      if (typeof id !== 'string' || id !== this.auth.activeAccountId()) return;
      this.remoteChanges++;
      this.cart.reload();
      this.changes.update(value => value + 1);
    };
    const storage = (event: StorageEvent) => {
      if (event.key === 'godateer:cart-change') receive(event.newValue?.split(':')[0]);
    };
    if (this.channel) this.channel.onmessage = event => receive(event.data);
    this.window?.addEventListener('storage', storage);
    inject(DestroyRef).onDestroy(() => {
      this.channel?.close();
      this.window?.removeEventListener('storage', storage);
    });
  }

  add(id: number) { return this.write(() => this.http.post<Cart>(`${CART}/items/${id}`, { quantity: 1 })); }
  update(id: number, quantity: number, expectedPricePaise: number) {
    return this.write(() => this.http.put<Cart>(`${CART}/items/${id}`, { quantity, expectedPricePaise }));
  }
  remove(id: number) { return this.write(() => this.http.delete<Cart>(`${CART}/items/${id}`)); }
  clear() { return this.write(() => this.http.delete<Cart>(CART)); }
  checkout(addressId: number | null) {
    return this.http.get<Checkout>('/api/customer/checkout', { params: addressId === null ? {} : { addressId } }).pipe(
      tap(({ cart }) => {
        const account = this.auth.activeAccountId();
        if (account) this.checkoutCount.set({ account, count: cart.count });
      }),
    );
  }

  clearCheckoutCount(): void { this.checkoutCount.set(null); }

  purchased() {
    this.cart.reload();
    this.announce(this.auth.activeAccountId(), false);
  }

  private write(request: () => Observable<Cart>) {
    const revision = this.auth.sessionRevision();
    const owner = this.auth.activeAccountId();
    const remote = this.remoteChanges;
    return this.auth.ensureCsrf().pipe(switchMap(() => {
      this.auth.assertCurrent(revision);
      return request();
    }), tap(cart => {
      this.auth.assertCurrent(revision);
      if (remote === this.remoteChanges) this.cart.set(cart);
      else this.cart.reload();
      this.announce(owner);
    }));
  }

  private announce(owner: string | null, updateLocal = true): void {
    if (updateLocal) this.changes.update(value => value + 1);
    if (!owner) return;
    try {
      if (this.channel) this.channel.postMessage(owner);
      else this.window?.localStorage.setItem('godateer:cart-change', owner + ':' + crypto.randomUUID());
    } catch { /* A manual refresh still reads the server cart. */ }
  }

  private openChannel(): BroadcastChannel | undefined {
    try {
      const Channel = this.window?.BroadcastChannel;
      return Channel ? new Channel('godateer:cart-change') : undefined;
    } catch { return undefined; }
  }
}
