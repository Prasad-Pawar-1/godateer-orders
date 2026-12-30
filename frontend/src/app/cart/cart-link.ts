import { ChangeDetectionStrategy, Component, computed, effect, inject, input } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { CartApi } from './cart-api';

@Component({
  selector: 'app-cart-link',
  imports: [RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<a class="cart-navigation" routerLink="/cart" routerLinkActive="nav-active" ariaCurrentWhenActive="page">
    Cart @if (count() !== null) { ({{ count() }}) }
  </a>`,
})
export class CartLink {
  readonly checkout = input(false);
  private readonly api = inject(CartApi);
  protected readonly count = computed(() => this.checkout()
    ? this.api.checkoutCartCount()
    : this.api.cart.hasValue() ? this.api.cart.value().count : null);

  constructor() {
    effect(() => { if (!this.checkout()) this.api.watchCart(); });
  }
}
