import { HttpErrorResponse } from '@angular/common/http';
import { AbstractControl } from '@angular/forms';

const FORM_FIELDS = ':is(input, select, textarea):is([formControlName], [data-form-control])';

export function validateForm(form: AbstractControl, element: EventTarget | null): boolean {
  if (form.valid) return true;
  form.markAllAsTouched();
  if (element instanceof HTMLElement) {
    const first = Array.from(element.querySelectorAll<HTMLElement>(FORM_FIELDS)).find(field => {
      const name = field.dataset['formControl'] ?? field.getAttribute('formControlName');
      return name && form.get(name)?.invalid;
    });
    focusField(first);
  }
  return false;
}

export function focusWithin(element: EventTarget | null, selector: string): void {
  if (!(element instanceof HTMLElement)) return;
  focusField(element.querySelector<HTMLElement>(selector));
}

function focusField(field: HTMLElement | null | undefined): void {
  field?.focus({ preventScroll: true });
  field?.scrollIntoView?.({ block: 'nearest' });
}

export function setFieldError(control: AbstractControl, message: string, element: EventTarget | null, fieldId?: string): void {
  control.setErrors({ ...control.errors, server: message });
  control.markAsTouched();
  if (fieldId) focusWithin(element, '#' + fieldId);
}

export function problemDetail(failure: unknown): string {
  const problem: unknown = failure instanceof HttpErrorResponse ? failure.error : null;
  return problem && typeof problem === 'object' && 'detail' in problem && typeof problem.detail === 'string'
    ? problem.detail : '';
}
