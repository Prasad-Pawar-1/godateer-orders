import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export interface ManagedProduct {
  id: number;
  sku: string;
  name: string;
  description: string;
  packWeightGrams: number;
  pricePaise: number;
  active: boolean;
  stockQuantity: number;
}

export interface ProductFields {
  name: string;
  description: string;
  price: number;
  active: boolean;
}

export interface StockAdjustment {
  type: 'ADD' | 'REDUCE' | 'ADJUST';
  quantity: number;
  reason: string;
  expectedQuantity: number;
}

export interface StockMovement {
  id: number;
  actorId: number;
  movementType: StockAdjustment['type'];
  quantityChange: number;
  previousQuantity: number;
  resultingQuantity: number;
  reason: string;
  createdAt: string;
}

export interface ResultPage<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

const PRODUCTS = '/api/admin/products';

@Injectable({ providedIn: 'root' })
export class InventoryApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  list(filters: { query: string; status: string; sort: string; direction: string }, page: number) {
    return this.http.get<ResultPage<ManagedProduct>>(PRODUCTS, {
      params: new HttpParams({ fromObject: { ...filters, page } }),
    });
  }

  save(product: ManagedProduct | null, draft: ProductFields & { sku: string; packWeightGrams: number }) {
    const { sku, packWeightGrams, ...fields } = draft;
    const revision = this.auth.sessionRevision();
    return this.auth.ensureCsrf().pipe(switchMap(() => {
      this.auth.assertCurrent(revision);
      return product
        ? this.http.put<ManagedProduct>(`${PRODUCTS}/${product.id}`, fields)
        : this.http.post<ManagedProduct>(PRODUCTS, { sku, packWeightGrams, ...fields });
    }));
  }

  adjust(id: number, adjustment: StockAdjustment) {
    const revision = this.auth.sessionRevision();
    return this.auth.ensureCsrf().pipe(switchMap(() => {
      this.auth.assertCurrent(revision);
      return this.http.post<StockMovement>(`${PRODUCTS}/${id}/adjustments`, adjustment);
    }));
  }

  history(id: number, page: number) {
    return this.http.get<ResultPage<StockMovement>>(`${PRODUCTS}/${id}/movements`, { params: { page } });
  }
}
