import { ChangeDetectionStrategy, Component, computed, contentChild, effect, ElementRef, inject, input, Renderer2, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormControlName } from '@angular/forms';
import { startWith, switchMap } from 'rxjs';

@Component({
  selector: 'app-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'form-field' },
  template: `
    <label [for]="fieldId()">{{ label() }} @if (required()) { <span class="required-mark" aria-hidden="true">*</span> }</label>
    <ng-content />
    @if (hint()) { <small [id]="fieldId() + '-hint'" class="field-hint">{{ hint() }}</small> }
    <div aria-live="polite">
      @if (error(); as message) {
        <p class="field-error" [id]="fieldId() + '-error'">* {{ message }}</p>
      }
    </div>
    @if (password()) {
      <button class="password-toggle secondary" type="button" [attr.aria-controls]="fieldId()"
        [attr.aria-label]="(visible() ? 'Hide ' : 'Show ') + label()" (click)="visible.update(value => !value)">
        {{ visible() ? 'Hide password' : 'Show password' }}
      </button>
    }
  `,
})
export class Field {
  readonly fieldId = input.required<string>();
  readonly label = input.required<string>();
  readonly control = input.required<AbstractControl>();
  readonly required = input(false);
  readonly hint = input('');
  readonly password = input(false);
  protected readonly visible = signal(false);
  readonly messages = input<Record<string, string>>({});
  private readonly element = contentChild(FormControlName, { read: ElementRef<HTMLElement> });
  private readonly formControl = contentChild(FormControlName);
  private readonly renderer = inject(Renderer2);
  private readonly changes = toSignal(toObservable(this.control).pipe(
    switchMap(control => control.events.pipe(startWith(null))),
  ));
  protected readonly error = computed(() => {
    this.changes();
    const control = this.control();
    if (!control.touched || !control.errors) return '';
    const { server, required, ...errors } = control.errors;
    if (typeof server === 'string') return server;
    if (required) return `${this.label()} is required.`;
    return Object.keys(errors).map(key => this.messages()[key]).find(Boolean) ?? 'Check this value.';
  });

  constructor() {
    effect(() => {
      const field = this.element()?.nativeElement;
      if (!field) return;
      const id = this.fieldId();
      const invalid = !!this.error();
      this.renderer.setAttribute(field, 'id', id);
      if (this.password()) this.renderer.setProperty(field, 'type', this.visible() ? 'text' : 'password');
      const controlName = this.formControl()?.name;
      if (controlName != null) this.renderer.setAttribute(field, 'data-form-control', String(controlName));
      this.renderer.setAttribute(field, 'aria-invalid', String(invalid));
      if (this.required()) this.renderer.setAttribute(field, 'aria-required', 'true');
      const description = [this.hint() ? `${id}-hint` : '', invalid ? `${id}-error` : ''].filter(Boolean).join(' ');
      if (description) this.renderer.setAttribute(field, 'aria-describedby', description);
      else this.renderer.removeAttribute(field, 'aria-describedby');
    });
  }
}
