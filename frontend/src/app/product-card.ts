import { CurrencyPipe, NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Product } from './catalogue.service';

const PRODUCT_PHOTOS = new Map([
  ['GOD-OYS-FRESH-200', 'catalogue/fresh-oyster-200g.jpg'],
  ['GOD-OYS-DRIED-050', 'catalogue/dried-oyster-50g.jpg'],
  ['GOD-OYS-POWDER-050', 'catalogue/oyster-powder-50g.jpg'],
]);

@Component({
  selector: 'app-product-card',
  imports: [CurrencyPipe, NgOptimizedImage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './product-card.scss',
  template: `
    @let item = product();
    <article>
      @if (photo(); as source) {
        <img [ngSrc]="source" width="510" height="800" disableOptimizedSrcset [alt]="'Godateer pack of ' + item.name">
      }
      <div class="details">
        <h2>{{ item.name }}</h2>
        <div class="pack">
          <span>{{ item.packWeightGrams }} g</span>
          <strong>{{ item.pricePaise / 100 | currency:'INR':'symbol':'1.0-2' }}</strong>
        </div>
        <p>{{ item.description }}</p>
        @if (item.inStock) {
          <p class="availability" [class.available]="item.lowStockPackets == null">
            {{ item.lowStockPackets == null ? 'In stock' : 'Only ' + item.lowStockPackets + ' packets left' }}
          </p>
        } @else if (!shopActions()) {
          <p class="availability unavailable">Out of stock</p>
        }
        <div class="actions"><ng-content /></div>
      </div>
    </article>
  `,
})
export class ProductCard {
  readonly product = input.required<Product>();
  readonly shopActions = input(false);
  protected readonly photo = computed(() => PRODUCT_PHOTOS.get(this.product().sku));
}
