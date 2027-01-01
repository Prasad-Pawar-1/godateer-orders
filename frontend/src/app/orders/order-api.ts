import { DOCUMENT } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { SavedAddress } from '../customer/customer-api';

export interface OrderSummary {
  id: number; orderNumber: string; status: string; paymentStatus: string; paymentMethod: string;
  subtotalPaise: number; deliveryPaise: number; totalPaise: number; createdAt: string; customerName: string;
}
export interface OrderDetail {
  summary: OrderSummary;
  items: { sku: string; name: string; packWeightGrams: number; quantity: number; unitPricePaise: number; subtotalPaise: number }[];
  address: SavedAddress;
  history: { previousStatus: string | null; newStatus: string; reason: string | null; actorId?: number; createdAt: string }[];
  returns?: ReturnCount[];
}
export interface ReturnCount { sku: string; sellable: number; unsellable: number; }
export interface OrderAttempt { key: string; addressId: number; revision: string; }
interface OrderPage { items: OrderSummary[]; hasNext: boolean; }

@Injectable({ providedIn: 'root' })
export class OrderApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly window = inject(DOCUMENT).defaultView;

  pending(): OrderAttempt | null {
    const key = this.storageKey();
    if (!key) return null;
    try {
      const stored: OrderAttempt | null = JSON.parse(this.window?.sessionStorage.getItem(key) ?? 'null');
      return stored && typeof stored.key === 'string' && Number.isSafeInteger(stored.addressId) &&
        /^[a-f0-9]{64}$/.test(stored.revision) ? stored : null;
    } catch { return null; }
  }

  remember(attempt: OrderAttempt | null): void {
    const key = this.storageKey();
    if (!key) return;
    try {
      if (attempt) this.window?.sessionStorage.setItem(key, JSON.stringify(attempt));
      else this.window?.sessionStorage.removeItem(key);
    } catch { /* An in-memory attempt remains available for the current checkout. */ }
  }

  place(attempt: OrderAttempt) {
    return this.write(() => this.http.post<OrderDetail>('/api/customer/orders',
      { addressId: attempt.addressId, revision: attempt.revision }, { headers: { 'Idempotency-Key': attempt.key } }));
  }

  list(staff: boolean, page: number, filters: Record<string, string>) {
    return this.http.get<OrderPage>(this.url(staff), { params: { ...filters, page } });
  }

  detail(staff: boolean, id: number) { return this.http.get<OrderDetail>(this.url(staff) + '/' + id); }

  transition(staff: boolean, id: number, body: { status: string; expectedStatus: string; reason: string;
      cashCollected: boolean; returns?: ReturnCount[] }) {
    return this.write(() => this.http.patch<OrderDetail>(
      this.url(staff) + '/' + id + (staff ? '/status' : '/cancel'), staff ? body : { reason: body.reason },
    ));
  }

  private url(staff: boolean) { return staff ? '/api/admin/orders' : '/api/customer/orders'; }

  private storageKey() {
    const id = this.auth.activeAccountId();
    return id ? 'godateer:order-attempt:' + id : null;
  }

  private write<T>(request: () => Observable<T>) {
    const revision = this.auth.sessionRevision();
    return this.auth.ensureCsrf().pipe(switchMap(() => {
      this.auth.assertCurrent(revision);
      return request();
    }));
  }
}
