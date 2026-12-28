import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, Observable } from 'rxjs';
import { Field } from '../ui/field';
import { problemDetail, validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';
import { Cart, CartApi, CartItem, isAvailabilityConflict } from './cart-api';
import { CartLink } from './cart-link';

@Component({
  selector: 'app-cart-page',
  imports: [CurrencyPipe, RouterLink, ReactiveFormsModule, Field, Modal, CartLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cart-page.scss',
  templateUrl: './cart-page.html',
})
export class CartPage {
  private readonly api = inject(CartApi);
  private readonly destroy = inject(DestroyRef);
  protected readonly checkingOut = inject(ActivatedRoute).snapshot.data['checkout'] === true;
  protected readonly cart = this.api.cart;
  protected readonly address = signal<number | null>(null);
  protected readonly summary = rxResource({
    params: () => this.checkingOut ? { address: this.address(), version: this.api.changes() } : undefined,
    stream: ({ params }) => this.api.checkout(params.address),
  });
  protected readonly editor = signal<CartItem | 'clear' | null>(null);
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly form = inject(NonNullableFormBuilder).group({
    quantity: [1, [Validators.required, Validators.min(1), Validators.max(10000), Validators.pattern(/^\d+$/)]],
  });

  protected edit(item: CartItem): void {
    this.form.reset({ quantity: Math.min(item.quantity, this.maxQuantity(item)) });
    this.error.set('');
    this.editor.set(item);
  }

  protected maxQuantity(item: CartItem): number { return Math.min(item.stockQuantity, 10000); }

  protected save(event: Event, item: CartItem): void {
    if (!validateForm(this.form, event.target)) return;
    this.run(this.api.update(item.productId, this.form.controls.quantity.value, item.pricePaise));
  }

  protected clear(): void { this.run(this.api.clear()); }
  protected remove(item: CartItem): void { this.run(this.api.remove(item.productId)); }

  protected select(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    this.address.set(value ? Number(value) : null);
  }

  private run(request: Observable<Cart>): void {
    if (this.pending()) return;
    this.pending.set(true);
    this.error.set('');
    this.notice.set('');
    request.pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: () => { this.editor.set(null); this.notice.set('Cart updated.'); },
      error: (failure: unknown) => {
        const detail = problemDetail(failure);
        if (isAvailabilityConflict(failure)) {
          this.editor.set(null);
          this.cart.reload();
          this.error.set('Stock changed before we could save. Review the updated availability in your cart.');
          return;
        }
        this.error.set(detail.startsWith('The price changed') || detail.startsWith('The requested quantity') ||
          detail.startsWith('This product') ? detail : 'Could not confirm the update. Refresh the cart before retrying.');
      },
    });
  }
}
