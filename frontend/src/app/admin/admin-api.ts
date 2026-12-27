import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { switchMap } from 'rxjs';
import { AuthService } from '../auth/auth.service';

export type AdminStatus = 'PENDING' | 'ENABLED' | 'DISABLED';

export interface Administrator {
  id: number;
  name: string;
  email: string;
  status: AdminStatus;
}

export interface AdminQuery {
  query: string;
  status: '' | AdminStatus;
  sort: 'name' | 'email' | 'status';
  direction: 'asc' | 'desc';
  page: number;
  size: number;
}

export interface AdminPage {
  items: Administrator[];
  page: number;
  size: number;
  total: number;
}

@Injectable({ providedIn: 'root' })
export class AdminApi {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly accounts = '/api/admin/accounts';

  list(query: AdminQuery) {
    return this.http.get<AdminPage>(this.accounts, { params: { ...query } });
  }

  invite(body: { name: string; email: string }) {
    return this.auth.ensureCsrf().pipe(switchMap(() => this.http.post<{ id: number }>(this.accounts, body)));
  }

  resend(id: number) {
    return this.auth.ensureCsrf().pipe(switchMap(() => this.http.post<void>(`${this.accounts}/${id}/resend`, null)));
  }

  setEnabled(id: number, enabled: boolean) {
    return this.auth.ensureCsrf().pipe(
      switchMap(() => this.http.patch<void>(`${this.accounts}/${id}/status`, { enabled })),
    );
  }

  accept(token: string, password: string) {
    return this.auth.ensureCsrf().pipe(
      switchMap(() => this.http.post<void>('/api/auth/accept-admin-invitation', { token, password })),
    );
  }
}
