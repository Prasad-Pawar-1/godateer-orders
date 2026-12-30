import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { AuthService } from '../auth/auth.service';

@Component({
  selector: 'app-admin-dashboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="workspace">
      <header class="page-heading">
        <h1>Staff overview</h1>
        <span class="status-chip">{{ role() === 'SUPER_ADMIN' ? 'Super administrator' : 'Administrator' }}</span>
      </header>
      <p class="workspace-intro">Use Staff navigation to manage orders, stock, customers and delivery.</p>
    </main>
  `,
})
export class AdminDashboard {
  protected readonly role = inject(AuthService).accountRole;
}
