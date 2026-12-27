import { AbstractControl, ValidatorFn, Validators } from '@angular/forms';
import { validEmail, validName, validPassword } from '../auth/auth-validation';

export const nameValidators = [Validators.required, (({ value }) => validName(value) ? null : { name: true }) as ValidatorFn];
export const emailValidators = [Validators.required, (({ value }) => validEmail(value) ? null : { email: true }) as ValidatorFn];

export function passwordValidators(minimum: number): ValidatorFn[] {
  return [Validators.required, ({ value }) => validPassword(value, minimum) ? null : { password: true }];
}

export function confirmPassword(field: string): ValidatorFn {
  return (control: AbstractControl) => control.parent && control.value !== control.parent.get(field)?.value
    ? { mismatch: true } : null;
}

export function textValidators(limit: number, required = true): ValidatorFn[] {
  return required ? [Validators.required, Validators.maxLength(limit), Validators.pattern(/\S/)] : [Validators.maxLength(limit)];
}

export function contactValidators(required = true): ValidatorFn[] {
  const mobile: ValidatorFn = ({ value }) => (!required && !value.trim()) || /^[6-9][0-9]{9}$/.test(value.trim())
    ? null : { mobile: true };
  return required ? [Validators.required, mobile] : [mobile];
}
