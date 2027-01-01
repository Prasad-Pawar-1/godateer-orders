import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { Field } from '../ui/field';
import { Modal } from '../ui/modal';
import { focusWithin, problemDetail, setFieldError, validateForm } from '../ui/form-feedback';
import { OrderApi, OrderDetail } from './order-api';

const NEXT: Record<string, string> = { PLACED: 'CONFIRMED', CONFIRMED: 'PREPARING', PREPARING: 'OUT_FOR_DELIVERY',
  OUT_FOR_DELIVERY: 'DELIVERED' };
type ReturnFields = FormGroup<{ sellable: FormControl<number | null>; unsellable: FormControl<number | null> }>;

@Component({
  selector: 'app-order-page',
  imports: [CurrencyPipe, DatePipe, RouterLink, ReactiveFormsModule, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './order-page.html',
  styles: `
    .return-packets { min-inline-size: 0; border-block-start: 1px solid var(--line); padding-block: .5rem; }
    .return-packets legend { max-inline-size: 100%; overflow-wrap: anywhere; font-weight: 650; }
  `,
})
export class OrderPage {
  private readonly api = inject(OrderApi);
  private readonly destroy = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute).snapshot;
  protected readonly staff = this.route.data['staff'] === true;
  protected readonly base = this.staff ? '/admin/orders' : '/orders';
  protected readonly id = Number(this.route.paramMap.get('id'));
  protected readonly statuses = [...Object.keys(NEXT), 'DELIVERED', 'CANCELLED', 'DELIVERY_FAILED'];
  private readonly fb = inject(NonNullableFormBuilder);
  protected readonly filters = this.fb.group({ query: ['', Validators.maxLength(254)],
    status: this.statuses.find(status => status === this.route.queryParamMap.get('status')) ?? '',
    from: '', to: '', direction: 'desc' });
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
  protected readonly returns = this.fb.array<ReturnFields>([]);
  protected readonly form = this.fb.group({ reason: '', cashCollected: false, returns: this.returns });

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

  protected open(status: string, items: OrderDetail['items'] = []): void {
    this.returns.clear();
    this.form.reset();
    this.form.controls.reason.setValidators(status === 'CANCELLED' || status === 'DELIVERY_FAILED'
      ? [Validators.required, Validators.maxLength(500), Validators.pattern(/\S/)] : []);
    this.form.controls.cashCollected.setValidators(status === 'DELIVERED' ? [Validators.requiredTrue] : []);
    this.form.controls.reason.updateValueAndValidity();
    this.form.controls.cashCollected.updateValueAndValidity();
    this.error.set('');
    if (status === 'DELIVERY_FAILED') {
      for (const item of items) {
        const validators = [Validators.required, Validators.min(0), Validators.max(item.quantity), Validators.pattern(/^\d+$/)];
        const sellable = new FormControl<number | null>(null, validators);
        const unsellable = new FormControl<number | null>(null, [...validators, control =>
          sellable.value !== null && control.value !== null && sellable.value + control.value !== item.quantity
            ? { packetTotal: true } : null]);
        this.returns.push(this.fb.group({ sellable, unsellable }));
      }
    }
    this.target.set(status);
  }

  protected submit(event: Event, order: OrderDetail): void {
    if (this.pending()) return;
    if (!validateForm(this.form, event.target)) {
      if (this.form.controls.reason.valid && this.returns.invalid) {
        const index = this.returns.controls.findIndex(row => row.invalid);
        const field = this.returns.at(index).controls.sellable.invalid ? 'sellable' : 'unsellable';
        focusWithin(event.target, `#return-${field}-${index}`);
      }
      return;
    }
    this.pending.set(true);
    this.error.set('');
    this.notice.set('');
    const failed = this.target() === 'DELIVERY_FAILED';
    const { reason, cashCollected } = this.form.getRawValue();
    this.api.transition(this.staff, order.summary.id,
      { status: this.target(), expectedStatus: order.summary.status, reason, cashCollected,
        ...(failed ? { returns: this.returns.getRawValue().map((row, index) => ({
          sku: order.items[index].sku, sellable: row.sellable!, unsellable: row.unsellable!,
        })) } : {}) })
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
          } else if (failed && failure instanceof HttpErrorResponse && failure.status === 400) {
            const detail = problemDetail(failure);
            if (detail.startsWith('Failure reason')) setFieldError(this.form.controls.reason, detail, event.target, 'cancel-reason');
            else this.error.set('Check that the counts for every SKU add up to the ordered packets.');
          } else this.error.set('Could not confirm the update. Refresh the order before retrying.');
        },
      });
  }
}
