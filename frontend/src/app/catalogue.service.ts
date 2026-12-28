import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

export interface Product {
  id: number;
  sku: string;
  slug: string;
  name: string;
  description: string;
  packWeightGrams: number;
  pricePaise: number;
  inStock: boolean;
  lowStockPackets: number | null;
}

@Injectable({ providedIn: 'root' })
export class CatalogueService {
  private readonly http = inject(HttpClient);

  getProducts() {
    return this.http.get<Product[]>('/api/products');
  }
}
