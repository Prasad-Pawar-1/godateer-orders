import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { CustomerApi, StaffCustomer } from '../customer/customer-api';
import { Field } from '../ui/field';
import { validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';

@Component({
  selector: 'app-admin-customers',
  imports: [DatePipe, RouterLink, ReactiveFormsModule, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './admin.scss',
  templateUrl: './admin-customers.html',
})
export class AdminCustomers {
  private readonly api = inject(CustomerApi);
  private readonly destroy = inject(DestroyRef);
  protected readonly filters = inject(NonNullableFormBuilder).group({
    query: ['', Validators.maxLength(254)], verification: '', status: '', sort: 'registered', direction: 'desc',
  });
  protected readonly request = signal({ filters: this.filters.getRawValue(), page: 0 });
  protected readonly customers = rxResource({ params: this.request,
    stream: ({ params }) => this.api.customers(params.filters, params.page) });
  protected readonly selected = signal<number | undefined>(undefined);
  protected readonly detail = rxResource({ params: this.selected, stream: ({ params }) => this.api.detail(params) });
  protected readonly confirmation = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');

  protected search(event: Event): void {
    if (validateForm(this.filters, event.target)) this.request.set({ filters: this.filters.getRawValue(), page: 0 });
  }

  protected page(page: number): void { this.request.update(request => ({ ...request, page })); }

  protected open(id: number): void {
    this.error.set('');
    this.notice.set('');
    this.confirmation.set(false);
    this.selected.set(id);
  }

  protected close(): void {
    this.confirmation.set(false);
    this.selected.set(undefined);
  }

  protected change(customer: StaffCustomer): void {
    if (this.saving()) return;
    this.saving.set(true);
    this.error.set('');
    this.api.status(customer.id, !customer.enabled).pipe(takeUntilDestroyed(this.destroy),
      finalize(() => this.saving.set(false))).subscribe({
      next: () => {
        this.close();
        this.notice.set(customer.enabled ? 'Customer disabled. Their sessions were revoked.' : 'Customer enabled.');
        this.customers.reload();
      },
      error: (failure: unknown) => this.error.set(failure instanceof HttpErrorResponse && failure.status === 409
        ? 'Only verified customers can be enabled or disabled.' : 'Could not confirm the change. Refresh the list before retrying.'),
    });
  }
}
