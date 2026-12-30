import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

@Component({
  selector: 'app-admin-access',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './admin.scss',
  template: `
    <main class="admin workspace">
      @if (denied) {
        <h1>Administrator access denied</h1>
        <p>Your account does not have access to this page.</p>
      } @else {
        <h1>Could not check administrator access</h1>
        <p>The service may be temporarily unavailable.</p>
        <a [routerLink]="retryRoute">Try again</a>
      }
      <p><a routerLink="/account">My account</a></p>
    </main>
  `,
})
export class AdminAccess {
  private readonly state = inject(Router).currentNavigation()?.extras.state;
  protected readonly denied = this.state?.['reason'] === 'denied';
  private readonly requested = this.state?.['adminRoute'];
  protected readonly retryRoute = typeof this.requested === 'string' &&
    ['admin/accounts', 'admin/customers', 'admin/products', 'admin/serviceable-pins', 'admin/orders'].includes(this.requested) ? '/' + this.requested : '/admin';
}
