import { CurrencyPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { afterNextRender, ChangeDetectionStrategy, Component, DestroyRef, ElementRef, inject, Injector, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { InventoryApi, ManagedProduct, StockAdjustment } from './inventory-api';
import { Field } from '../ui/field';
import { focusWithin, problemDetail, setFieldError, validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';

const MAX_PACKETS = 2147483647;

@Component({
  selector: 'app-admin-products',
  imports: [ReactiveFormsModule, RouterLink, CurrencyPipe, DatePipe, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./admin.scss', './admin-products.scss'],
  templateUrl: './admin-products.html',
})
export class AdminProducts {
  private readonly api = inject(InventoryApi);
  private readonly fb = inject(NonNullableFormBuilder);
  protected readonly filters = this.fb.group({ query: ['', Validators.maxLength(200)], status: '', sort: 'name', direction: 'asc' });
  protected readonly request = signal({ filters: this.filters.getRawValue(), page: 0 });
  protected readonly products = rxResource({
    params: this.request,
    stream: ({ params }) => this.api.list(params.filters, params.page),
  });

  protected readonly editor = signal<{ item: ManagedProduct | null } | null>(null);
  protected readonly productForm = this.fb.group({
    sku: ['', [Validators.required, Validators.maxLength(80), Validators.pattern(/^[a-z0-9]+(?:-[a-z0-9]+)*$/i)]],
    name: ['', [Validators.required, Validators.maxLength(200), Validators.pattern(/\S/)]],
    description: ['', [Validators.required, Validators.maxLength(2000), Validators.pattern(/\S/)]],
    packWeightGrams: [1, [Validators.required, Validators.min(1), Validators.max(MAX_PACKETS), Validators.pattern(/^\d+$/)]],
    price: [0.01, [Validators.required, Validators.min(0.01), Validators.max(21474836.47),
      Validators.pattern(/^\d+(?:\.\d{1,2})?$/)]],
    active: false,
  });
  protected readonly stock = signal<ManagedProduct | null>(null);
  protected readonly stockForm = this.fb.group({
    type: this.fb.control<StockAdjustment['type']>('ADD'),
    quantity: [1, [Validators.required, Validators.min(0), Validators.max(MAX_PACKETS), Validators.pattern(/^\d+$/),
      (control: AbstractControl) => control.value === 0 && control.parent?.get('type')?.value !== 'ADJUST' ? { positive: true } : null]],
    reason: ['', [Validators.required, Validators.maxLength(500), Validators.pattern(/\S/)]],
  });
  protected readonly confirmation = signal<StockAdjustment | null>(null);
  protected readonly historyPage = signal(0);
  protected readonly history = rxResource({
    params: () => {
      const item = this.stock();
      return item ? { id: item.id, page: this.historyPage() } : undefined;
    },
    stream: ({ params }) => this.api.history(params.id, params.page),
  });
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');

  protected search(event: Event): void {
    if (validateForm(this.filters, event.target)) this.request.set({ filters: this.filters.getRawValue(), page: 0 });
  }

  protected changePage(page: number): void {
    this.request.update(request => ({ ...request, page }));
  }

  protected edit(item: ManagedProduct | null): void {
    this.error.set('');
    this.notice.set('');
    this.stock.set(null);
    this.confirmation.set(null);
    this.editor.set({ item });
    this.productForm.reset({
      sku: item?.sku ?? '', name: item?.name ?? '', description: item?.description ?? '',
      packWeightGrams: item?.packWeightGrams ?? 1, price: item ? item.pricePaise / 100 : 0.01, active: item?.active ?? false,
    });
  }

  protected save(event: Event): void {
    const editor = this.editor();
    if (!editor || this.pending()) return;
    if (!validateForm(this.productForm, event.target)) return;
    const { sku, ...fields } = this.productForm.getRawValue();
    this.beginWrite();
    this.api.save(editor.item, sku, fields).pipe(takeUntilDestroyed(this.destroy),
      finalize(() => this.pending.set(false))).subscribe({
      next: () => {
        this.editor.set(null);
        this.notice.set('Product saved.');
        this.products.reload();
      },
      error: (failure: unknown) => {
        const detail = problemDetail(failure);
        const controls = this.productForm.controls;
        if (detail.startsWith('Price must')) {
          setFieldError(controls.price, 'Enter a positive rupee price with up to two decimal places.', event.target, 'product-price');
        } else if (detail.startsWith('Pack weight must')) {
          setFieldError(controls.packWeightGrams, 'Enter a positive whole number of grams.', event.target, 'product-weight');
        } else if (detail.startsWith('The SKU or') || detail.startsWith('Use letters, digits')) {
          const message = detail.startsWith('The SKU or') ? 'This SKU or its catalogue slug is already in use.'
            : 'Use letters, digits and hyphens.';
          setFieldError(controls.sku, message, event.target, 'product-sku');
        } else if (detail.startsWith('Name is required')) {
          setFieldError(controls.name, 'Enter a name of up to 200 characters.', event.target, 'product-name');
        } else if (detail.startsWith('Description is required')) {
          setFieldError(controls.description, 'Enter a description of up to 2,000 characters.', event.target, 'product-description');
        } else {
          this.report(failure);
        }
      },
    });
  }

  protected openStock(item: ManagedProduct): void {
    this.error.set('');
    this.notice.set('');
    this.editor.set(null);
    this.stockForm.reset({ type: 'ADD', quantity: 1, reason: '' });
    this.confirmation.set(null);
    this.historyPage.set(0);
    this.stock.set(item);
  }

  protected reviewAdjustment(event: Event): void {
    const product = this.stock();
    if (!product || this.pending()) return;
    if (!validateForm(this.stockForm, event.target)) return;
    const values = this.stockForm.getRawValue();
    this.error.set('');
    this.confirmation.set({ ...values, expectedQuantity: product.stockQuantity });
    this.focusAfterRender('[data-confirm-movement]');
  }

  protected applyAdjustment(): void {
    const product = this.stock();
    const adjustment = this.confirmation();
    if (!product || !adjustment || this.pending()) return;
    this.beginWrite();
    this.api.adjust(product.id, adjustment).pipe(takeUntilDestroyed(this.destroy),
      finalize(() => this.pending.set(false))).subscribe({
      next: movement => {
        this.stock.set({ ...product, stockQuantity: movement.resultingQuantity });
        this.confirmation.set(null);
        this.stockForm.reset({ type: 'ADD', quantity: 1, reason: '' });
        this.notice.set('Stock movement recorded.');
        if (this.historyPage() === 0) this.history.reload();
        else this.historyPage.set(0);
        this.products.reload();
      },
      error: (failure: unknown) => {
        this.confirmation.set(null);
        const detail = problemDetail(failure);
        if (detail.startsWith('Packet quantity must')) {
          setFieldError(this.stockForm.controls.quantity, 'Enter a whole packet quantity in range.', null);
          this.focusAfterRender('#stock-quantity');
        } else if (detail.startsWith('Reason is required')) {
          setFieldError(this.stockForm.controls.reason, 'Enter a reason of up to 500 characters.', null);
          this.focusAfterRender('#stock-reason');
        } else {
          this.report(failure);
        }
        if (failure instanceof HttpErrorResponse && failure.status === 409) this.products.reload();
      },
    });
  }

  private readonly destroy = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  private focusAfterRender(selector: string): void {
    afterNextRender(() => focusWithin(this.host.nativeElement, selector), { injector: this.injector });
  }

  private beginWrite(): void {
    this.pending.set(true);
    this.error.set('');
    this.notice.set('');
  }

  private report(failure: unknown): void {
    const status = failure instanceof HttpErrorResponse ? failure.status : 0;
    if (status === 409) {
      this.error.set('The change conflicts with existing data. Check the SKU or reopen inventory to review the latest balance.');
    } else if (status === 400) {
      this.error.set('The server rejected a value. Check the form and try again.');
    } else if (status === 401 || status === 403) {
      this.error.set('The request was denied. Check your sign-in and permissions.');
    } else {
      this.error.set('The result could not be confirmed. Reload the list and review current data before retrying.');
    }
  }
}
