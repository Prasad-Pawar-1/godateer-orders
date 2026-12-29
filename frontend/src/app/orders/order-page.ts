import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { Field } from '../ui/field';
import { Modal } from '../ui/modal';
import { validateForm } from '../ui/form-feedback';
import { OrderApi, OrderDetail } from './order-api';

const NEXT: Record<string, string> = { PLACED: 'CONFIRMED', CONFIRMED: 'PREPARING', PREPARING: 'OUT_FOR_DELIVERY',
  OUT_FOR_DELIVERY: 'DELIVERED' };

@Component({
  selector: 'app-order-page',
  imports: [CurrencyPipe, DatePipe, RouterLink, ReactiveFormsModule, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './order-page.html',
})
export class OrderPage {
  private readonly api = inject(OrderApi);
  private readonly destroy = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute).snapshot;
  protected readonly staff = this.route.data['staff'] === true;
  protected readonly base = this.staff ? '/admin/orders' : '/orders';
  protected readonly id = Number(this.route.paramMap.get('id'));
  protected readonly statuses = [...Object.keys(NEXT), 'DELIVERED', 'CANCELLED'];
  private readonly fb = inject(NonNullableFormBuilder);
  protected readonly filters = this.fb.group({ query: ['', Validators.maxLength(254)], status: '', from: '', to: '', direction: 'desc' });
  protected readonly query = signal<{ page: number; filters: Record<string, string> }>({
    page: 0, filters: this.staff ? this.filters.getRawValue() : {},
  });
  protected readonly orders = rxResource({ params: () => this.id ? undefined : this.query(),
    stream: ({ params }) => this.api.list(this.staff, params.page, params.filters) });
  protected readonly detail = rxResource({ params: () => this.id || undefined,
    stream: ({ params }) => this.api.detail(this.staff, params) });
  protected readonly target = signal('');
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');
  protected readonly form = this.fb.group({ reason: '', cashCollected: false });

  protected search(event: Event): void {
    if (!validateForm(this.filters, event.target)) return;
    const filters = this.filters.getRawValue();
    if (filters.from && filters.to && filters.from > filters.to) {
      this.error.set('The end date must be on or after the start date.');
      return;
    }
    this.error.set('');
    this.query.set({ page: 0, filters });
  }
  protected page(delta: number): void { this.query.update(value => ({ ...value, page: value.page + delta })); }
  protected next(status: string): string | undefined { return this.staff ? NEXT[status] : undefined; }
  protected canCancel(status: string): boolean {
    return status === 'PLACED' || (this.staff && ['CONFIRMED', 'PREPARING'].includes(status));
  }
  protected label(status: string): string { return status.replaceAll('_', ' ').toLowerCase(); }

  protected open(status: string): void {
    this.form.reset();
    this.form.controls.reason.setValidators(status === 'CANCELLED'
      ? [Validators.required, Validators.maxLength(500), Validators.pattern(/\S/)] : []);
    this.form.controls.cashCollected.setValidators(status === 'DELIVERED' ? [Validators.requiredTrue] : []);
    this.form.controls.reason.updateValueAndValidity();
    this.form.controls.cashCollected.updateValueAndValidity();
    this.error.set('');
    this.target.set(status);
  }

  protected submit(event: Event, order: OrderDetail): void {
    if (this.pending() || !validateForm(this.form, event.target)) return;
    this.pending.set(true);
    this.error.set('');
    this.api.transition(this.staff, order.summary.id,
      { status: this.target(), expectedStatus: order.summary.status, ...this.form.getRawValue() })
      .pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
        next: updated => {
          this.detail.set(updated);
          this.target.set('');
          this.notice.set('Order status updated.');
        },
        error: (failure: unknown) => {
          if (failure instanceof HttpErrorResponse && failure.status === 409) {
            this.target.set('');
            this.detail.reload();
            this.error.set('The order status changed. Review the latest actions.');
          } else this.error.set('Could not confirm the update. Refresh the order before retrying.');
        },
      });
  }
}
