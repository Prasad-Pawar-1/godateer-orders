import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export interface CustomerProfile {
  name: string;
  email: string;
  emailVerifiedAt: string | null;
  contactNumber: string | null;
}

export interface DeliveryAddress {
  label: string;
  recipientName: string;
  contactNumber: string;
  line1: string;
  line2: string | null;
  landmark: string | null;
  locality: string;
  district: string;
  state: string;
  pinCode: string;
}

export interface SavedAddress extends DeliveryAddress {
  id: number;
  isDefault: boolean;
}

export interface StaffCustomer {
  id: number;
  name: string;
  email: string;
  registeredAt: string | null;
  emailVerifiedAt: string | null;
  enabled: boolean;
}

export interface CustomerFilters { query: string; verification: string; status: string; sort: string; direction: string; }
interface CustomerPage { items: StaffCustomer[]; page: number; size: number; total: number; }

const PROFILE = '/api/customer/profile';
const ADDRESSES = '/api/customer/addresses';
const STAFF = '/api/admin/customers';

@Injectable({ providedIn: 'root' })
export class CustomerApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  profile() { return this.http.get<CustomerProfile>(PROFILE); }
  addresses() { return this.http.get<SavedAddress[]>(ADDRESSES); }

  updateProfile(body: { name: string; contactNumber: string }) {
    return this.write(() => this.http.put<CustomerProfile>(PROFILE, body));
  }

  password(currentPassword: string, newPassword: string) {
    return this.write(() => this.http.post<void>('/api/customer/password', { currentPassword, newPassword }));
  }

  saveAddress(id: number | null, body: DeliveryAddress) {
    return this.write(() => id === null ? this.http.post<SavedAddress>(ADDRESSES, body) :
      this.http.put<SavedAddress>(`${ADDRESSES}/${id}`, body));
  }

  deleteAddress(id: number) { return this.write(() => this.http.delete<void>(`${ADDRESSES}/${id}`)); }
  defaultAddress(id: number) { return this.write(() => this.http.put<void>(`${ADDRESSES}/${id}/default`, null)); }

  customers(filters: CustomerFilters, page: number) {
    return this.http.get<CustomerPage>(STAFF, { params: { ...filters, page } });
  }

  detail(id: number) { return this.http.get<StaffCustomer>(`${STAFF}/${id}`); }

  status(id: number, enabled: boolean) {
    return this.write(() => this.http.patch<void>(`${STAFF}/${id}/status`, { enabled }));
  }

  forgot(email: string) { return this.write(() => this.http.post<void>('/api/auth/forgot-password', { email })); }
  reset(token: string, newPassword: string) {
    return this.write(() => this.http.post<void>('/api/auth/reset-password', { token, newPassword }));
  }

  private write<T>(request: () => Observable<T>) {
    const revision = this.auth.sessionRevision();
    return this.auth.ensureCsrf().pipe(switchMap(() => {
      this.auth.assertCurrent(revision);
      return request();
    }));
  }
}
