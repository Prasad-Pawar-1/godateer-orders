import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CartApi } from './cart-api';

@Component({
  selector: 'app-cart-link',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<a routerLink="/cart">Cart @if (cart.hasValue()) { ({{ cart.value().count }}) }</a>`,
})
export class CartLink {
  private readonly api = inject(CartApi);
  protected readonly cart = this.api.cart;

  constructor() {
    this.api.watchCart();
  }
}
