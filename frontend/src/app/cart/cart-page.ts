import { CurrencyPipe, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { afterRenderEffect, ChangeDetectionStrategy, Component, DestroyRef, ElementRef, inject, OnInit, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, Observable, tap } from 'rxjs';
import { Field } from '../ui/field';
import { focusWithin, problemDetail, validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';
import { Cart, CartApi, CartItem, Checkout, isAvailabilityConflict } from './cart-api';
import { OrderApi, OrderAttempt } from '../orders/order-api';

@Component({
  selector: 'app-cart-page',
  imports: [CurrencyPipe, NgTemplateOutlet, RouterLink, ReactiveFormsModule, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cart-page.scss',
  templateUrl: './cart-page.html',
})
export class CartPage implements OnInit {
  private readonly api = inject(CartApi);
  private readonly destroy = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly route = inject(ActivatedRoute);
  protected readonly checkingOut = this.route.snapshot.data['checkout'] === true;
  private readonly orders = inject(OrderApi);
  private readonly router = inject(Router);
  protected readonly attempt = signal<OrderAttempt | null>(this.checkingOut ? this.orders.pending() : null);
  protected readonly cart = this.api.cart;
  protected readonly address = signal<number | null>(null);
  protected readonly summary = rxResource({
    params: () => this.checkingOut && !this.attempt()
      ? { address: this.address(), version: this.api.changes() } : undefined,
    stream: ({ params }) => this.api.checkout(params.address).pipe(tap({
      next: () => {
        if (this.rechecking) this.notice.set('Availability and totals updated. Review any issues below.');
        this.rechecking = false;
      },
      error: () => { this.rechecking = false; },
    })),
  });
  protected readonly editor = signal<CartItem | 'clear' | null>(null);
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly deliveryError = signal('');
  private rechecking = false;
  protected readonly form = inject(NonNullableFormBuilder).group({
    quantity: [1, [Validators.required, Validators.min(1), Validators.max(10000), Validators.pattern(/^\d+$/)]],
  });

  constructor() {
    const fragment = this.route.snapshot.fragment;
    if (!this.checkingOut && fragment && /^cart-item-\d+$/.test(fragment)) {
      const focusItem = afterRenderEffect(() => {
        if (this.cart.isLoading() || !this.cart.hasValue()) return;
        const selector = this.cart.value().items.some(item => `cart-item-${item.productId}` === fragment)
          ? `#${fragment}` : '#cart-title';
        focusWithin(this.host.nativeElement, selector);
        focusItem.destroy();
      });
    }
  }

  ngOnInit(): void {
    if (this.checkingOut) {
      this.destroy.onDestroy(() => this.api.clearCheckoutCount());
      return;
    }
    this.api.watchCart();
    if (!this.cart.isLoading()) this.cart.reload();
  }

  protected hasIssue(item: CartItem): boolean {
    return !item.active || item.stockQuantity < item.quantity || item.priceChanged;
  }

  protected canPlace(summary: Checkout): boolean {
    return !this.pending() && !this.summary.isLoading() && summary.ready && summary.cart.valid &&
      /^[a-f0-9]{64}$/.test(summary.revision ?? '');
  }

  protected recheck(): void {
    if (this.attempt() || this.pending() || this.summary.isLoading()) return;
    this.error.set('');
    this.notice.set('');
    this.rechecking = true;
    this.summary.reload();
  }

  protected edit(item: CartItem): void {
    this.form.controls.quantity.setValidators([
      Validators.required, Validators.min(1), Validators.max(this.maxQuantity(item)), Validators.pattern(/^\d+$/),
    ]);
    this.form.reset({ quantity: Math.min(item.quantity, this.maxQuantity(item)) });
    this.error.set('');
    this.editor.set(item);
  }

  protected maxQuantity(item: CartItem): number { return Math.min(item.stockQuantity, 10000); }

  protected save(event: Event, item: CartItem): void {
    if (!validateForm(this.form, event.target)) return;
    this.run(this.api.update(item.productId, this.form.controls.quantity.value, item.pricePaise), item);
  }

  protected clear(): void { this.run(this.api.clear()); }
  protected remove(item: CartItem): void { this.run(this.api.remove(item.productId)); }

  protected select(event: Event): void {
    if (this.attempt() || this.pending()) return;
    this.deliveryError.set('');
    this.error.set('');
    const value = (event.target as HTMLSelectElement).value;
    this.address.set(value ? Number(value) : null);
  }

  protected place(summary?: Checkout): void {
    if (this.pending() || (!this.attempt() && this.summary.isLoading())) return;
    this.error.set('');
    this.notice.set('');
    this.deliveryError.set('');
    let attempt = this.attempt();
    const recovering = attempt !== null;
    if (!attempt) {
      const selected = summary?.selectedAddressId;
      const address = summary?.addresses.find(item => item.id === selected);
      if (!address?.serviceable) {
        this.deliveryError.set('Choose a delivery address with an available PIN code.');
        focusWithin(this.host.nativeElement, '#delivery-address');
        return;
      }
      if (!summary?.ready || !summary.cart.valid) {
        this.error.set('Review the price and availability issues in your cart before placing an order.');
        focusWithin(this.host.nativeElement, '#checkout-total');
        return;
      }
      if (!summary.revision || !/^[a-f0-9]{64}$/.test(summary.revision)) {
        this.error.set('Checkout could not get an order-ready review from the server. Recheck availability. If this continues, ask support to check the server version.');
        focusWithin(this.host.nativeElement, '#checkout-total');
        return;
      }
      try {
        attempt = { addressId: address.id, revision: summary.revision, key: crypto.randomUUID() };
      } catch {
        this.error.set('Could not start a secure order request. Open checkout on HTTPS or localhost and try again.');
        focusWithin(this.host.nativeElement, '#checkout-total');
        return;
      }
      this.attempt.set(attempt);
      this.orders.remember(attempt);
    }
    this.pending.set(true);
    this.orders.place(attempt).pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: order => {
        this.orders.remember(null);
        this.attempt.set(null);
        this.api.purchased();
        void this.router.navigate(['/orders', order.summary.id]);
      },
      error: (failure: unknown) => {
        const detail = problemDetail(failure);
        if (failure instanceof HttpErrorResponse && [400, 404, 409].includes(failure.status) &&
            failure.statusText !== 'Browser session changed' &&
            (!recovering || (failure.status === 409 && detail.startsWith('Checkout changed.')))) {
          this.orders.remember(null);
          this.attempt.set(null);
          this.summary.reload();
          this.error.set(detail.startsWith('This request key was already used')
            ? detail : failure.status === 409
              ? 'Checkout changed while you were placing the order. Review the updated items, total and delivery address below before trying again.'
              : failure.status === 404
              ? 'The delivery address or order endpoint is no longer available. Review your address and reload checkout.'
              : 'Checkout could not be completed. Review the current cart and delivery details.');
        } else if (failure instanceof HttpErrorResponse && [401, 403].includes(failure.status)) {
          this.error.set('Sign in again or reload to renew the security check, then retry this same order request.');
        } else this.error.set('Order outcome is unconfirmed. Retry this same order request before placing another.');
      },
    });
  }

  private run(request: Observable<Cart>, item?: CartItem): void {
    if (this.pending()) return;
    this.pending.set(true);
    this.error.set('');
    this.notice.set('');
    request.pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: () => { this.editor.set(null); this.notice.set('Cart updated.'); },
      error: (failure: unknown) => {
        const detail = problemDetail(failure);
        if (isAvailabilityConflict(failure) || (item && failure instanceof HttpErrorResponse &&
            failure.status === 409 && detail.startsWith('The price changed'))) {
          this.editor.set(null);
          this.cart.reload();
          this.error.set(item
            ? `${item.name} changed before we could save. Review its updated availability and price below.`
            : 'Availability changed before we could save. Review the updated cart.');
          return;
        }
        this.error.set(detail.startsWith('The price changed') || detail.startsWith('The requested quantity') ||
          detail.startsWith('This product') ? detail : 'Could not confirm the update. Refresh the cart before retrying.');
      },
    });
  }
}
