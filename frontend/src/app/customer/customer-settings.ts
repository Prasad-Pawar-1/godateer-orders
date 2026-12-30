import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { finalize, Observable } from 'rxjs';
import { AccountProfile, AuthService } from '../auth/auth.service';
import { Field } from '../ui/field';
import { problemDetail, setFieldError, validateForm } from '../ui/form-feedback';
import { Modal } from '../ui/modal';
import { CustomerApi, CustomerProfile, DeliveryAddress, SavedAddress } from './customer-api';
import { confirmPassword, contactValidators, nameValidators, passwordValidators, textValidators } from './customer-validation';

type Editor = { kind: 'profile' | 'password' } |
  { kind: 'address'; address: SavedAddress | null } | { kind: 'remove'; address: SavedAddress };

@Component({
  selector: 'app-customer-settings',
  imports: [ReactiveFormsModule, Field, Modal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './customer-settings.html',
})
export class CustomerSettings {
  readonly account = input.required<AccountProfile>();
  readonly showAddressesInitially = input(false);
  readonly profileChanged = output<string>();
  private readonly api = inject(CustomerApi);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroy = inject(DestroyRef);
  private readonly fb = inject(NonNullableFormBuilder);

  protected readonly profile = signal<CustomerProfile | null>(null);
  protected readonly profileLoading = signal(false);
  protected readonly profileError = signal(false);
  protected readonly addressesVisible = signal(false);
  protected readonly addresses = rxResource({
    params: () => this.addressesVisible() || this.showAddressesInitially() ? true : undefined,
    stream: () => this.api.addresses(),
  });
  protected readonly editor = signal<Editor | null>(null);
  protected readonly pending = signal(false);
  protected readonly error = signal('');
  protected readonly notice = signal('');

  protected readonly profileForm = this.fb.group({ name: ['', nameValidators], contactNumber: ['', contactValidators(false)] });
  protected readonly passwordForm = this.fb.group({
    currentPassword: ['', passwordValidators(1)], newPassword: ['', passwordValidators(15)],
    confirmation: ['', [Validators.required, confirmPassword('newPassword')]],
  });
  protected readonly addressForm = this.fb.group({
    label: ['', textValidators(40)], recipientName: ['', nameValidators],
    contactNumber: ['', contactValidators()], line1: ['', textValidators(200)],
    line2: ['', textValidators(200, false)], landmark: ['', textValidators(120, false)],
    locality: ['', textValidators(100)], district: ['', textValidators(100)], state: ['', textValidators(100)],
    pinCode: ['', [Validators.required, Validators.pattern(/^[1-9][0-9]{5}$/)]],
  });

  protected readonly addressFields: readonly {
    key: keyof DeliveryAddress; label: string; max: number; required: boolean; numeric?: boolean; hint?: string;
  }[] = [
    { key: 'label', label: 'Label', max: 40, required: true, hint: 'For example, Home.' },
    { key: 'recipientName', label: 'Recipient name', max: 200, required: true },
    { key: 'contactNumber', label: 'Contact number', max: 10, required: true, numeric: true },
    { key: 'line1', label: 'Address line 1', max: 200, required: true },
    { key: 'line2', label: 'Address line 2', max: 200, required: false },
    { key: 'landmark', label: 'Landmark', max: 120, required: false },
    { key: 'locality', label: 'Village or city', max: 100, required: true },
    { key: 'district', label: 'District', max: 100, required: true },
    { key: 'state', label: 'State', max: 100, required: true },
    { key: 'pinCode', label: 'PIN code', max: 6, required: true, numeric: true },
  ];

  protected editProfile(): void {
    if (this.profileLoading() || this.pending()) return;
    this.profileLoading.set(true);
    this.profileError.set(false);
    this.api.profile().pipe(
      takeUntilDestroyed(this.destroy), finalize(() => this.profileLoading.set(false)),
    ).subscribe({
      next: profile => {
        this.profile.set(profile);
        this.profileForm.reset({ name: profile.name, contactNumber: profile.contactNumber ?? '' });
        this.open({ kind: 'profile' });
      },
      error: () => this.profileError.set(true),
    });
  }

  protected editPassword(): void {
    this.passwordForm.reset();
    this.open({ kind: 'password' });
  }

  protected editAddress(address: SavedAddress | null): void {
    this.addressForm.reset(address ? { ...address, line2: address.line2 ?? '', landmark: address.landmark ?? '' } : undefined);
    this.open({ kind: 'address', address });
  }

  protected open(editor: Editor): void {
    this.notice.set('');
    this.error.set('');
    this.editor.set(editor);
  }

  protected close(): void {
    this.passwordForm.reset();
    this.editor.set(null);
    this.error.set('');
  }

  protected saveProfile(event: Event): void {
    if (this.pending() || !validateForm(this.profileForm, event.target)) return;
    this.run(this.api.updateProfile(this.profileForm.getRawValue()), profile => {
      this.close();
      this.profile.set(profile);
      this.profileChanged.emit(profile.name);
      this.notice.set('Profile saved.');
    }, detail => {
      if (detail.startsWith('Enter a valid 10-digit')) {
        setFieldError(this.profileForm.controls.contactNumber, 'Enter a valid 10-digit Indian mobile number.', event.target, 'profile-phone');
      } else if (detail.startsWith('Name is required')) {
        setFieldError(this.profileForm.controls.name, 'Enter a name of up to 200 characters.', event.target, 'profile-name');
      } else return false;
      return true;
    });
  }

  protected savePassword(event: Event): void {
    this.passwordForm.controls.confirmation.updateValueAndValidity();
    if (this.pending() || !validateForm(this.passwordForm, event.target)) return;
    const { currentPassword, newPassword } = this.passwordForm.getRawValue();
    const revision = this.auth.sessionRevision();
    this.run(this.api.password(currentPassword, newPassword), () => {
      this.close();
      this.auth.endChangedCredentials(revision);
      void this.router.navigateByUrl('/login', { replaceUrl: true, state: { passwordChanged: true } });
    }, detail => {
      if (detail !== 'The current password is incorrect.') return false;
      setFieldError(this.passwordForm.controls.currentPassword, detail, event.target, 'current-password');
      return true;
    });
  }

  protected saveAddress(event: Event, address: SavedAddress | null): void {
    if (this.pending() || !validateForm(this.addressForm, event.target)) return;
    this.run(this.api.saveAddress(address?.id ?? null, this.addressForm.getRawValue()), () => this.addressSaved('Address saved.'),
      detail => {
        const field = this.addressFields.find(candidate => detail.startsWith(candidate.label + ' is required') ||
          (candidate.key === 'pinCode' && detail === 'Enter a valid six-digit PIN code.') ||
          (candidate.key === 'contactNumber' && detail === 'Enter a valid 10-digit Indian mobile number.'));
        if (!field) return false;
        setFieldError(this.addressForm.controls[field.key], field.key === 'pinCode' || field.key === 'contactNumber'
          ? detail : `Enter a valid ${field.label.toLowerCase()}.`, event.target, 'address-' + field.key);
        return true;
      });
  }

  protected removeAddress(address: SavedAddress): void {
    this.run(this.api.deleteAddress(address.id), () => this.addressSaved('Address removed.'));
  }

  protected makeDefault(address: SavedAddress): void {
    this.run(this.api.defaultAddress(address.id), () => this.addressSaved('Default address updated.'));
  }

  private addressSaved(message: string): void {
    this.close();
    if (this.addressesVisible() || this.showAddressesInitially()) this.addresses.reload();
    else this.addressesVisible.set(true);
    this.notice.set(message);
  }

  private run<T>(request: Observable<T>, success: (value: T) => void, fieldError?: (detail: string) => boolean): void {
    if (this.pending()) return;
    this.pending.set(true);
    this.error.set('');
    this.notice.set('');
    request.pipe(takeUntilDestroyed(this.destroy), finalize(() => this.pending.set(false))).subscribe({
      next: success,
      error: (failure: unknown) => {
        if (!fieldError?.(problemDetail(failure))) this.error.set('Could not confirm the change. Reload the data before trying again.');
      },
    });
  }
}
