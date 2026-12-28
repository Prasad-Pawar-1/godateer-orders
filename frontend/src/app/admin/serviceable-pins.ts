import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize, Observable, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { Field } from '../ui/field';
import { setFieldError, validateForm } from '../ui/form-feedback';

interface Pin { id: number; pinCode: string; enabled: boolean; }
const URL = '/api/admin/serviceable-pins';

@Component({
  selector: 'app-serviceable-pins',
  imports: [RouterLink, ReactiveFormsModule, Field],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './admin.scss',
  template: `
    <main class="admin">
      <a routerLink="/admin">Admin dashboard</a>
      <h1>Serviceable PIN codes</h1>
      <section class="panel">
        <h2>Add a delivery PIN code</h2>
        <form class="fields" [formGroup]="form" (ngSubmit)="add($event)" novalidate>
          <app-field fieldId="serviceable-pin" label="PIN code" [control]="form.controls.pin" [required]="true"
            [messages]="{ pattern: 'Enter a six-digit Indian PIN code.' }">
            <input inputmode="numeric" maxlength="6" formControlName="pin" required>
          </app-field>
          <button type="submit" [disabled]="saving()">Add PIN code</button>
        </form>
      </section>
      @if (saving()) { <p role="status">Saving…</p> }
      @if (notice()) { <p role="status" class="feedback">{{ notice() }}</p> }
      @if (error()) { <p role="alert" class="error">{{ error() }}</p> }
      @if (pins.isLoading()) { <p role="status">Loading PIN codes…</p> }
      @else if (pins.error()) {
        <p role="alert">Could not load PIN codes.</p><button type="button" (click)="pins.reload()">Try again</button>
      } @else if (pins.hasValue()) {
        @let list = pins.value();
        <ul class="records">
          @for (pin of list.items; track pin.id) {
            <li><span>{{ pin.pinCode }} · {{ pin.enabled ? 'Enabled' : 'Disabled' }}</span>
              <button type="button" [disabled]="saving()" (click)="toggle(pin)">{{ pin.enabled ? 'Disable' : 'Enable' }} {{ pin.pinCode }}</button></li>
          } @empty { <li>No PIN codes on this page.</li> }
        </ul>
        @if (page() > 0 || list.hasNext) {
          <nav class="pagination" aria-label="PIN code pages">
            <button type="button" [disabled]="page() === 0" (click)="page.update(previous)">Previous</button>
            <span>Page {{ page() + 1 }}</span>
            <button type="button" [disabled]="!list.hasNext" (click)="page.update(next)">Next</button>
          </nav>
        }
      }
    </main>
  `,
})
export class ServiceablePins {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly destroy = inject(DestroyRef);
  protected readonly page = signal(0);
  protected readonly previous = (page: number) => page - 1;
  protected readonly next = (page: number) => page + 1;
  protected readonly pins = rxResource({ params: this.page,
    stream: ({ params }) => this.http.get<{ items: Pin[]; hasNext: boolean }>(URL, { params: { page: params } }),
  });
  protected readonly form = inject(NonNullableFormBuilder).group({ pin: ['', [Validators.required, Validators.pattern(/^[1-9][0-9]{5}$/)]] });
  protected readonly notice = signal('');
  protected readonly error = signal('');
  protected readonly saving = signal(false);

  protected add(event: Event): void {
    if (!validateForm(this.form, event.target)) return;
    this.write(() => this.http.post(URL, { pinCode: this.form.controls.pin.value }), 'PIN code added.', event.target);
  }

  protected toggle(pin: Pin): void {
    this.write(() => this.http.patch(`${URL}/${pin.id}`, { enabled: !pin.enabled }), 'Delivery status updated.');
  }

  private write(request: () => Observable<unknown>, message: string, field?: EventTarget | null): void {
    if (this.saving()) return;
    const revision = this.auth.sessionRevision();
    this.saving.set(true);
    this.notice.set('');
    this.error.set('');
    this.auth.ensureCsrf().pipe(switchMap(() => { this.auth.assertCurrent(revision); return request(); }),
      takeUntilDestroyed(this.destroy), finalize(() => this.saving.set(false))).subscribe({
      next: () => {
        if (field) this.form.reset();
        this.notice.set(message);
        this.pins.reload();
      },
      error: (failure: unknown) => {
        if (field && failure instanceof HttpErrorResponse && failure.status === 409) {
          setFieldError(this.form.controls.pin, 'This PIN code already exists.', field, 'serviceable-pin');
        } else this.error.set('Could not confirm the change. Reload before retrying.');
      },
    });
  }
}
