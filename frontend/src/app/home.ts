import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { CartLink } from './cart/cart-link';
import { CartApi, isAvailabilityConflict } from './cart/cart-api';
import { BehaviorSubject, catchError, finalize, map, of, startWith, switchMap } from 'rxjs';

import { CatalogueService, Product } from './catalogue.service';
import { HealthService } from './health.service';
import { ProductCard } from './product-card';
import { AuthService } from './auth/auth.service';

type HealthState =
  | { kind: 'loading' }
  | { kind: 'success'; status: string }
  | { kind: 'error' };

type CatalogueState =
  | { kind: 'loading' }
  | { kind: 'loaded'; products: Product[] }
  | { kind: 'error' };

@Component({
  selector: 'app-home',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ProductCard, RouterLink, CartLink],
  templateUrl: './app.html',
  styleUrl: './app.scss'
})
export class Home {
  private readonly auth = inject(AuthService);
  protected readonly signedIn = this.auth.signedIn;
  protected readonly customerSignedIn = this.auth.customerSignedIn;
  protected readonly sessionState = this.auth.sessionState;
  protected readonly sessionRestoreError = this.auth.sessionRestoreError;
  protected readonly pending = signal(false);
  protected readonly feedback = signal<{ error: boolean; text: string } | null>(null);
  private readonly cart = inject(CartApi);
  private readonly router = inject(Router);
  private readonly destroy = inject(DestroyRef);

  protected stockLimitReached(product: Product): boolean {
    const available = product.lowStockPackets;
    if (available == null || !this.cart.cart.hasValue()) return false;
    const line = this.cart.cart.value().items.find(item => item.productId === product.id);
    return !!line && line.quantity >= available;
  }

  protected add(product: Product): void {
    if (this.sessionState() === 'initializing' || this.sessionRestoreError() === 'unavailable' ||
        this.pending() || !product.inStock || this.stockLimitReached(product)) return;
    if (!this.auth.accessToken()) {
      void this.router.navigate(['/login'], { queryParams: { cart: 'sign-in' } });
      return;
    }
    if (!this.auth.customerSignedIn()) {
      this.feedback.set({ error: true, text: 'Sign in with a customer account to add products.' });
      return;
    }
    this.pending.set(true);
    this.cart.add(product.id).pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: () => this.feedback.set({ error: false, text: 'Packet added to your cart.' }),
      error: (failure: unknown) => {
        if (isAvailabilityConflict(failure)) {
          if (this.cart.cart.hasValue() && this.cart.cart.value().items.some(item => item.productId === product.id)) {
            this.cart.cart.reload();
          }
          this.retryCatalogue();
          this.feedback.set({ error: true, text: 'Stock changed before we could add this packet. Check the latest availability.' });
        } else {
          this.feedback.set({ error: true, text: 'Could not add this packet. Check your cart before retrying.' });
        }
      },
    });
  }

  protected retrySession(): void {
    this.auth.initializeSession();
  }
  private readonly catalogue = inject(CatalogueService);
  private readonly reloadCatalogue = new BehaviorSubject<void>(undefined);
  protected readonly products = toSignal(this.reloadCatalogue.pipe(
    switchMap(() => this.catalogue.getProducts().pipe(
      map((products): CatalogueState => ({ kind: 'loaded', products })),
      startWith({ kind: 'loading' } as const),
      catchError(() => of<CatalogueState>({ kind: 'error' })),
    )),
  ), { requireSync: true });

  protected retryCatalogue(): void {
    this.reloadCatalogue.next();
  }

  protected readonly health = toSignal(
    inject(HealthService).getHealth().pipe(
      map(({ status }): HealthState => ({ kind: 'success', status })),
      catchError(() => of<HealthState>({ kind: 'error' })),
    ),
    { initialValue: { kind: 'loading' } as const },
  );
}
